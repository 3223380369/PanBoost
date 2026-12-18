package org.panboost.core.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.panboost.core.domain.AccountRepository
import org.panboost.core.domain.ShareFile
import org.panboost.core.domain.ShareRepository
import org.panboost.core.logging.AppLog
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 百度网盘分享解析（v0.23：补齐「百度没有适配」）。
 *
 * 流程（2026-12 实测，参考 OpenList/link-downloader/gopeed 三家实现）：
 *
 * 1. 打开分享页 `GET /s/<surlFull>`——拿到 BAIDUID/PANPSC 等基础 Cookie；
 * 2. 有提取码则 `POST /share/verify`——拿 BDCLND Cookie + randsk（sekey）；
 * 3. 列表 `GET /share/list`——**免登录**，根目录用 `shorturl`+`root=1`，
 *    子目录用 `uk`+`shareid`+`dir`；文件夹递归展开成扁平文件列表；
 * 4. 下载：**不直接打 sharedownload**——2026 年起非会员大文件百度只返回
 *    客户端专用加密串（网页拿不到 dlink），且无登录会话会报 9019 need verify。
 *    统一走「转存到自己的网盘临时目录 → 用既有 BaiduDriveRepository 的
 *    已登录直链通道取链」——和夸克分享「先转存再取链」同一思路，也避开
 *    了 sharedownload 签名/验证码的坑。
 *
 * 转存是**按需**的：resolve() 只列目录（返回 url 为空的 ShareFile，
 * remoteId=fs_id），真正下载某个文件时才 resolveDownloadUrl() 转存那一个，
 * 不会因为解析列表就把整个分享搬进用户网盘。
 */
@Singleton
class BaiduShareRepository @Inject constructor(
    private val accounts: AccountRepository,
    private val appLog: AppLog,
    private val drive: BaiduDriveRepository,
) : ShareRepository {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    override suspend fun resolve(shareUrl: String, passcode: String): List<ShareFile> =
        withContext(Dispatchers.IO) {
            val surlFull = BaiduShareKit.surlFull(shareUrl)
                ?: throw IllegalArgumentException("无法从链接提取百度分享 ID（需 pan.baidu.com/s/1xxxx 格式）")
            val pwd = passcode.ifBlank { BaiduShareKit.passcodeFromUrl(shareUrl) }.trim()
            val session = open(surlFull, pwd)
            val root = session.listRoot()
            val out = ArrayList<ShareFile>()
            collect(session, root.list, "", 0, out)
            if (out.isEmpty()) {
                throw IllegalStateException("分享内没有可直接下载的文件（空分享或仅空文件夹）")
            }
            appLog.info(
                "share",
                "[baidu] 解析成功：${out.size} 个文件（${root.title.take(40)}）",
            )
            out
        }

    override suspend fun resolveDownloadUrl(
        shareUrl: String,
        passcode: String,
        file: ShareFile,
    ): String = withContext(Dispatchers.IO) {
        val surlFull = BaiduShareKit.surlFull(shareUrl)
            ?: throw IllegalArgumentException("无法从链接提取百度分享 ID（需 pan.baidu.com/s/1xxxx 格式）")
        val pwd = passcode.ifBlank { BaiduShareKit.passcodeFromUrl(shareUrl) }.trim()
        if (file.remoteId.isBlank()) {
            throw IllegalStateException("百度分享条目缺少文件编号——请重新解析后再试")
        }
        val session = open(surlFull, pwd)
        // 转存需要 shareid / uk（根目录响应里带）——这里只取元信息，不展开
        session.listRoot()
        session.ensureLogin()
        session.ensureTempDir()
        val toPath = session.transfer(file.remoteId)
        appLog.info(
            "share",
            "[baidu] 已转存到「$toPath」——下载完成后可在百度网盘里删除该临时文件",
        )
        // 复用既有已登录直链通道（filemetas + locatedownload 签名，v7.4.1 真机验证过）。
        // 转存是异步的（async=1），刚转完 filemetas 偶发查不到——短重试兜一下。
        var lastErr: Exception? = null
        repeat(3) { attempt ->
            try {
                return@withContext drive.getDownloadUrl(toPath)
            } catch (e: Exception) {
                lastErr = e
                appLog.warn("share", "[baidu] 转存后取直链失败（第 ${attempt + 1} 次）：${e.message?.take(80)}")
                if (attempt < 2) Thread.sleep(800L)
            }
        }
        throw lastErr ?: IllegalStateException("百度直链获取失败")
    }

    /** 打开分享：拿基础 Cookie、校验提取码（shareId/uk 由 listRoot 填充）。 */
    private fun open(surlFull: String, pwd: String): Session {
        val s = Session(surlFull, pwd)
        s.openSharePage()
        if (pwd.isNotEmpty()) s.verify(pwd)
        return s
    }

    /** 递归展开文件夹（深度/数量封顶，避免超大盘把界面拖死）。 */
    private fun collect(
        s: Session,
        items: List<BaiduShareKit.ShareEntry>,
        prefix: String,
        depth: Int,
        out: MutableList<ShareFile>,
    ) {
        if (depth > MAX_DEPTH) return
        for (it in items) {
            if (out.size >= MAX_FILES) {
                appLog.warn("share", "[baidu] 分享文件数超过 $MAX_FILES，只取前 $MAX_FILES 个")
                return
            }
            if (it.isDir) {
                val dirPath = it.path.ifBlank { it.name }
                val children = s.listDir(dirPath)
                collect(s, children, "$prefix${it.name}/", depth + 1, out)
            } else {
                out.add(
                    ShareFile(
                        name = prefix + it.name,
                        size = it.size,
                        url = "",
                        remoteId = it.fsId,
                    )
                )
            }
        }
    }

    /** 一次分享解析会话（独立 Cookie 罐，避免污染全局）。 */
    private inner class Session(val surlFull: String, val pwd: String) {
        val surl: String = BaiduShareKit.surlNoPrefix(surlFull)
        private val cookies = LinkedHashMap<String, String>()
        private var randsk = ""
        private var shareId = ""
        private var uk = ""
        private var title = ""
        var bdstoken: String = ""
            private set

        init {
            // 登录 Cookie（若已登录百度）——列表不需要登录，转存/直链需要
            for (p in CookieKit.pairs(accounts.getCookie("baidu"))) {
                val k = p.substringBefore("=").trim()
                val v = p.substringAfter("=").trim()
                if (k.isNotEmpty()) cookies[k] = v
            }
        }

        private fun cookieHeader(): String =
            cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }

        private fun captureCookies(resp: okhttp3.Response) {
            for (h in resp.headers("Set-Cookie")) {
                val first = h.substringBefore(';')
                val idx = first.indexOf('=')
                if (idx <= 0) continue
                val k = first.substring(0, idx).trim()
                val v = first.substring(idx + 1).trim()
                if (k.isNotEmpty()) cookies[k] = v
            }
        }

        private fun call(
            method: String,
            url: String,
            form: Map<String, String>? = null,
            referer: String? = null,
            acceptJson: Boolean = true,
        ): String {
            val b = Request.Builder()
                .url(url)
                .header("User-Agent", UA)
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                .header(
                    "Accept",
                    if (acceptJson) "application/json, text/plain, */*" else "text/html,application/xhtml+xml,*/*;q=0.8",
                )
            if (referer != null) b.header("Referer", referer)
            if (cookies.isNotEmpty()) b.header("Cookie", cookieHeader())
            if (method == "POST") {
                val fb = FormBody.Builder()
                form?.forEach { (k, v) -> fb.add(k, v) }
                b.header("Origin", BASE)
                b.post(fb.build())
            }
            client.newCall(b.build()).execute().use { resp ->
                captureCookies(resp)
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    appLog.warn("share", "[baidu] HTTP ${resp.code} ${url.substringBefore("?")}")
                    throw IllegalStateException("百度请求失败（HTTP ${resp.code}）")
                }
                return body
            }
        }

        private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

        /** 打开分享页：拿到 BAIDUID/PANPSC（缺了它们后续接口会 9019）。 */
        fun openSharePage() {
            call(
                "GET",
                "$BASE/s/$surlFull",
                referer = BASE + "/",
                acceptJson = false,
            )
        }

        /** 校验提取码 → 拿 randsk（sekey）+ BDCLND Cookie。 */
        fun verify(pwd: String) {
            val body = call(
                "POST",
                "$BASE/share/verify?surl=$surl&t=${System.currentTimeMillis()}&channel=chunlei&web=1&app_id=$APP_ID&clienttype=0",
                form = mapOf("pwd" to pwd, "vcode" to "", "vcode_str" to ""),
                referer = "$BASE/s/$surlFull",
            )
            val root = JSONObject(body)
            val errno = root.optInt("errno", -1)
            BaiduShareKit.verifyError(errno)?.let { throw IllegalStateException(it) }
            randsk = BaiduShareKit.decodeSekey(root.optString("randsk"))
            appLog.info("share", "[baidu] 提取码校验通过（randsk ${randsk.length} 字）")
        }

        /** 读根目录（同时记录 shareId/uk/title）。 */
        fun listRoot(): BaiduShareKit.SharePage {
            val all = ArrayList<BaiduShareKit.ShareEntry>()
            var page = 1
            var last: BaiduShareKit.SharePage? = null
            while (page <= MAX_PAGES) {
                val url = "$BASE/share/list?web=5&app_id=$APP_ID&desc=1&showempty=0" +
                    "&page=$page&num=$PAGE_SIZE&order=time&shorturl=${enc(surl)}&root=1" +
                    "&view_mode=1&channel=chunlei&clienttype=0"
                val p = BaiduShareKit.parseSharePage(
                    call("GET", url, referer = "$BASE/s/$surlFull")
                )
                BaiduShareKit.listError(p.errno)?.let { throw IllegalStateException(it) }
                if (last == null) {
                    last = p
                    shareId = p.shareId
                    uk = p.uk
                    title = p.title
                    appLog.info("share", "[baidu] 分享根目录：${p.list.size} 项（uk=$uk shareid=$shareId）")
                }
                all.addAll(p.list)
                if (p.list.size < PAGE_SIZE) break
                page++
            }
            val base = last ?: BaiduShareKit.SharePage(0, "", "", "", "", emptyList())
            return base.copy(list = all)
        }

        /** 读子目录（uk + shareid + dir）。 */
        fun listDir(dirPath: String): List<BaiduShareKit.ShareEntry> {
            val out = ArrayList<BaiduShareKit.ShareEntry>()
            var page = 1
            while (page <= MAX_PAGES) {
                val url = "$BASE/share/list?uk=$uk&shareid=$shareId&order=other&desc=1&showempty=0" +
                    "&web=1&page=$page&num=$PAGE_SIZE&dir=${enc(dirPath)}&channel=chunlei" +
                    "&app_id=$APP_ID&clienttype=0"
                val p = BaiduShareKit.parseSharePage(
                    call("GET", url, referer = "$BASE/s/$surlFull")
                )
                BaiduShareKit.listError(p.errno)?.let { throw IllegalStateException(it) }
                out.addAll(p.list)
                if (p.list.size < PAGE_SIZE) break
                page++
            }
            return out
        }

        /**
         * 建立已登录的网盘会话：打开 /disk/main 补 Web Cookie，
         * 再用 /api/loginStatus 取 bdstoken（缺失时所有 /api 接口 9019）。
         */
        fun ensureLogin() {
            if (cookies["BDUSS"].isNullOrBlank()) {
                throw IllegalStateException(
                    "百度网盘分享下载需要先登录——请到「账号」页登录百度，或粘贴包含 BDUSS 的完整 Cookie"
                )
            }
            call("GET", "$BASE/disk/main", referer = "$BASE/", acceptJson = false)
            val ls = JSONObject(
                call(
                    "GET",
                    "$BASE/api/loginStatus?clienttype=0&app_id=$APP_ID&web=1&channel=chunlei",
                    referer = "$BASE/disk/main",
                )
            )
            val errno = ls.optInt("errno", -1)
            if (errno == -6) {
                throw IllegalStateException("百度登录已过期——请到「账号」页重新登录或粘贴新 Cookie")
            }
            bdstoken = ls.optJSONObject("login_info")?.optString("bdstoken").orEmpty()
            if (bdstoken.isEmpty()) {
                appLog.warn("share", "[baidu] loginStatus 未返回 bdstoken（errno=$errno）")
                throw IllegalStateException("百度登录态异常（未取到 bdstoken）——请到「账号」页重新登录")
            }
        }

        private fun apiUrl(path: String, query: Map<String, String> = emptyMap()): String = buildString {
            append(BASE).append(path)
            append(if (path.contains("?")) "&" else "?")
            append("channel=chunlei&web=1&app_id=").append(APP_ID)
            append("&clienttype=0&bdstoken=").append(enc(bdstoken))
            query.forEach { (k, v) -> append('&').append(k).append('=').append(enc(v)) }
        }

        /** 确保临时转存目录存在（不存在则创建）。 */
        fun ensureTempDir() {
            val list = JSONObject(
                call(
                    "GET",
                    apiUrl("/api/list", mapOf("order" to "time", "desc" to "1", "num" to "1", "page" to "1", "dir" to TEMP_DIR)),
                    referer = "$BASE/disk/main",
                )
            )
            val errno = list.optInt("errno", -1)
            if (errno == 0) return
            if (errno != -9) {
                appLog.warn("share", "[baidu] 临时目录探测 errno=$errno：${list.toString().take(160)}")
                throw IllegalStateException("百度网盘临时目录不可用（errno=$errno）")
            }
            val created = JSONObject(
                call(
                    "POST",
                    apiUrl("/api/create", mapOf("a" to "commit")),
                    form = mapOf("path" to TEMP_DIR, "isdir" to "1", "block_list" to "[]"),
                    referer = "$BASE/disk/main",
                )
            )
            val cErr = created.optInt("errno", -1)
            // -8：同名目录已存在（并发/残留），视作成功
            if (cErr != 0 && cErr != -8) {
                throw IllegalStateException("创建百度网盘临时目录失败（errno=$cErr）")
            }
        }

        /** 把单个文件转存到临时目录，返回转存后的网盘路径。 */
        fun transfer(fsId: String): String {
            val q = "shareid=${enc(shareId)}&from=${enc(uk)}&sekey=${enc(randsk)}" +
                "&ondup=newcopy&async=1"
            val body = call(
                "POST",
                apiUrl("/share/transfer?$q"),
                form = mapOf("fsidlist" to "[$fsId]", "path" to TEMP_DIR),
                referer = "$BASE/s/$surlFull",
            )
            val root = JSONObject(body)
            val errno = BaiduShareKit.effectiveTransferErrno(body)
            if (errno != 0) {
                val msg = BaiduShareKit.transferError(errno, root.optString("show_msg"))
                appLog.warn("share", "[baidu] transfer errno=$errno：${body.take(200)}")
                throw IllegalStateException("转存到百度网盘失败：$msg")
            }
            val to = BaiduShareKit.parseTransferPath(body)
                ?: throw IllegalStateException("百度转存未返回保存路径——请稍后重试")
            return to
        }
    }

    private companion object {
        const val BASE = "https://pan.baidu.com"
        const val APP_ID = "250528"
        const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36"
        const val PAGE_SIZE = 100
        const val MAX_PAGES = 20
        const val MAX_DEPTH = 6
        const val MAX_FILES = 300

        /** 临时转存目录：下载完成后用户可在网盘里直接删除。 */
        const val TEMP_DIR = "/PanBoost临时转存（可删除）"
    }
}

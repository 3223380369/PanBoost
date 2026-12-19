package org.panboost.feature.login

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.panboost.core.domain.AccountRepository
import org.panboost.core.domain.PanCatalog
import org.panboost.core.logging.AppLog
import org.panboost.core.network.CookieKit
import org.panboost.core.network.CredentialVerifier
import org.panboost.core.network.TokenKit
import javax.inject.Inject

/**
 * 通用网盘登录 ViewModel。
 *
 * 入库判定对齐云析（YunX）架构：**本地形态检查通过即入库**，网络接口校验降级为
 * 后台软校验（只取昵称 / 打诊断日志），成败都不阻断登录、不清除凭证。
 *
 * 为什么不用网络校验当准入闸门：账号信息接口（account/info 等）对 UA、签名、
 * 请求来源敏感，接口一改版或 UA 不匹配就返回失败——若以此为准，用户明明在网页
 * 登录成功，凭证却被判无效、写不回 App。云析能可靠登录正是因为它只认本地形态
 * + 稳定采样，网络校验仅用于取昵称（失败时用默认昵称照常入库）。
 *
 * 防中间态靠登录页轮询层的「游客基线 + 稳定采样 + 校验节流」，不靠网络闸门。
 */
@HiltViewModel
class LoginViewModel @Inject constructor(
    private val accounts: AccountRepository,
    private val appLog: AppLog,
    private val verifier: CredentialVerifier,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    val panKey: String = savedStateHandle.get<String>("panKey") ?: "quark"

    val pan = PanCatalog.byKey(panKey) ?: PanCatalog.byKey("quark")!!

    private val _uiState = MutableStateFlow(LoginUiState())
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    /** 已有凭证（历史登录）直接放行；后台软校验只更新徽标，不清除凭证。 */
    fun checkExistingLogin() {
        if (_uiState.value.loggedIn || _uiState.value.verifying) return
        val hasCred = if (pan.tokenKeys.isNotEmpty()) {
            !accounts.getToken(panKey).isNullOrBlank()
        } else {
            !accounts.getCookie(panKey).isNullOrBlank()
        }
        if (!hasCred) return
        _uiState.value = _uiState.value.copy(loggedIn = true, verified = true)
        softVerifyStored()
    }

    /**
     * WebView 采集到的 Cookie → 本地形态检查通过即入库 → 后台软校验取昵称。
     * @return 是否入库成功（登录页据此决定是否停止轮询/返回账号页）。
     */
    suspend fun onLoginCookie(cookie: String): CredentialVerifier.VerifyResult {
        if (_uiState.value.loggedIn) return CredentialVerifier.VerifyResult.valid("已登录")
        val clean = CookieKit.sanitize(cookie)
        if (clean.isBlank() || !isPlausibleCookie(clean)) {
            return CredentialVerifier.VerifyResult.invalid("Cookie 未满足特征键")
        }
        // 形态通过：立即入库（对齐云析 isValidCookie 即存）
        accounts.setCookie(panKey, clean)
        _uiState.value = LoginUiState(loggedIn = true, verified = true)
        appLog.info("login", "[$panKey] Cookie 形态通过，已入库（${clean.length} 字）")
        softVerifyCookie(clean)
        return CredentialVerifier.VerifyResult.valid("Cookie 已入库")
    }

    /**
     * Token 型网盘采集：解析 storage JSON → 解析出令牌即入库 → 后台软校验。
     */
    suspend fun onLoginToken(storageJson: String): CredentialVerifier.VerifyResult {
        if (_uiState.value.loggedIn) return CredentialVerifier.VerifyResult.valid("已登录")
        val token = extractToken(storageJson)
        if (token == null) {
            appLog.warn(
                "login",
                "[$panKey] Token 提取失败——storage 扫描 ${storageJson.length} 字" +
                    "（键：${storageJson.take(120)}）",
            )
            return CredentialVerifier.VerifyResult.invalid("Token 解析失败")
        }
        accounts.setToken(panKey, token)
        _uiState.value = LoginUiState(loggedIn = true, verified = true)
        appLog.info("login", "[$panKey] Token 解析成功，已入库（${token.length} 字）")
        softVerifyToken(token)
        return CredentialVerifier.VerifyResult.valid("Token 已入库")
    }

    /**
     * 手动粘贴凭证兜底：形态/解析通过即入库。
     * @return 是否成功入库。
     */
    suspend fun onManualCredential(raw: String): Boolean {
        if (_uiState.value.loggedIn) return true
        val value = raw.trim()
        if (value.isEmpty()) return false
        return if (pan.tokenKeys.isNotEmpty()) {
            val storageJson = if (value.startsWith("{")) {
                value
            } else {
                when (panKey) {
                    "alipan" -> JSONObject().put("token", value).toString()
                    "pan123" -> JSONObject().put("authorToken", value).toString()
                    "xunlei" -> JSONObject().put("credentials_${TokenKit.WEB_CLIENT_ID}", value).toString()
                    else -> value
                }
            }
            val token = extractToken(storageJson)
            if (token == null) {
                appLog.warn("login", "[$panKey] 手动粘贴 Token 解析失败（${value.take(60)}）")
                false
            } else {
                accounts.setToken(panKey, token)
                _uiState.value = LoginUiState(loggedIn = true, verified = true)
                appLog.info("login", "[$panKey] 手动粘贴 Token 已入库")
                softVerifyToken(token)
                true
            }
        } else {
            val cookie = CookieKit.sanitize(value)
            if (cookie.isEmpty() || !isPlausibleCookie(cookie)) {
                appLog.warn("login", "[$panKey] 手动粘贴 Cookie 形态不通过")
                false
            } else {
                accounts.setCookie(panKey, cookie)
                _uiState.value = LoginUiState(loggedIn = true, verified = true)
                appLog.info("login", "[$panKey] 手动粘贴 Cookie 已入库")
                softVerifyCookie(cookie)
                true
            }
        }
    }

    // ---------- 后台软校验：只打诊断日志，不阻断登录、不清除凭证 ----------

    private fun softVerifyCookie(cookie: String) {
        viewModelScope.launch {
            val result = verifier.verifyCookie(panKey, cookie)
            if (result.ok) {
                appLog.info("login", "[$panKey] 软校验：登录态有效（${result.detail}）")
            } else {
                appLog.warn("login", "[$panKey] 软校验未通过（${result.detail}, conclusive=${result.conclusive}）" +
                    "——凭证已入库，若下载失败请粘贴有效凭证")
            }
        }
    }

    private fun softVerifyToken(token: String) {
        viewModelScope.launch {
            val result = verifier.verifyToken(panKey, token)
            if (result.ok) {
                appLog.info("login", "[$panKey] 软校验：令牌有效（${result.detail}）")
            } else {
                appLog.warn("login", "[$panKey] 软校验未通过（${result.detail}, conclusive=${result.conclusive}）" +
                    "——凭证已入库，若下载失败请粘贴有效凭证")
            }
        }
    }

    private fun softVerifyStored() {
        viewModelScope.launch {
            val result = if (pan.tokenKeys.isNotEmpty()) {
                val token = accounts.getToken(panKey).orEmpty()
                if (token.isBlank()) return@launch else verifier.verifyToken(panKey, token)
            } else {
                val cookie = accounts.getCookie(panKey).orEmpty()
                if (cookie.isBlank()) return@launch else verifier.verifyCookie(panKey, cookie)
            }
            appLog.info("login", "[$panKey] 历史凭证后台软校验：${result.detail}")
        }
    }

    /** 廉价预检：Cookie 形态是否齐全（不发网络请求，挡掉登录前的初始化中间态）。 */
    private fun isPlausibleCookie(cookie: String): Boolean {
        if (pan.authKeys.isEmpty()) return true
        return pan.authKeys.all { cookie.contains("$it=", ignoreCase = true) }
    }

    private fun extractToken(storageJson: String): String? = when (panKey) {
        "alipan" -> TokenKit.alipanRefreshToken(
            runCatching { JSONObject(storageJson).optString("token") }.getOrDefault("")
        )
        "xunlei" -> TokenKit.xunleiCredentials(storageJson)?.toString()
        "pan123" -> {
            val obj = runCatching { JSONObject(storageJson) }.getOrNull()
            val keys = listOf("authorToken", "authorization", "token", "at")
            keys.firstNotNullOfOrNull { k ->
                obj?.optString(k)?.takeIf { it.length > 20 }?.let { TokenKit.pan123Token(it) }
            }
        }
        else -> null
    }
}

data class LoginUiState(
    val loggedIn: Boolean = false,
    val loading: Boolean = false,
    val verified: Boolean = false,
    /** 校验在途——登录页应暂停轮询/禁用手动保存，避免并发重复写库。 */
    val verifying: Boolean = false,
)

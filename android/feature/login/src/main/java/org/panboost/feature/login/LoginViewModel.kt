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
 * 通用网盘登录 ViewModel（v4.3.0 → v0.43 真实校验改造）。
 *
 * v0.43 核心变化：登录态不再靠「Cookie 特征键本地匹配」这种假象判定，
 * 而是经 [CredentialVerifier] 用服务端账号接口**实测**候选凭证——
 * 只有服务端确认可用才入库 + loggedIn=true。这是云析（YunX）验证过的正解，
 * 根治「账号页显示已登录、实际下载时凭证无效」以及「游客/中间态 Cookie 被误存」。
 *
 * 并发与重试：
 * - [LoginUiState.verifying] 在途时登录页暂停轮询与手动保存，避免并发重复写库。
 * - VerifyResult.conclusive=false（网络异常）不判失败，允许凭证变化/超时后重试。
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

    /** 已有凭证（历史登录）后台复验——失效的不让直接进。 */
    fun checkExistingLogin() {
        if (_uiState.value.loggedIn || _uiState.value.verifying) return
        val hasCred = if (pan.tokenKeys.isNotEmpty()) {
            !accounts.getToken(panKey).isNullOrBlank()
        } else {
            !accounts.getCookie(panKey).isNullOrBlank()
        }
        if (!hasCred) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(verifying = true)
            val result = verifyStored()
            _uiState.value = if (result.ok) {
                _uiState.value.copy(loggedIn = true, verifying = false, verified = true)
            } else {
                if (result.conclusive) {
                    accounts.remove(panKey)
                    appLog.warn("login", "[$panKey] 历史凭证实测失效，已清除：${result.detail}")
                }
                _uiState.value.copy(verifying = false)
            }
        }
    }

    /**
     * WebView 采集到的 Cookie → 真实校验 → 通过才入库。
     * @return 校验结果（登录页据此决定是否停止轮询/返回账号页）。
     */
    suspend fun onLoginCookie(cookie: String): CredentialVerifier.VerifyResult {
        if (_uiState.value.loggedIn) return CredentialVerifier.VerifyResult.valid("已登录")
        val clean = CookieKit.sanitize(cookie)
        if (clean.isBlank() || !isPlausibleCookie(clean)) {
            return CredentialVerifier.VerifyResult.invalid("Cookie 未满足特征键")
        }
        _uiState.value = _uiState.value.copy(verifying = true)
        appLog.info("login", "[$panKey] Cookie 候选 ${clean.length} 字，实测校验中…")
        val result = verifier.verifyCookie(panKey, clean)
        _uiState.value = _uiState.value.copy(verifying = false)
        if (result.ok) {
            accounts.setCookie(panKey, clean)
            _uiState.value = LoginUiState(loggedIn = true, verified = true)
            appLog.info("login", "[$panKey] Cookie 实测有效，已入库（${result.detail}）")
        } else {
            appLog.warn("login", "[$panKey] Cookie 未通过校验（${result.detail}, conclusive=${result.conclusive}）")
        }
        return result
    }

    /**
     * Token 型网盘采集：解析 storage JSON → 真实校验 → 通过才入库。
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
        _uiState.value = _uiState.value.copy(verifying = true)
        appLog.info("login", "[$panKey] Token 候选 ${token.length} 字，实测校验中…")
        val result = verifier.verifyToken(panKey, token)
        _uiState.value = _uiState.value.copy(verifying = false)
        if (result.ok) {
            accounts.setToken(panKey, token)
            _uiState.value = LoginUiState(loggedIn = true, verified = true)
            appLog.info("login", "[$panKey] Token 实测有效，已入库（${result.detail}）")
        } else {
            appLog.warn("login", "[$panKey] Token 未通过校验（${result.detail}, conclusive=${result.conclusive}）")
        }
        return result
    }

    /**
     * 手动粘贴凭证兜底：同样经真实校验（避免存进去一个坏凭证）。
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
                val result = verifier.verifyToken(panKey, token)
                if (result.ok) {
                    accounts.setToken(panKey, token)
                    _uiState.value = LoginUiState(loggedIn = true, verified = true)
                    appLog.info("login", "[$panKey] 手动粘贴 Token 实测有效")
                    true
                } else {
                    appLog.warn("login", "[$panKey] 手动粘贴 Token 校验失败：${result.detail}")
                    false
                }
            }
        } else {
            val cookie = CookieKit.sanitize(value)
            if (cookie.isEmpty()) {
                appLog.warn("login", "[$panKey] 手动粘贴 Cookie 解析为空")
                false
            } else {
                val result = verifier.verifyCookie(panKey, cookie)
                if (result.ok) {
                    accounts.setCookie(panKey, cookie)
                    _uiState.value = LoginUiState(loggedIn = true, verified = true)
                    appLog.info("login", "[$panKey] 手动粘贴 Cookie 实测有效")
                    true
                } else {
                    appLog.warn("login", "[$panKey] 手动粘贴 Cookie 校验失败：${result.detail}")
                    false
                }
            }
        }
    }

    /** 校验已存储的凭证（复验历史登录）。 */
    private suspend fun verifyStored(): CredentialVerifier.VerifyResult = when {
        pan.tokenKeys.isNotEmpty() -> {
            val token = accounts.getToken(panKey).orEmpty()
            if (token.isBlank()) CredentialVerifier.VerifyResult.invalid("无 Token")
            else verifier.verifyToken(panKey, token)
        }
        else -> {
            val cookie = accounts.getCookie(panKey).orEmpty()
            if (cookie.isBlank()) CredentialVerifier.VerifyResult.invalid("无 Cookie")
            else verifier.verifyCookie(panKey, cookie)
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

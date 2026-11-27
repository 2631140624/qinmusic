package com.example.data.remote

import android.util.Base64
import com.example.data.model.OpenProxyProtocol
import com.example.data.model.ProxyPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder

data class QrLoginSession(
    val platform: ProxyPlatform,
    val baseUrl: String,
    val key: String,
    val qrUrl: String? = null,
    val qrImageBytes: ByteArray? = null,
    val isDirectPtLogin: Boolean = false
)

sealed interface QrPollResult {
    data object WaitingForScan : QrPollResult
    data class WaitingForConfirm(val nickname: String = "") : QrPollResult
    data object Expired : QrPollResult
    data class Authorized(val cookie: String, val nickname: String = "") : QrPollResult
    data class Error(val message: String) : QrPollResult
}

/**
 * Native Kotlin QR-code login & reverse-proxy Cookie sync client:
 * - NetEase: NeteaseCloudMusicApiEnhanced (/login/qr/key -> /login/qr/create -> /login/qr/check)
 * - KuGou:   KuGouMusicApi (/login/qr/key -> /login/qr/create -> /login/qr/check)
 * - QQ:      Self-hosted QQMusicApi (/login/qrCode) with automatic fallback to official direct
 *            Tencent `ssl.ptlogin2.qq.com/ptqrshow` + `ptqrlogin` (hash33 qrsig) so QR never 404s!
 */
class ProxyAuthClient(
    private val okHttpClient: OkHttpClient
) {
    private val noRedirectClient: OkHttpClient = okHttpClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    suspend fun createQrSession(
        platform: ProxyPlatform,
        baseUrl: String
    ): Result<QrLoginSession> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBase = normalizeBaseUrl(baseUrl).trimEnd('/')
            val ts = System.currentTimeMillis()
            when (platform) {
                ProxyPlatform.NETEASE -> createNeteaseQr(cleanBase, ts)
                ProxyPlatform.KUGOU -> createKugouQr(cleanBase, ts)
                ProxyPlatform.QQ -> createQqQr(cleanBase, ts)
                ProxyPlatform.KUWO, ProxyPlatform.MIGU ->
                    throw IllegalStateException("${platform.displayName}为免登录聚合源，无需扫码即可播放")
            }
        }
    }

    suspend fun pollQrStatus(session: QrLoginSession): QrPollResult = withContext(Dispatchers.IO) {
        val ts = System.currentTimeMillis()
        runCatching {
            when (session.platform) {
                ProxyPlatform.NETEASE -> pollNeteaseQr(session, ts)
                ProxyPlatform.KUGOU -> pollKugouQr(session, ts)
                ProxyPlatform.QQ -> {
                    if (session.isDirectPtLogin) {
                        pollDirectQqPtLogin(session, ts)
                    } else {
                        pollProxyQqQr(session, ts)
                    }
                }
                ProxyPlatform.KUWO, ProxyPlatform.MIGU -> QrPollResult.Expired
            }
        }.getOrElse { err ->
            QrPollResult.Error(err.message ?: "轮询登录状态失败")
        }
    }

    suspend fun syncCookieWithServer(
        platform: ProxyPlatform,
        baseUrl: String,
        cookie: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanBase = normalizeBaseUrl(baseUrl).trimEnd('/')
            val trimmedCookie = cookie.trim()
            if (trimmedCookie.isBlank()) throw IllegalArgumentException("Cookie 不能为空")

            when (platform) {
                ProxyPlatform.QQ -> {
                    val jsonBody = JSONObject().put("data", trimmedCookie).toString()
                        .toRequestBody("application/json; charset=utf-8".toMediaType())
                    val postReq = Request.Builder()
                        .url("$cleanBase/user/setCookie")
                        .post(jsonBody)
                        .header("User-Agent", USER_AGENT)
                        .build()
                    val synced = runCatching {
                        okHttpClient.newCall(postReq).execute().use { it.isSuccessful }
                    }.getOrDefault(false)
                    if (!synced) {
                        val encoded = URLEncoder.encode(trimmedCookie, "UTF-8")
                        runCatching { executeGet("$cleanBase/user/setCookie?data=$encoded") }
                    }
                    "QQ音乐已授权账号"
                }

                ProxyPlatform.NETEASE -> fetchNeteaseNickname(cleanBase, trimmedCookie).ifBlank { "网易云已授权账号" }
                ProxyPlatform.KUGOU -> "酷狗已授权账号"
                ProxyPlatform.KUWO, ProxyPlatform.MIGU -> "${platform.shortName}免登录"
            }
        }
    }

    // --- 1. NetEase QR Login ---
    private fun createNeteaseQr(base: String, ts: Long): QrLoginSession {
        val keyRoot = JSONObject(executeGet("$base/login/qr/key?timestamp=$ts"))
        val unikey = keyRoot.optJSONObject("data")?.optString("unikey")
            ?.takeIf { it.isNotBlank() }
            ?: keyRoot.optString("unikey").takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("该反代节点未开启 /login/qr/key 接口，请填入自建 NeteaseCloudMusicApi 地址")

        val encodedKey = URLEncoder.encode(unikey, "UTF-8")
        val createRoot = JSONObject(executeGet("$base/login/qr/create?key=$encodedKey&qrimg=true&timestamp=$ts"))
        val data = createRoot.optJSONObject("data") ?: createRoot
        val qrUrl = data.optString("qrurl").takeIf { it.startsWith("http") }
        val qrImgBase64 = data.optString("qrimg").takeIf { it.isNotBlank() }

        return QrLoginSession(
            platform = ProxyPlatform.NETEASE,
            baseUrl = base,
            key = unikey,
            qrUrl = qrUrl,
            qrImageBytes = decodeBase64Image(qrImgBase64)
        )
    }

    private fun pollNeteaseQr(session: QrLoginSession, ts: Long): QrPollResult {
        val encodedKey = URLEncoder.encode(session.key, "UTF-8")
        val obj = JSONObject(
            executeGet("${session.baseUrl}/login/qr/check?key=$encodedKey&noCookie=true&timestamp=$ts")
        )
        return when (obj.optInt("code", -1)) {
            800 -> QrPollResult.Expired
            801 -> QrPollResult.WaitingForScan
            802 -> QrPollResult.WaitingForConfirm(obj.optString("nickname"))
            803 -> {
                val cookie = obj.optString("cookie").trim()
                if (cookie.isBlank()) {
                    QrPollResult.Error("扫码成功但反代未返回 Cookie")
                } else {
                    val nickname = fetchNeteaseNickname(session.baseUrl, cookie)
                    QrPollResult.Authorized(cookie = cookie, nickname = nickname)
                }
            }
            else -> QrPollResult.WaitingForScan
        }
    }

    private fun fetchNeteaseNickname(base: String, cookie: String): String {
        return runCatching {
            val encodedCookie = URLEncoder.encode(cookie, "UTF-8")
            val body = executeGet("$base/login/status?cookie=$encodedCookie&timestamp=${System.currentTimeMillis()}", cookie)
            val root = JSONObject(body)
            val data = root.optJSONObject("data") ?: root
            data.optJSONObject("profile")?.optString("nickname").orEmpty()
        }.getOrDefault("")
    }

    // --- 2. KuGou QR Login ---
    private fun createKugouQr(base: String, ts: Long): QrLoginSession {
        val keyRoot = JSONObject(executeGet("$base/login/qr/key?timestamp=$ts"))
        val data = keyRoot.optJSONObject("data") ?: keyRoot
        val key = data.optString("qrcode").ifBlank { data.optString("key") }
            .ifBlank { data.optString("unikey") }
            .takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("该反代节点未开启 /login/qr/key 接口，请填入自建 KuGouMusicApi 地址")

        val encodedKey = URLEncoder.encode(key, "UTF-8")
        val createRoot = JSONObject(executeGet("$base/login/qr/create?key=$encodedKey&qrimg=true&timestamp=$ts"))
        val createData = createRoot.optJSONObject("data") ?: createRoot
        val qrUrl = createData.optString("url").ifBlank { createData.optString("qrurl") }
            .takeIf { it.startsWith("http") }
        val qrImgBase64 = createData.optString("base64").ifBlank { createData.optString("qrimg") }
            .takeIf { it.isNotBlank() }

        return QrLoginSession(
            platform = ProxyPlatform.KUGOU,
            baseUrl = base,
            key = key,
            qrUrl = qrUrl,
            qrImageBytes = decodeBase64Image(qrImgBase64)
        )
    }

    private fun pollKugouQr(session: QrLoginSession, ts: Long): QrPollResult {
        val encodedKey = URLEncoder.encode(session.key, "UTF-8")
        val root = JSONObject(executeGet("${session.baseUrl}/login/qr/check?key=$encodedKey&timestamp=$ts"))
        val data = root.optJSONObject("data") ?: root
        val status = data.optInt("status", root.optInt("status", -1))
        return when (status) {
            0 -> QrPollResult.Expired
            1 -> QrPollResult.WaitingForScan
            2 -> QrPollResult.WaitingForConfirm(data.optString("nickname"))
            4 -> {
                val token = data.optString("token")
                val userid = data.optString("userid")
                val rawCookie = data.optString("cookie").ifBlank { root.optString("cookie") }
                val finalCookie = when {
                    rawCookie.isNotBlank() -> rawCookie
                    token.isNotBlank() && userid.isNotBlank() -> "token=$token; userid=$userid"
                    token.isNotBlank() -> "token=$token"
                    else -> ""
                }
                if (finalCookie.isBlank()) {
                    QrPollResult.Error("酷狗扫码成功，但未提取到 token 凭证")
                } else {
                    QrPollResult.Authorized(
                        cookie = finalCookie,
                        nickname = data.optString("nickname").ifBlank { "酷狗已授权账号" }
                    )
                }
            }
            else -> QrPollResult.WaitingForScan
        }
    }

    // --- 3. QQ Music QR Login (Custom Proxy first -> Official Direct Tencent ptqrshow fallback) ---
    private fun createQqQr(base: String, ts: Long): QrLoginSession {
        val isCustomProxy = base != OpenProxyProtocol.QQ_MUSIC_API.defaultEndpoint.trimEnd('/') &&
            !base.contains("gdstudio.xyz") &&
            !base.contains("meting")

        // Try user's custom self-hosted QQMusicApi QR endpoint first if configured
        if (isCustomProxy) {
            val proxyPaths = listOf(
                "$base/login/qrCode?t=$ts",
                "$base/qq-login-qr?t=$ts",
                "$base/user/getLoginQr?t=$ts"
            )
            for (url in proxyPaths) {
                val proxySession = tryFetchProxyQqQr(base, url, ts)
                if (proxySession != null) return proxySession
            }
        }

        // Direct official Tencent QQ Music ptlogin2 QR channel — never 404s!
        return createDirectQqPtLoginQr(base)
    }

    private fun tryFetchProxyQqQr(base: String, url: String, ts: Long): QrLoginSession? {
        return runCatching {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .build()
            okHttpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@runCatching null
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                val setCookies = resp.headers("Set-Cookie").joinToString("; ")
                if (contentType.startsWith("image/")) {
                    val bytes = resp.body?.bytes()?.takeIf { it.isNotEmpty() } ?: return@runCatching null
                    val qrSig = extractCookieValue(setCookies, "qrsig").ifBlank { ts.toString() }
                    QrLoginSession(
                        platform = ProxyPlatform.QQ,
                        baseUrl = base,
                        key = qrSig,
                        qrImageBytes = bytes,
                        isDirectPtLogin = false
                    )
                } else {
                    val body = resp.body?.string().orEmpty()
                    val root = JSONObject(body)
                    val data = root.optJSONObject("data") ?: root
                    val imgBase64 = data.optString("img")
                        .ifBlank { data.optString("qrimg") }
                        .ifBlank { data.optString("qrcode") }
                        .ifBlank { data.optString("base64") }
                    val qrUrl = data.optString("url")
                        .ifBlank { data.optString("qrurl") }
                        .takeIf { it.startsWith("http") }
                    val key = data.optString("ptqrtoken")
                        .ifBlank { data.optString("qrsig") }
                        .ifBlank { data.optString("key") }
                        .ifBlank { extractCookieValue(setCookies, "qrsig") }
                        .ifBlank { ts.toString() }
                    val bytes = decodeBase64Image(imgBase64)
                    if (bytes == null && qrUrl == null) return@runCatching null
                    QrLoginSession(
                        platform = ProxyPlatform.QQ,
                        baseUrl = base,
                        key = key,
                        qrUrl = qrUrl,
                        qrImageBytes = bytes,
                        isDirectPtLogin = false
                    )
                }
            }
        }.getOrNull()
    }

    private fun createDirectQqPtLoginQr(proxyBaseUrl: String): QrLoginSession {
        val randomT = Math.random().toString()
        val url = "https://ssl.ptlogin2.qq.com/ptqrshow" +
            "?appid=716027609&e=2&l=M&s=3&d=72&v=4&t=$randomT&daid=383&pt_3rd_aid=100497308"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", DESKTOP_UA)
            .header("Referer", "https://xui.ptlogin2.qq.com/")
            .build()

        okHttpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("QQ 官方扫码通道请求失败 (HTTP ${resp.code})")
            }
            val bytes = resp.body?.bytes()?.takeIf { it.isNotEmpty() }
                ?: throw IllegalStateException("QQ 官方扫码通道未返回二维码图片")
            val setCookies = resp.headers("Set-Cookie").joinToString("; ")
            val qrsig = extractCookieValue(setCookies, "qrsig")
            if (qrsig.isBlank()) {
                throw IllegalStateException("未获取到 QQ 扫码会话 qrsig")
            }
            return QrLoginSession(
                platform = ProxyPlatform.QQ,
                baseUrl = proxyBaseUrl,
                key = qrsig,
                qrUrl = "https://y.qq.com/",
                qrImageBytes = bytes,
                isDirectPtLogin = true
            )
        }
    }

    private fun pollDirectQqPtLogin(session: QrLoginSession, ts: Long): QrPollResult {
        val ptqrtoken = hash33(session.key)
        val u1 = URLEncoder.encode("https://graph.qq.com/oauth2.0/login_jump", "UTF-8")
        val checkUrl = "https://ssl.ptlogin2.qq.com/ptqrlogin" +
            "?u1=$u1&ptqrtoken=$ptqrtoken&ptredirect=0&h=1&t=1&g=1&from_ui=1" +
            "&ptlang=2052&action=0-0-$ts&js_ver=20102616&js_type=1" +
            "&login_sig=&pt_uistyle=40&aid=716027609&daid=383&pt_3rd_aid=100497308"

        val request = Request.Builder()
            .url(checkUrl)
            .header("User-Agent", DESKTOP_UA)
            .header("Referer", "https://xui.ptlogin2.qq.com/")
            .header("Cookie", "qrsig=${session.key}")
            .build()

        okHttpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return QrPollResult.Error("QQ 登录状态查询失败 (${resp.code})")
            val body = resp.body?.string().orEmpty()
            val setCookies = resp.headers("Set-Cookie")

            // Response format: ptuiCB('66','0','','0','二维码未失效。','')
            val fields = Regex("'([^']*)'").findAll(body).map { it.groupValues[1] }.toList()
            val code = fields.getOrNull(0)?.toIntOrNull() ?: -1
            val redirectUrl = fields.getOrNull(2).orEmpty()
            val nickname = fields.getOrNull(5).orEmpty()

            return when (code) {
                66 -> QrPollResult.WaitingForScan
                67 -> QrPollResult.WaitingForConfirm(nickname)
                65 -> QrPollResult.Expired
                0 -> {
                    val collectedCookies = linkedMapOf<String, String>()
                    parseCookiesIntoMap(setCookies, collectedCookies)
                    if (redirectUrl.startsWith("http")) {
                        followAndCollectCookies(redirectUrl, collectedCookies)
                    }
                    val cookieString = collectedCookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
                    if (cookieString.isBlank()) {
                        QrPollResult.Error("QQ 扫码已确认，但未返回会话 Cookie")
                    } else {
                        QrPollResult.Authorized(
                            cookie = cookieString,
                            nickname = nickname.ifBlank { "QQ音乐已授权账号" }
                        )
                    }
                }
                else -> QrPollResult.WaitingForScan
            }
        }
    }

    private fun followAndCollectCookies(startUrl: String, cookieMap: MutableMap<String, String>) {
        var currentUrl = startUrl
        repeat(4) {
            val cookieHeader = cookieMap.entries.joinToString("; ") { "${it.key}=${it.value}" }
            val req = Request.Builder()
                .url(currentUrl)
                .header("User-Agent", DESKTOP_UA)
                .apply { if (cookieHeader.isNotBlank()) header("Cookie", cookieHeader) }
                .build()
            val nextLocation = runCatching {
                noRedirectClient.newCall(req).execute().use { resp ->
                    parseCookiesIntoMap(resp.headers("Set-Cookie"), cookieMap)
                    resp.header("Location")
                }
            }.getOrNull()
            if (nextLocation.isNullOrBlank() || !nextLocation.startsWith("http")) return
            currentUrl = nextLocation
        }
    }

    private fun pollProxyQqQr(session: QrLoginSession, ts: Long): QrPollResult {
        val encodedKey = URLEncoder.encode(session.key, "UTF-8")
        val checkUrls = listOf(
            "${session.baseUrl}/login/check?ptqrtoken=$encodedKey&qrsig=$encodedKey&t=$ts",
            "${session.baseUrl}/check-login?qrsig=$encodedKey&t=$ts"
        )
        for (url in checkUrls) {
            val result = runCatching {
                val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
                okHttpClient.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching null
                    val setCookie = resp.headers("Set-Cookie").joinToString("; ")
                    val root = JSONObject(resp.body?.string().orEmpty())
                    val data = root.optJSONObject("data") ?: root
                    val code = data.optInt("code", root.optInt("code", root.optInt("result", -1)))
                    val msg = data.optString("msg").ifBlank { root.optString("message") }
                    val cookie = data.optString("cookie")
                        .ifBlank { root.optString("cookie") }
                        .ifBlank {
                            val uin = data.optString("uin").ifBlank { data.optString("musicid") }
                            val keyst = data.optString("qm_keyst").ifBlank { data.optString("musickey") }
                            if (uin.isNotBlank() && keyst.isNotBlank()) "uin=$uin; qm_keyst=$keyst" else setCookie
                        }

                    when {
                        cookie.contains("qm_keyst=") || cookie.contains("musickey=") || code == 0 || code == 803 -> {
                            if (cookie.isNotBlank()) {
                                QrPollResult.Authorized(cookie, data.optString("nickname").ifBlank { "QQ音乐已授权账号" })
                            } else {
                                QrPollResult.WaitingForScan
                            }
                        }
                        code == 65 || code == 800 || msg.contains("失效") || msg.contains("过期") -> QrPollResult.Expired
                        code == 67 || code == 802 || msg.contains("认证") || msg.contains("确认") -> QrPollResult.WaitingForConfirm()
                        else -> QrPollResult.WaitingForScan
                    }
                }
            }.getOrNull()
            if (result != null) return result
        }
        return QrPollResult.WaitingForScan
    }

    // --- Helpers ---
    private fun hash33(s: String): Int {
        var e = 0
        for (ch in s) {
            e += (e shl 5) + ch.code
        }
        return e and 0x7fffffff
    }

    private fun parseCookiesIntoMap(headers: List<String>, target: MutableMap<String, String>) {
        headers.forEach { raw ->
            val pair = raw.substringBefore(";").trim()
            val eqIdx = pair.indexOf('=')
            if (eqIdx > 0) {
                val key = pair.substring(0, eqIdx).trim()
                val value = pair.substring(eqIdx + 1).trim()
                if (key.isNotBlank() && value.isNotBlank()) {
                    target[key] = value
                }
            }
        }
    }

    private fun executeGet(url: String, cookie: String? = null): String {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json, text/plain, */*")
        if (!cookie.isNullOrBlank()) {
            builder.header("Cookie", cookie)
        }
        okHttpClient.newCall(builder.build()).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("反代接口返回 HTTP ${resp.code}")
            }
            return resp.body?.string().orEmpty()
        }
    }

    private fun decodeBase64Image(raw: String?): ByteArray? {
        if (raw.isNullOrBlank()) return null
        val payload = raw.substringAfter("base64,", raw).trim()
        return runCatching { Base64.decode(payload, Base64.DEFAULT) }.getOrNull()
    }

    private fun extractCookieValue(cookieHeader: String, name: String): String {
        if (cookieHeader.isBlank()) return ""
        val regex = Regex("""(?:^|;\s*)${Regex.escape(name)}=([^;]+)""")
        return regex.find(cookieHeader)?.groupValues?.getOrNull(1).orEmpty()
    }

    private fun normalizeBaseUrl(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) trimmed else "https://$trimmed"
    }

    companion object {
        private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14) QingYinPlayer/1.0"
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    }
}

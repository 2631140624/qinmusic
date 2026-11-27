package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.MusicSourceType
import com.example.data.model.OpenProxyProtocol
import com.example.data.model.ProxyPlatform
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.sourceConfigDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "qingyin_source_config"
)

data class ProxyAccountInfo(
    val cookie: String = "",
    val nickname: String = ""
) {
    val isLoggedIn: Boolean
        get() = cookie.isNotBlank()
}

data class ChineseProxySettings(
    val neteaseProtocol: OpenProxyProtocol = OpenProxyProtocol.GDSTUDIO,
    val neteaseBaseUrl: String = OpenProxyProtocol.GDSTUDIO.defaultEndpoint,
    val neteaseUserConfigured: Boolean = false,
    val neteaseAutoLatencyMs: Long? = null,
    val qqProtocol: OpenProxyProtocol = OpenProxyProtocol.GDSTUDIO,
    val qqBaseUrl: String = OpenProxyProtocol.GDSTUDIO.defaultEndpoint,
    val qqUserConfigured: Boolean = false,
    val qqAutoLatencyMs: Long? = null,
    val kugouProtocol: OpenProxyProtocol = OpenProxyProtocol.GDSTUDIO,
    val kugouBaseUrl: String = OpenProxyProtocol.GDSTUDIO.defaultEndpoint,
    val kugouUserConfigured: Boolean = false,
    val kugouAutoLatencyMs: Long? = null,
    val preferredBitrate: Int = 320,
    val neteaseAccount: ProxyAccountInfo = ProxyAccountInfo(),
    val qqAccount: ProxyAccountInfo = ProxyAccountInfo(),
    val kugouAccount: ProxyAccountInfo = ProxyAccountInfo()
) {
    fun accountFor(platform: ProxyPlatform): ProxyAccountInfo = when (platform) {
        ProxyPlatform.NETEASE -> neteaseAccount
        ProxyPlatform.QQ -> qqAccount
        ProxyPlatform.KUGOU -> kugouAccount
    }

    fun protocolFor(platform: ProxyPlatform): OpenProxyProtocol = when (platform) {
        ProxyPlatform.NETEASE -> neteaseProtocol
        ProxyPlatform.QQ -> qqProtocol
        ProxyPlatform.KUGOU -> kugouProtocol
    }

    fun baseUrlFor(platform: ProxyPlatform): String = when (platform) {
        ProxyPlatform.NETEASE -> neteaseBaseUrl
        ProxyPlatform.QQ -> qqBaseUrl
        ProxyPlatform.KUGOU -> kugouBaseUrl
    }

    fun isUserConfigured(platform: ProxyPlatform): Boolean = when (platform) {
        ProxyPlatform.NETEASE -> neteaseUserConfigured
        ProxyPlatform.QQ -> qqUserConfigured
        ProxyPlatform.KUGOU -> kugouUserConfigured
    }

    fun autoLatencyMsFor(platform: ProxyPlatform): Long? = when (platform) {
        ProxyPlatform.NETEASE -> neteaseAutoLatencyMs
        ProxyPlatform.QQ -> qqAutoLatencyMs
        ProxyPlatform.KUGOU -> kugouAutoLatencyMs
    }
}

data class SourceManagerConfig(
    val activeSource: MusicSourceType = MusicSourceType.NETEASE_PROXY,
    val enabledSources: List<MusicSourceType> = MusicSourceType.onlineSources,
    val proxySettings: ChineseProxySettings = ChineseProxySettings()
) {
    val activeSourceValid: MusicSourceType
        get() = if (activeSource in enabledSources) activeSource else enabledSources.firstOrNull() ?: MusicSourceType.NETEASE_PROXY
}

/**
 * Centralized Audio Source Configuration Manager.
 * Persists active source, enabled source visibility, Chinese MIT open-proxy endpoints/protocols,
 * user-override flags (so startup auto-probing never overwrites user-saved configs),
 * auto-probed lowest-latency metadata, reverse-proxy credentials, and preferred bitrate.
 */
class MusicSourceConfigManager(private val context: Context) {

    private object Keys {
        val ACTIVE_SOURCE = stringPreferencesKey("active_source_id")
        val ENABLED_SOURCES = stringSetPreferencesKey("enabled_source_ids")
        val NETEASE_PROTOCOL = stringPreferencesKey("netease_protocol")
        val NETEASE_BASE_URL = stringPreferencesKey("netease_base_url")
        val NETEASE_USER_CONFIGURED = booleanPreferencesKey("netease_user_configured")
        val NETEASE_AUTO_LATENCY_MS = longPreferencesKey("netease_auto_latency_ms")

        val QQ_PROTOCOL = stringPreferencesKey("qq_protocol")
        val QQ_BASE_URL = stringPreferencesKey("qq_base_url")
        val QQ_USER_CONFIGURED = booleanPreferencesKey("qq_user_configured")
        val QQ_AUTO_LATENCY_MS = longPreferencesKey("qq_auto_latency_ms")

        val KUGOU_PROTOCOL = stringPreferencesKey("kugou_protocol")
        val KUGOU_BASE_URL = stringPreferencesKey("kugou_base_url")
        val KUGOU_USER_CONFIGURED = booleanPreferencesKey("kugou_user_configured")
        val KUGOU_AUTO_LATENCY_MS = longPreferencesKey("kugou_auto_latency_ms")

        val PREFERRED_BITRATE = intPreferencesKey("preferred_bitrate")

        val NETEASE_COOKIE = stringPreferencesKey("netease_cookie")
        val NETEASE_NICKNAME = stringPreferencesKey("netease_nickname")
        val QQ_COOKIE = stringPreferencesKey("qq_cookie")
        val QQ_NICKNAME = stringPreferencesKey("qq_nickname")
        val KUGOU_COOKIE = stringPreferencesKey("kugou_cookie")
        val KUGOU_NICKNAME = stringPreferencesKey("kugou_nickname")
    }

    val configFlow: Flow<SourceManagerConfig> = context.sourceConfigDataStore.data.map { prefs ->
        val enabledIds = prefs[Keys.ENABLED_SOURCES]
        val enabledList = if (enabledIds.isNullOrEmpty()) {
            MusicSourceType.onlineSources
        } else {
            MusicSourceType.onlineSources.filter { it.id in enabledIds }.ifEmpty {
                listOf(MusicSourceType.NETEASE_PROXY)
            }
        }

        val active = MusicSourceType.fromId(
            prefs[Keys.ACTIVE_SOURCE] ?: MusicSourceType.NETEASE_PROXY.id
        )
        val neteaseProto = OpenProxyProtocol.fromId(
            prefs[Keys.NETEASE_PROTOCOL] ?: OpenProxyProtocol.GDSTUDIO.id
        )
        val qqProto = OpenProxyProtocol.fromId(
            prefs[Keys.QQ_PROTOCOL] ?: OpenProxyProtocol.GDSTUDIO.id
        )
        val kugouProto = OpenProxyProtocol.fromId(
            prefs[Keys.KUGOU_PROTOCOL] ?: OpenProxyProtocol.GDSTUDIO.id
        )

        SourceManagerConfig(
            activeSource = active,
            enabledSources = enabledList,
            proxySettings = ChineseProxySettings(
                neteaseProtocol = neteaseProto,
                neteaseBaseUrl = prefs[Keys.NETEASE_BASE_URL]
                    ?.takeIf { it.isNotBlank() } ?: neteaseProto.defaultEndpoint,
                neteaseUserConfigured = prefs[Keys.NETEASE_USER_CONFIGURED] ?: false,
                neteaseAutoLatencyMs = prefs[Keys.NETEASE_AUTO_LATENCY_MS],
                qqProtocol = qqProto,
                qqBaseUrl = prefs[Keys.QQ_BASE_URL]
                    ?.takeIf { it.isNotBlank() } ?: qqProto.defaultEndpoint,
                qqUserConfigured = prefs[Keys.QQ_USER_CONFIGURED] ?: false,
                qqAutoLatencyMs = prefs[Keys.QQ_AUTO_LATENCY_MS],
                kugouProtocol = kugouProto,
                kugouBaseUrl = prefs[Keys.KUGOU_BASE_URL]
                    ?.takeIf { it.isNotBlank() } ?: kugouProto.defaultEndpoint,
                kugouUserConfigured = prefs[Keys.KUGOU_USER_CONFIGURED] ?: false,
                kugouAutoLatencyMs = prefs[Keys.KUGOU_AUTO_LATENCY_MS],
                preferredBitrate = prefs[Keys.PREFERRED_BITRATE] ?: 320,
                neteaseAccount = ProxyAccountInfo(
                    cookie = prefs[Keys.NETEASE_COOKIE].orEmpty(),
                    nickname = prefs[Keys.NETEASE_NICKNAME].orEmpty()
                ),
                qqAccount = ProxyAccountInfo(
                    cookie = prefs[Keys.QQ_COOKIE].orEmpty(),
                    nickname = prefs[Keys.QQ_NICKNAME].orEmpty()
                ),
                kugouAccount = ProxyAccountInfo(
                    cookie = prefs[Keys.KUGOU_COOKIE].orEmpty(),
                    nickname = prefs[Keys.KUGOU_NICKNAME].orEmpty()
                )
            )
        )
    }

    suspend fun currentConfig(): SourceManagerConfig = configFlow.first()

    suspend fun setActiveSource(source: MusicSourceType) {
        context.sourceConfigDataStore.edit { prefs ->
            prefs[Keys.ACTIVE_SOURCE] = source.id
            val current = prefs[Keys.ENABLED_SOURCES]
            if (current != null && source.id !in current) {
                prefs[Keys.ENABLED_SOURCES] = current + source.id
            }
        }
    }

    suspend fun toggleSourceEnabled(source: MusicSourceType, enabled: Boolean) {
        context.sourceConfigDataStore.edit { prefs ->
            val current = prefs[Keys.ENABLED_SOURCES]?.toMutableSet()
                ?: MusicSourceType.onlineSources.map { it.id }.toMutableSet()
            if (enabled) {
                current.add(source.id)
            } else if (current.size > 1) {
                current.remove(source.id)
            }
            prefs[Keys.ENABLED_SOURCES] = current
            if (!enabled && prefs[Keys.ACTIVE_SOURCE] == source.id) {
                prefs[Keys.ACTIVE_SOURCE] = MusicSourceType.onlineSources
                    .firstOrNull { it.id in current }?.id ?: MusicSourceType.NETEASE_PROXY.id
            }
        }
    }

    suspend fun enableChineseSourcesOnly() {
        val chineseIds = MusicSourceType.chineseOnlineSources.map { it.id }.toSet() +
            MusicSourceType.OPENSUBSONIC.id
        context.sourceConfigDataStore.edit { prefs ->
            prefs[Keys.ENABLED_SOURCES] = chineseIds
            val active = prefs[Keys.ACTIVE_SOURCE]
            if (active == null || active !in chineseIds) {
                prefs[Keys.ACTIVE_SOURCE] = MusicSourceType.NETEASE_PROXY.id
            }
        }
    }

    suspend fun enableAllSources() {
        context.sourceConfigDataStore.edit { prefs ->
            prefs[Keys.ENABLED_SOURCES] = MusicSourceType.onlineSources.map { it.id }.toSet()
        }
    }

    suspend fun updateNeteaseProxy(protocol: OpenProxyProtocol, baseUrl: String) {
        val cleanUrl = baseUrl.trim().ifBlank { protocol.defaultEndpoint }
        context.sourceConfigDataStore.edit { prefs ->
            prefs[Keys.NETEASE_PROTOCOL] = protocol.id
            prefs[Keys.NETEASE_BASE_URL] = cleanUrl
            prefs[Keys.NETEASE_USER_CONFIGURED] = true
            prefs.remove(Keys.NETEASE_AUTO_LATENCY_MS)
        }
    }

    suspend fun updateQqProxy(protocol: OpenProxyProtocol, baseUrl: String) {
        val cleanUrl = baseUrl.trim().ifBlank { protocol.defaultEndpoint }
        context.sourceConfigDataStore.edit { prefs ->
            prefs[Keys.QQ_PROTOCOL] = protocol.id
            prefs[Keys.QQ_BASE_URL] = cleanUrl
            prefs[Keys.QQ_USER_CONFIGURED] = true
            prefs.remove(Keys.QQ_AUTO_LATENCY_MS)
        }
    }

    suspend fun updateKugouProxy(protocol: OpenProxyProtocol, baseUrl: String) {
        val cleanUrl = baseUrl.trim().ifBlank { protocol.defaultEndpoint }
        context.sourceConfigDataStore.edit { prefs ->
            prefs[Keys.KUGOU_PROTOCOL] = protocol.id
            prefs[Keys.KUGOU_BASE_URL] = cleanUrl
            prefs[Keys.KUGOU_USER_CONFIGURED] = true
            prefs.remove(Keys.KUGOU_AUTO_LATENCY_MS)
        }
    }

    /**
     * Atomically applies the fastest verified open-proxy node found by startup auto-probing.
     * Unless [forceOverride] is true, strictly respects user-saved configuration and will NOT
     * overwrite any platform where `*_USER_CONFIGURED == true`.
     */
    suspend fun applyAutoSelectedProxy(
        platform: ProxyPlatform,
        protocol: OpenProxyProtocol,
        baseUrl: String,
        latencyMs: Long,
        forceOverride: Boolean = false
    ): Boolean {
        var applied = false
        context.sourceConfigDataStore.edit { prefs ->
            val userKey = when (platform) {
                ProxyPlatform.NETEASE -> Keys.NETEASE_USER_CONFIGURED
                ProxyPlatform.QQ -> Keys.QQ_USER_CONFIGURED
                ProxyPlatform.KUGOU -> Keys.KUGOU_USER_CONFIGURED
            }
            if (!forceOverride && (prefs[userKey] == true)) {
                return@edit
            }
            when (platform) {
                ProxyPlatform.NETEASE -> {
                    prefs[Keys.NETEASE_PROTOCOL] = protocol.id
                    prefs[Keys.NETEASE_BASE_URL] = baseUrl
                    prefs[Keys.NETEASE_USER_CONFIGURED] = false
                    prefs[Keys.NETEASE_AUTO_LATENCY_MS] = latencyMs
                }
                ProxyPlatform.QQ -> {
                    prefs[Keys.QQ_PROTOCOL] = protocol.id
                    prefs[Keys.QQ_BASE_URL] = baseUrl
                    prefs[Keys.QQ_USER_CONFIGURED] = false
                    prefs[Keys.QQ_AUTO_LATENCY_MS] = latencyMs
                }
                ProxyPlatform.KUGOU -> {
                    prefs[Keys.KUGOU_PROTOCOL] = protocol.id
                    prefs[Keys.KUGOU_BASE_URL] = baseUrl
                    prefs[Keys.KUGOU_USER_CONFIGURED] = false
                    prefs[Keys.KUGOU_AUTO_LATENCY_MS] = latencyMs
                }
            }
            applied = true
        }
        return applied
    }

    suspend fun saveProxyAccount(platform: ProxyPlatform, cookie: String, nickname: String = "") {
        val cleanCookie = cookie.trim()
        val cleanName = nickname.trim().ifBlank { "${platform.shortName}已授权账号" }
        context.sourceConfigDataStore.edit { prefs ->
            when (platform) {
                ProxyPlatform.NETEASE -> {
                    prefs[Keys.NETEASE_COOKIE] = cleanCookie
                    prefs[Keys.NETEASE_NICKNAME] = cleanName
                }
                ProxyPlatform.QQ -> {
                    prefs[Keys.QQ_COOKIE] = cleanCookie
                    prefs[Keys.QQ_NICKNAME] = cleanName
                }
                ProxyPlatform.KUGOU -> {
                    prefs[Keys.KUGOU_COOKIE] = cleanCookie
                    prefs[Keys.KUGOU_NICKNAME] = cleanName
                }
            }
        }
    }

    suspend fun clearProxyAccount(platform: ProxyPlatform) {
        context.sourceConfigDataStore.edit { prefs ->
            when (platform) {
                ProxyPlatform.NETEASE -> {
                    prefs.remove(Keys.NETEASE_COOKIE)
                    prefs.remove(Keys.NETEASE_NICKNAME)
                }
                ProxyPlatform.QQ -> {
                    prefs.remove(Keys.QQ_COOKIE)
                    prefs.remove(Keys.QQ_NICKNAME)
                }
                ProxyPlatform.KUGOU -> {
                    prefs.remove(Keys.KUGOU_COOKIE)
                    prefs.remove(Keys.KUGOU_NICKNAME)
                }
            }
        }
    }

    suspend fun setPreferredBitrate(bitrate: Int) {
        context.sourceConfigDataStore.edit { prefs ->
            prefs[Keys.PREFERRED_BITRATE] = bitrate
        }
    }

    suspend fun resetDefaults() {
        context.sourceConfigDataStore.edit { prefs ->
            prefs.clear()
        }
    }
}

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
import com.example.data.model.AudioQuality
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
    val kuwoProtocol: OpenProxyProtocol = OpenProxyProtocol.GDSTUDIO,
    val kuwoBaseUrl: String = OpenProxyProtocol.GDSTUDIO.defaultEndpoint,
    val kuwoUserConfigured: Boolean = false,
    val kuwoAutoLatencyMs: Long? = null,
    val miguProtocol: OpenProxyProtocol = OpenProxyProtocol.GDSTUDIO,
    val miguBaseUrl: String = OpenProxyProtocol.GDSTUDIO.defaultEndpoint,
    val miguUserConfigured: Boolean = false,
    val miguAutoLatencyMs: Long? = null,
    val preferredBitrate: Int = 320,
    val neteaseAccount: ProxyAccountInfo = ProxyAccountInfo(),
    val qqAccount: ProxyAccountInfo = ProxyAccountInfo(),
    val kugouAccount: ProxyAccountInfo = ProxyAccountInfo()
) {
    val audioQuality: AudioQuality
        get() = AudioQuality.fromBitrate(preferredBitrate)

    fun accountFor(platform: ProxyPlatform): ProxyAccountInfo = when (platform) {
        ProxyPlatform.NETEASE -> neteaseAccount
        ProxyPlatform.QQ -> qqAccount
        ProxyPlatform.KUGOU -> kugouAccount
        ProxyPlatform.KUWO, ProxyPlatform.MIGU -> ProxyAccountInfo()
    }

    fun protocolFor(platform: ProxyPlatform): OpenProxyProtocol = when (platform) {
        ProxyPlatform.NETEASE -> neteaseProtocol
        ProxyPlatform.QQ -> qqProtocol
        ProxyPlatform.KUGOU -> kugouProtocol
        ProxyPlatform.KUWO -> kuwoProtocol
        ProxyPlatform.MIGU -> miguProtocol
    }

    fun baseUrlFor(platform: ProxyPlatform): String = when (platform) {
        ProxyPlatform.NETEASE -> neteaseBaseUrl
        ProxyPlatform.QQ -> qqBaseUrl
        ProxyPlatform.KUGOU -> kugouBaseUrl
        ProxyPlatform.KUWO -> kuwoBaseUrl
        ProxyPlatform.MIGU -> miguBaseUrl
    }

    fun isUserConfigured(platform: ProxyPlatform): Boolean = when (platform) {
        ProxyPlatform.NETEASE -> neteaseUserConfigured
        ProxyPlatform.QQ -> qqUserConfigured
        ProxyPlatform.KUGOU -> kugouUserConfigured
        ProxyPlatform.KUWO -> kuwoUserConfigured
        ProxyPlatform.MIGU -> miguUserConfigured
    }

    fun autoLatencyMsFor(platform: ProxyPlatform): Long? = when (platform) {
        ProxyPlatform.NETEASE -> neteaseAutoLatencyMs
        ProxyPlatform.QQ -> qqAutoLatencyMs
        ProxyPlatform.KUGOU -> kugouAutoLatencyMs
        ProxyPlatform.KUWO -> kuwoAutoLatencyMs
        ProxyPlatform.MIGU -> miguAutoLatencyMs
    }
}

data class SourceManagerConfig(
    val activeSource: MusicSourceType = MusicSourceType.NETEASE_PROXY,
    val enabledSources: List<MusicSourceType> = MusicSourceType.onlineSources,
    val rankedOrder: List<MusicSourceType> = emptyList(),
    val proxySettings: ChineseProxySettings = ChineseProxySettings()
) {
    val activeSourceValid: MusicSourceType
        get() = if (activeSource in enabledSources) activeSource else enabledSources.firstOrNull() ?: MusicSourceType.NETEASE_PROXY
}

class MusicSourceConfigManager(private val context: Context) {

    private object Keys {
        val ACTIVE_SOURCE = stringPreferencesKey("active_source_id")
        val ENABLED_SOURCES = stringSetPreferencesKey("enabled_source_ids")
        val SOURCE_RANKED_ORDER = stringPreferencesKey("source_ranked_order")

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

        val KUWO_PROTOCOL = stringPreferencesKey("kuwo_protocol")
        val KUWO_BASE_URL = stringPreferencesKey("kuwo_base_url")
        val KUWO_USER_CONFIGURED = booleanPreferencesKey("kuwo_user_configured")
        val KUWO_AUTO_LATENCY_MS = longPreferencesKey("kuwo_auto_latency_ms")

        val MIGU_PROTOCOL = stringPreferencesKey("migu_protocol")
        val MIGU_BASE_URL = stringPreferencesKey("migu_base_url")
        val MIGU_USER_CONFIGURED = booleanPreferencesKey("migu_user_configured")
        val MIGU_AUTO_LATENCY_MS = longPreferencesKey("migu_auto_latency_ms")

        val PREFERRED_BITRATE = intPreferencesKey("preferred_bitrate")

        val NETEASE_COOKIE = stringPreferencesKey("netease_cookie")
        val NETEASE_NICKNAME = stringPreferencesKey("netease_nickname")
        val QQ_COOKIE = stringPreferencesKey("qq_cookie")
        val QQ_NICKNAME = stringPreferencesKey("qq_nickname")
        val KUGOU_COOKIE = stringPreferencesKey("kugou_cookie")
        val KUGOU_NICKNAME = stringPreferencesKey("kugou_nickname")
    }

    val configFlow: Flow<SourceManagerConfig> = context.sourceConfigDataStore.data.map { prefs ->
        val rankedIds = prefs[Keys.SOURCE_RANKED_ORDER]
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            .orEmpty()
        val rankedSources = rankedIds.mapNotNull { id ->
            MusicSourceType.onlineSources.firstOrNull { it.id == id }
        }.distinct()

        val enabledIds = prefs[Keys.ENABLED_SOURCES]
        val baseEnabled = if (enabledIds.isNullOrEmpty()) {
            MusicSourceType.onlineSources
        } else {
            MusicSourceType.onlineSources.filter { it.id in enabledIds }.ifEmpty {
                listOf(MusicSourceType.NETEASE_PROXY)
            }
        }
        val enabledList = if (rankedSources.isNotEmpty()) {
            val rankIndex = rankedSources.withIndex().associate { it.value to it.index }
            val defaultIndex = MusicSourceType.onlineSources.withIndex().associate { it.value to it.index }
            baseEnabled.sortedWith(
                compareBy<MusicSourceType>(
                    { rankIndex[it] ?: Int.MAX_VALUE },
                    { defaultIndex[it] ?: Int.MAX_VALUE }
                )
            )
        } else {
            baseEnabled
        }

        val active = MusicSourceType.fromId(prefs[Keys.ACTIVE_SOURCE] ?: enabledList.first().id)
        val neteaseProto = OpenProxyProtocol.fromId(prefs[Keys.NETEASE_PROTOCOL] ?: OpenProxyProtocol.GDSTUDIO.id)
        val qqProto = OpenProxyProtocol.fromId(prefs[Keys.QQ_PROTOCOL] ?: OpenProxyProtocol.GDSTUDIO.id)
        val kugouProto = OpenProxyProtocol.fromId(prefs[Keys.KUGOU_PROTOCOL] ?: OpenProxyProtocol.GDSTUDIO.id)
        val kuwoProto = OpenProxyProtocol.fromId(prefs[Keys.KUWO_PROTOCOL] ?: OpenProxyProtocol.GDSTUDIO.id)
        val miguProto = OpenProxyProtocol.fromId(prefs[Keys.MIGU_PROTOCOL] ?: OpenProxyProtocol.GDSTUDIO.id)

        SourceManagerConfig(
            activeSource = active,
            enabledSources = enabledList,
            rankedOrder = rankedSources,
            proxySettings = ChineseProxySettings(
                neteaseProtocol = neteaseProto,
                neteaseBaseUrl = prefs[Keys.NETEASE_BASE_URL]?.takeIf { it.isNotBlank() } ?: neteaseProto.defaultEndpoint,
                neteaseUserConfigured = prefs[Keys.NETEASE_USER_CONFIGURED] ?: false,
                neteaseAutoLatencyMs = prefs[Keys.NETEASE_AUTO_LATENCY_MS],
                qqProtocol = qqProto,
                qqBaseUrl = prefs[Keys.QQ_BASE_URL]?.takeIf { it.isNotBlank() } ?: qqProto.defaultEndpoint,
                qqUserConfigured = prefs[Keys.QQ_USER_CONFIGURED] ?: false,
                qqAutoLatencyMs = prefs[Keys.QQ_AUTO_LATENCY_MS],
                kugouProtocol = kugouProto,
                kugouBaseUrl = prefs[Keys.KUGOU_BASE_URL]?.takeIf { it.isNotBlank() } ?: kugouProto.defaultEndpoint,
                kugouUserConfigured = prefs[Keys.KUGOU_USER_CONFIGURED] ?: false,
                kugouAutoLatencyMs = prefs[Keys.KUGOU_AUTO_LATENCY_MS],
                kuwoProtocol = kuwoProto,
                kuwoBaseUrl = prefs[Keys.KUWO_BASE_URL]?.takeIf { it.isNotBlank() } ?: kuwoProto.defaultEndpoint,
                kuwoUserConfigured = prefs[Keys.KUWO_USER_CONFIGURED] ?: false,
                kuwoAutoLatencyMs = prefs[Keys.KUWO_AUTO_LATENCY_MS],
                miguProtocol = miguProto,
                miguBaseUrl = prefs[Keys.MIGU_BASE_URL]?.takeIf { it.isNotBlank() } ?: miguProto.defaultEndpoint,
                miguUserConfigured = prefs[Keys.MIGU_USER_CONFIGURED] ?: false,
                miguAutoLatencyMs = prefs[Keys.MIGU_AUTO_LATENCY_MS],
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

    /**
     * Persists the latency-sorted source ordering and optionally sets the fastest healthy
     * source as the default active source.
     */
    suspend fun saveHealthRanking(
        orderedSources: List<MusicSourceType>,
        defaultFastestSource: MusicSourceType?
    ) {
        if (orderedSources.isEmpty()) return
        context.sourceConfigDataStore.edit { prefs ->
            prefs[Keys.SOURCE_RANKED_ORDER] = orderedSources.joinToString(",") { it.id }
            if (defaultFastestSource != null) {
                prefs[Keys.ACTIVE_SOURCE] = defaultFastestSource.id
                val current = prefs[Keys.ENABLED_SOURCES]
                if (current != null && defaultFastestSource.id !in current) {
                    prefs[Keys.ENABLED_SOURCES] = current + defaultFastestSource.id
                }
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

    suspend fun updateNeteaseProxy(protocol: OpenProxyProtocol, baseUrl: String) =
        updatePlatformProxy(ProxyPlatform.NETEASE, protocol, baseUrl)

    suspend fun updateQqProxy(protocol: OpenProxyProtocol, baseUrl: String) =
        updatePlatformProxy(ProxyPlatform.QQ, protocol, baseUrl)

    suspend fun updateKugouProxy(protocol: OpenProxyProtocol, baseUrl: String) =
        updatePlatformProxy(ProxyPlatform.KUGOU, protocol, baseUrl)

    suspend fun updatePlatformProxy(platform: ProxyPlatform, protocol: OpenProxyProtocol, baseUrl: String) {
        val cleanUrl = baseUrl.trim().ifBlank { protocol.defaultEndpoint }
        context.sourceConfigDataStore.edit { prefs ->
            when (platform) {
                ProxyPlatform.NETEASE -> {
                    prefs[Keys.NETEASE_PROTOCOL] = protocol.id
                    prefs[Keys.NETEASE_BASE_URL] = cleanUrl
                    prefs[Keys.NETEASE_USER_CONFIGURED] = true
                    prefs -= Keys.NETEASE_AUTO_LATENCY_MS
                }
                ProxyPlatform.QQ -> {
                    prefs[Keys.QQ_PROTOCOL] = protocol.id
                    prefs[Keys.QQ_BASE_URL] = cleanUrl
                    prefs[Keys.QQ_USER_CONFIGURED] = true
                    prefs -= Keys.QQ_AUTO_LATENCY_MS
                }
                ProxyPlatform.KUGOU -> {
                    prefs[Keys.KUGOU_PROTOCOL] = protocol.id
                    prefs[Keys.KUGOU_BASE_URL] = cleanUrl
                    prefs[Keys.KUGOU_USER_CONFIGURED] = true
                    prefs -= Keys.KUGOU_AUTO_LATENCY_MS
                }
                ProxyPlatform.KUWO -> {
                    prefs[Keys.KUWO_PROTOCOL] = protocol.id
                    prefs[Keys.KUWO_BASE_URL] = cleanUrl
                    prefs[Keys.KUWO_USER_CONFIGURED] = true
                    prefs -= Keys.KUWO_AUTO_LATENCY_MS
                }
                ProxyPlatform.MIGU -> {
                    prefs[Keys.MIGU_PROTOCOL] = protocol.id
                    prefs[Keys.MIGU_BASE_URL] = cleanUrl
                    prefs[Keys.MIGU_USER_CONFIGURED] = true
                    prefs -= Keys.MIGU_AUTO_LATENCY_MS
                }
            }
        }
    }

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
                ProxyPlatform.KUWO -> Keys.KUWO_USER_CONFIGURED
                ProxyPlatform.MIGU -> Keys.MIGU_USER_CONFIGURED
            }
            if (!forceOverride && (prefs[userKey] == true)) return@edit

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
                ProxyPlatform.KUWO -> {
                    prefs[Keys.KUWO_PROTOCOL] = protocol.id
                    prefs[Keys.KUWO_BASE_URL] = baseUrl
                    prefs[Keys.KUWO_USER_CONFIGURED] = false
                    prefs[Keys.KUWO_AUTO_LATENCY_MS] = latencyMs
                }
                ProxyPlatform.MIGU -> {
                    prefs[Keys.MIGU_PROTOCOL] = protocol.id
                    prefs[Keys.MIGU_BASE_URL] = baseUrl
                    prefs[Keys.MIGU_USER_CONFIGURED] = false
                    prefs[Keys.MIGU_AUTO_LATENCY_MS] = latencyMs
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
                ProxyPlatform.KUWO, ProxyPlatform.MIGU -> Unit
            }
        }
    }

    suspend fun clearProxyAccount(platform: ProxyPlatform) {
        context.sourceConfigDataStore.edit { prefs ->
            when (platform) {
                ProxyPlatform.NETEASE -> {
                    prefs -= Keys.NETEASE_COOKIE
                    prefs -= Keys.NETEASE_NICKNAME
                }
                ProxyPlatform.QQ -> {
                    prefs -= Keys.QQ_COOKIE
                    prefs -= Keys.QQ_NICKNAME
                }
                ProxyPlatform.KUGOU -> {
                    prefs -= Keys.KUGOU_COOKIE
                    prefs -= Keys.KUGOU_NICKNAME
                }
                ProxyPlatform.KUWO, ProxyPlatform.MIGU -> Unit
            }
        }
    }

    suspend fun setPreferredBitrate(bitrate: Int) {
        context.sourceConfigDataStore.edit { prefs ->
            prefs[Keys.PREFERRED_BITRATE] = bitrate
        }
    }

    suspend fun setAudioQuality(quality: AudioQuality) {
        setPreferredBitrate(quality.bitrateKbps)
    }

    suspend fun resetDefaults() {
        context.sourceConfigDataStore.edit { prefs ->
            prefs.clear()
        }
    }
}

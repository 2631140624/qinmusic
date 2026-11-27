package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.MusicSourceType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "qingyin_prefs")

data class PlayerPreferences(
    val activeSource: MusicSourceType = MusicSourceType.CHINESE_CATALOG,
    val eqEnabled: Boolean = false,
    val eqPresetIndex: Int = 0,
    val eqCustomBands: List<Int> = listOf(0, 0, 0, 0, 0),
    val repeatMode: Int = 0,
    val shuffleEnabled: Boolean = false,
    val showLyricsTranslation: Boolean = true
)

class PreferencesRepository(private val context: Context) {
    private object Keys {
        val ACTIVE_SOURCE = stringPreferencesKey("active_source")
        val EQ_ENABLED = booleanPreferencesKey("eq_enabled")
        val EQ_PRESET_INDEX = intPreferencesKey("eq_preset_index")
        val EQ_CUSTOM_BANDS = stringPreferencesKey("eq_custom_bands")
        val REPEAT_MODE = intPreferencesKey("repeat_mode")
        val SHUFFLE_ENABLED = booleanPreferencesKey("shuffle_enabled")
        val SHOW_LYRICS_TRANSLATION = booleanPreferencesKey("show_lyrics_translation")
    }

    val preferencesFlow: Flow<PlayerPreferences> = context.dataStore.data.map { prefs ->
        val bands = prefs[Keys.EQ_CUSTOM_BANDS]
            ?.split(",")
            ?.mapNotNull { it.toIntOrNull() }
            ?.takeIf { it.size == 5 }
            ?: listOf(0, 0, 0, 0, 0)
        PlayerPreferences(
            activeSource = MusicSourceType.fromId(prefs[Keys.ACTIVE_SOURCE] ?: MusicSourceType.CHINESE_CATALOG.id),
            eqEnabled = prefs[Keys.EQ_ENABLED] ?: false,
            eqPresetIndex = prefs[Keys.EQ_PRESET_INDEX] ?: 0,
            eqCustomBands = bands,
            repeatMode = prefs[Keys.REPEAT_MODE] ?: 0,
            shuffleEnabled = prefs[Keys.SHUFFLE_ENABLED] ?: false,
            showLyricsTranslation = prefs[Keys.SHOW_LYRICS_TRANSLATION] ?: true
        )
    }

    suspend fun setActiveSource(source: MusicSourceType) {
        context.dataStore.edit { it[Keys.ACTIVE_SOURCE] = source.id }
    }

    suspend fun setEqualizerState(enabled: Boolean, presetIndex: Int, customBands: List<Int>) {
        context.dataStore.edit {
            it[Keys.EQ_ENABLED] = enabled
            it[Keys.EQ_PRESET_INDEX] = presetIndex
            it[Keys.EQ_CUSTOM_BANDS] = customBands.joinToString(",")
        }
    }

    suspend fun setRepeatMode(mode: Int) {
        context.dataStore.edit { it[Keys.REPEAT_MODE] = mode }
    }

    suspend fun setShuffleEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SHUFFLE_ENABLED] = enabled }
    }

    suspend fun setShowLyricsTranslation(show: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_LYRICS_TRANSLATION] = show }
    }
}

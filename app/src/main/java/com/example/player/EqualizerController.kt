package com.example.player

import android.media.audiofx.Equalizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class EqPreset(
    val name: String,
    val bandsMb: List<Int> // 5 bands in millibels (-1200..1200)
)

data class EqualizerState(
    val enabled: Boolean = false,
    val selectedPresetIndex: Int = 0,
    val bandsMb: List<Int> = listOf(0, 0, 0, 0, 0),
    val bandLabels: List<String> = listOf("60Hz", "230Hz", "910Hz", "3.6k", "14k"),
    val hardwareAttached: Boolean = false
)

class EqualizerController {

    val presets: List<EqPreset> = listOf(
        EqPreset("原声", listOf(0, 0, 0, 0, 0)),
        EqPreset("流行", listOf(-100, 250, 420, 280, -80)),
        EqPreset("低音增强", listOf(650, 420, 80, 0, 120)),
        EqPreset("人声清澈", listOf(-180, 120, 460, 380, 120)),
        EqPreset("摇滚", listOf(480, 220, -120, 280, 520)),
        EqPreset("古典", listOf(380, 200, -60, 260, 420)),
        EqPreset("深夜轻柔", listOf(220, 100, -100, -180, -240)),
        EqPreset("自定义", listOf(0, 0, 0, 0, 0))
    )

    private var equalizer: Equalizer? = null
    private var attachedSessionId: Int = 0

    private val _state = MutableStateFlow(EqualizerState())
    val state: StateFlow<EqualizerState> = _state.asStateFlow()

    fun hydrateFromPreferences(enabled: Boolean, presetIndex: Int, customBands: List<Int>) {
        val safePreset = presetIndex.coerceIn(0, presets.lastIndex)
        val bands = if (safePreset == presets.lastIndex && customBands.size == 5) {
            customBands
        } else {
            presets[safePreset].bandsMb
        }
        _state.update {
            it.copy(
                enabled = enabled,
                selectedPresetIndex = safePreset,
                bandsMb = bands
            )
        }
        applyToHardware()
    }

    fun attachToAudioSession(audioSessionId: Int) {
        if (audioSessionId <= 0 || audioSessionId == attachedSessionId) return
        release()
        runCatching {
            val eq = Equalizer(0, audioSessionId)
            equalizer = eq
            attachedSessionId = audioSessionId
            val bandCount = eq.numberOfBands.toInt()
            val dynamicLabels = if (bandCount >= 5) {
                (0 until 5).map { idx ->
                    val hz = eq.getCenterFreq(idx.toShort()) / 1000
                    if (hz >= 1000) "${"%.1f".format(hz / 1000f)}k" else "${hz}Hz"
                }
            } else {
                _state.value.bandLabels
            }
            _state.update { it.copy(bandLabels = dynamicLabels, hardwareAttached = true) }
            applyToHardware()
        }.onFailure {
            equalizer = null
            attachedSessionId = 0
            _state.update { it.copy(hardwareAttached = false) }
        }
    }

    fun setEnabled(enabled: Boolean) {
        _state.update { it.copy(enabled = enabled) }
        applyToHardware()
    }

    fun selectPreset(presetIndex: Int) {
        val safeIndex = presetIndex.coerceIn(0, presets.lastIndex)
        val newBands = if (safeIndex == presets.lastIndex) {
            _state.value.bandsMb
        } else {
            presets[safeIndex].bandsMb
        }
        _state.update {
            it.copy(
                enabled = safeIndex != 0 || it.enabled,
                selectedPresetIndex = safeIndex,
                bandsMb = newBands
            )
        }
        applyToHardware()
    }

    fun setBandLevel(bandIndex: Int, levelMb: Int) {
        if (bandIndex !in 0..4) return
        val clamped = levelMb.coerceIn(-1200, 1200)
        val updated = _state.value.bandsMb.toMutableList().apply { this[bandIndex] = clamped }
        _state.update {
            it.copy(
                enabled = true,
                selectedPresetIndex = presets.lastIndex,
                bandsMb = updated
            )
        }
        applyToHardware()
    }

    private fun applyToHardware() {
        val eq = equalizer ?: return
        val current = _state.value
        runCatching {
            eq.enabled = current.enabled
            val range = eq.bandLevelRange
            val minLevel = range[0].toInt()
            val maxLevel = range[1].toInt()
            val numBands = eq.numberOfBands.toInt()
            for (i in 0 until minOf(numBands, current.bandsMb.size)) {
                val target = current.bandsMb[i].coerceIn(minLevel, maxLevel).toShort()
                eq.setBandLevel(i.toShort(), target)
            }
        }
    }

    fun release() {
        runCatching { equalizer?.release() }
        equalizer = null
        attachedSessionId = 0
    }
}

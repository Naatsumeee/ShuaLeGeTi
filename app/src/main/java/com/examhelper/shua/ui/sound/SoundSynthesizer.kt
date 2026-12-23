package com.examhelper.shua.ui.sound

import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh

/** 6 套纯 Kotlin PCM 合成音效风格 */
enum class SoundPack(val id: String, val label: String, val desc: String) {
    GROOVE_SYNTH("groove_synth", "节奏合成器", "圆润合成器与轻鼓点"),
    CRISP_MARIMBA("crisp_marimba", "清脆水滴", "木琴拨弦与清脆水滴"),
    SHORT_BELL("short_bell", "短促清铃", "利落明快的短促铃声"),
    WIND_CHIME("wind_chime", "空灵风铃", "清透五声泛音风铃"),
    SOFT_PIANO("soft_piano", "柔和钢琴", "温暖柔和电钢和弦"),
    CHIP_ARCADE("chip_arcade", "轻快电子", "俏皮明快的轻电子音");

    companion object {
        fun fromId(id: String?): SoundPack = entries.firstOrNull { it.id == id } ?: CRISP_MARIMBA
    }
}

/** 5 类音效事件 */
enum class SoundEvent(val id: String, val label: String) {
    CORRECT("correct", "答对"),
    WRONG("wrong", "答错"),
    POMODORO_START("pomo_start", "开始专注"),
    POMODORO_FOCUS_END("pomo_focus_end", "专注结束"),
    POMODORO_BREAK_END("pomo_break_end", "休息结束")
}

/**
 * 纯 JVM 44.1kHz 16-bit Mono PCM 音效合成器：
 * 无第三方音频依赖，支持在单元测试中直接导出 WAV 试听文件。
 */
object SoundSynthesizer {
    const val SAMPLE_RATE = 44100

    fun synthesizeWav(pack: SoundPack, event: SoundEvent): ByteArray {
        val pcm = synthesizePcm(pack, event)
        return encodeWav(pcm, SAMPLE_RATE)
    }

    fun synthesizePcm(pack: SoundPack, event: SoundEvent): ShortArray {
        val durationSec = when (event) {
            SoundEvent.CORRECT -> 0.42
            SoundEvent.WRONG -> 0.46
            SoundEvent.POMODORO_START -> 0.72
            SoundEvent.POMODORO_FOCUS_END -> 1.15
            SoundEvent.POMODORO_BREAK_END -> 0.95
        }
        val buf = DoubleArray((SAMPLE_RATE * durationSec).toInt())
        when (pack) {
            SoundPack.GROOVE_SYNTH -> renderGrooveSynth(buf, event)
            SoundPack.CRISP_MARIMBA -> renderCrispMarimba(buf, event)
            SoundPack.SHORT_BELL -> renderShortBell(buf, event)
            SoundPack.WIND_CHIME -> renderWindChime(buf, event)
            SoundPack.SOFT_PIANO -> renderSoftPiano(buf, event)
            SoundPack.CHIP_ARCADE -> renderChipArcade(buf, event)
        }
        // 统一软限幅 + 首尾 6ms 平滑淡入淡出，避免爆音或削波
        val fadeSamples = (SAMPLE_RATE * 0.006).toInt().coerceAtLeast(1)
        val out = ShortArray(buf.size)
        for (i in buf.indices) {
            var v = tanh(buf[i] * 1.15)
            if (i < fadeSamples) v *= i.toDouble() / fadeSamples
            val tail = buf.size - 1 - i
            if (tail < fadeSamples) v *= tail.toDouble() / fadeSamples
            out[i] = (v.coerceIn(-1.0, 1.0) * 30000.0).toInt().toShort()
        }
        return out
    }

    private fun renderGrooveSynth(buf: DoubleArray, event: SoundEvent) {
        when (event) {
            SoundEvent.CORRECT -> {
                addKick(buf, 0.0, 0.48, 125.0, 52.0, 0.12)
                addTone(buf, 0.0, 0.18, 392.0, 0.36, wave = ::warmTri, decay = 9.0)
                addTone(buf, 0.09, 0.28, 523.25, 0.42, wave = ::warmTri, decay = 6.5)
                addShaker(buf, 0.09, 0.045, 0.08)
            }
            SoundEvent.WRONG -> {
                addKick(buf, 0.0, 0.42, 105.0, 44.0, 0.14)
                addTone(buf, 0.0, 0.20, 261.63, 0.34, wave = ::warmTri, decay = 7.5)
                addTone(buf, 0.12, 0.26, 207.65, 0.36, wave = ::warmTri, decay = 6.5)
            }
            SoundEvent.POMODORO_START -> {
                addKick(buf, 0.0, 0.55, 130.0, 48.0, 0.15)
                addShaker(buf, 0.14, 0.04, 0.09)
                addKick(buf, 0.28, 0.50, 125.0, 50.0, 0.14)
                addTone(buf, 0.0, 0.24, 261.63, 0.30, wave = ::warmTri, decay = 6.0)
                addTone(buf, 0.14, 0.26, 329.63, 0.32, wave = ::warmTri, decay = 5.5)
                addTone(buf, 0.28, 0.40, 392.0, 0.38, wave = ::warmTri, decay = 4.2)
                addTone(buf, 0.28, 0.40, 523.25, 0.26, wave = ::sinWave, decay = 4.5)
            }
            SoundEvent.POMODORO_FOCUS_END -> {
                addKick(buf, 0.0, 0.55, 132.0, 46.0, 0.16)
                addShaker(buf, 0.16, 0.04, 0.08)
                addKick(buf, 0.32, 0.48, 120.0, 48.0, 0.15)
                addShaker(buf, 0.48, 0.045, 0.09)
                listOf(261.63, 329.63, 392.0, 523.25, 659.25).forEachIndexed { idx, f ->
                    addTone(buf, idx * 0.14, 0.46, f, 0.34, wave = ::warmTri, decay = 4.0)
                }
            }
            SoundEvent.POMODORO_BREAK_END -> {
                addKick(buf, 0.0, 0.50, 125.0, 50.0, 0.14)
                addTone(buf, 0.0, 0.22, 392.0, 0.32, wave = ::warmTri, decay = 6.5)
                addShaker(buf, 0.16, 0.04, 0.08)
                addTone(buf, 0.18, 0.24, 493.88, 0.34, wave = ::warmTri, decay = 6.0)
                addKick(buf, 0.36, 0.46, 128.0, 52.0, 0.14)
                addTone(buf, 0.36, 0.48, 587.33, 0.38, wave = ::warmTri, decay = 4.2)
            }
        }
    }

    private fun renderCrispMarimba(buf: DoubleArray, event: SoundEvent) {
        when (event) {
            SoundEvent.CORRECT -> {
                addDroplet(buf, 0.0, 0.16, 520.0, 880.0, 0.42)
                addMarimba(buf, 0.075, 0.30, 1046.5, 0.36)
            }
            SoundEvent.WRONG -> {
                addMarimba(buf, 0.0, 0.20, 349.23, 0.40)
                addDroplet(buf, 0.11, 0.24, 310.0, 195.0, 0.38)
            }
            SoundEvent.POMODORO_START -> {
                addMarimba(buf, 0.0, 0.26, 523.25, 0.38)
                addMarimba(buf, 0.12, 0.28, 659.25, 0.36)
                addDroplet(buf, 0.24, 0.38, 740.0, 1046.5, 0.38)
            }
            SoundEvent.POMODORO_FOCUS_END -> {
                listOf(523.25, 659.25, 783.99, 1046.5).forEachIndexed { i, f ->
                    addMarimba(buf, i * 0.14, 0.42, f, 0.36)
                }
                addDroplet(buf, 0.62, 0.38, 980.0, 1318.5, 0.32)
            }
            SoundEvent.POMODORO_BREAK_END -> {
                addMarimba(buf, 0.0, 0.26, 659.25, 0.36)
                addMarimba(buf, 0.16, 0.26, 783.99, 0.36)
                addDroplet(buf, 0.32, 0.44, 680.0, 987.77, 0.38)
            }
        }
    }

    private fun renderShortBell(buf: DoubleArray, event: SoundEvent) {
        when (event) {
            SoundEvent.CORRECT -> {
                addBell(buf, 0.0, 0.26, 1174.66, 0.34)
                addBell(buf, 0.06, 0.30, 1567.98, 0.30)
            }
            SoundEvent.WRONG -> {
                addBell(buf, 0.0, 0.24, 440.0, 0.32)
                addBell(buf, 0.09, 0.28, 370.0, 0.30)
            }
            SoundEvent.POMODORO_START -> {
                addBell(buf, 0.0, 0.34, 880.0, 0.34)
                addBell(buf, 0.16, 0.42, 1318.5, 0.34)
            }
            SoundEvent.POMODORO_FOCUS_END -> {
                addBell(buf, 0.0, 0.42, 1046.5, 0.32)
                addBell(buf, 0.20, 0.42, 1318.5, 0.32)
                addBell(buf, 0.42, 0.56, 1567.98, 0.34)
            }
            SoundEvent.POMODORO_BREAK_END -> {
                addBell(buf, 0.0, 0.36, 987.77, 0.32)
                addBell(buf, 0.20, 0.52, 1479.98, 0.34)
            }
        }
    }

    private fun renderWindChime(buf: DoubleArray, event: SoundEvent) {
        when (event) {
            SoundEvent.CORRECT -> {
                addChime(buf, 0.0, 0.38, 1046.5, 0.28)
                addChime(buf, 0.05, 0.36, 1318.5, 0.24)
            }
            SoundEvent.WRONG -> {
                addChime(buf, 0.0, 0.38, 523.25, 0.26)
                addChime(buf, 0.07, 0.36, 440.0, 0.24)
            }
            SoundEvent.POMODORO_START -> {
                listOf(783.99, 987.77, 1174.66, 1567.98).forEachIndexed { i, f ->
                    addChime(buf, i * 0.09, 0.48, f, 0.24)
                }
            }
            SoundEvent.POMODORO_FOCUS_END -> {
                listOf(783.99, 1046.5, 1174.66, 1567.98, 1760.0, 2093.0).forEachIndexed { i, f ->
                    addChime(buf, i * 0.11, 0.55, f, 0.22)
                }
            }
            SoundEvent.POMODORO_BREAK_END -> {
                listOf(880.0, 1174.66, 1318.5, 1760.0).forEachIndexed { i, f ->
                    addChime(buf, i * 0.12, 0.52, f, 0.23)
                }
            }
        }
    }

    private fun renderSoftPiano(buf: DoubleArray, event: SoundEvent) {
        when (event) {
            SoundEvent.CORRECT -> {
                addPiano(buf, 0.0, 0.32, 523.25, 0.30)
                addPiano(buf, 0.06, 0.34, 659.25, 0.28)
                addPiano(buf, 0.12, 0.28, 783.99, 0.26)
            }
            SoundEvent.WRONG -> {
                addPiano(buf, 0.0, 0.32, 349.23, 0.30)
                addPiano(buf, 0.09, 0.34, 311.13, 0.28)
            }
            SoundEvent.POMODORO_START -> {
                listOf(261.63, 329.63, 392.0, 493.88).forEachIndexed { i, f ->
                    addPiano(buf, i * 0.07, 0.55, f, 0.24)
                }
            }
            SoundEvent.POMODORO_FOCUS_END -> {
                listOf(261.63, 329.63, 392.0).forEach { addPiano(buf, 0.0, 0.55, it, 0.20) }
                listOf(349.23, 440.0, 523.25, 659.25).forEachIndexed { i, f ->
                    addPiano(buf, 0.36 + i * 0.06, 0.65, f, 0.22)
                }
            }
            SoundEvent.POMODORO_BREAK_END -> {
                listOf(293.66, 369.99, 440.0).forEachIndexed { i, f ->
                    addPiano(buf, i * 0.07, 0.45, f, 0.22)
                }
                listOf(392.0, 493.88, 587.33).forEachIndexed { i, f ->
                    addPiano(buf, 0.32 + i * 0.06, 0.52, f, 0.22)
                }
            }
        }
    }

    private fun renderChipArcade(buf: DoubleArray, event: SoundEvent) {
        when (event) {
            SoundEvent.CORRECT -> {
                addTone(buf, 0.0, 0.09, 587.33, 0.28, wave = ::softSquare, decay = 8.0)
                addTone(buf, 0.08, 0.24, 880.0, 0.30, wave = ::softSquare, decay = 6.5)
            }
            SoundEvent.WRONG -> {
                addTone(buf, 0.0, 0.14, 330.0, 0.28, wave = ::softSquare, decay = 7.0)
                addTone(buf, 0.12, 0.24, 220.0, 0.30, wave = ::softSquare, decay = 6.0)
            }
            SoundEvent.POMODORO_START -> {
                listOf(523.25, 659.25, 783.99, 1046.5).forEachIndexed { i, f ->
                    addTone(buf, i * 0.09, 0.18, f, 0.26, wave = ::softSquare, decay = 7.0)
                }
            }
            SoundEvent.POMODORO_FOCUS_END -> {
                listOf(523.25, 659.25, 783.99, 1046.5, 783.99, 1046.5, 1318.5).forEachIndexed { i, f ->
                    addTone(buf, i * 0.11, 0.22, f, 0.24, wave = ::softSquare, decay = 6.0)
                }
            }
            SoundEvent.POMODORO_BREAK_END -> {
                listOf(440.0, 554.37, 659.25, 880.0).forEachIndexed { i, f ->
                    addTone(buf, i * 0.12, 0.24, f, 0.25, wave = ::softSquare, decay = 6.0)
                }
            }
        }
    }

    private fun addTone(
        buf: DoubleArray,
        startSec: Double,
        durSec: Double,
        freq: Double,
        amp: Double,
        wave: (Double) -> Double,
        decay: Double
    ) {
        val s0 = (startSec * SAMPLE_RATE).toInt().coerceAtLeast(0)
        val n = (durSec * SAMPLE_RATE).toInt()
        for (i in 0 until n) {
            val idx = s0 + i
            if (idx >= buf.size) break
            val t = i.toDouble() / SAMPLE_RATE
            val env = (1.0 - exp(-t * 140.0)) * exp(-t * decay)
            buf[idx] += wave(2.0 * PI * freq * t) * amp * env
        }
    }

    private fun addKick(buf: DoubleArray, startSec: Double, amp: Double, fStart: Double, fEnd: Double, durSec: Double) {
        val s0 = (startSec * SAMPLE_RATE).toInt().coerceAtLeast(0)
        val n = (durSec * SAMPLE_RATE).toInt()
        var phase = 0.0
        for (i in 0 until n) {
            val idx = s0 + i
            if (idx >= buf.size) break
            val t = i.toDouble() / SAMPLE_RATE
            val frac = t / durSec
            val f = fEnd + (fStart - fEnd) * exp(-frac * 6.5)
            phase += 2.0 * PI * f / SAMPLE_RATE
            val env = (1.0 - exp(-t * 350.0)) * exp(-frac * 5.2)
            buf[idx] += sin(phase) * amp * env
        }
    }

    private fun addShaker(buf: DoubleArray, startSec: Double, durSec: Double, amp: Double) {
        val s0 = (startSec * SAMPLE_RATE).toInt().coerceAtLeast(0)
        val n = (durSec * SAMPLE_RATE).toInt()
        var seed = 0x13579BDF
        for (i in 0 until n) {
            val idx = s0 + i
            if (idx >= buf.size) break
            seed = seed * 1664525 + 1013904223
            val noise = ((seed ushr 16) / 32768.0) - 1.0
            val frac = i.toDouble() / n.coerceAtLeast(1)
            val env = sin(PI * frac).coerceAtLeast(0.0)
            buf[idx] += noise * amp * env
        }
    }

    private fun addDroplet(buf: DoubleArray, startSec: Double, durSec: Double, f0: Double, f1: Double, amp: Double) {
        val s0 = (startSec * SAMPLE_RATE).toInt().coerceAtLeast(0)
        val n = (durSec * SAMPLE_RATE).toInt()
        var phase = 0.0
        for (i in 0 until n) {
            val idx = s0 + i
            if (idx >= buf.size) break
            val t = i.toDouble() / SAMPLE_RATE
            val frac = t / durSec
            val f = f0 + (f1 - f0) * frac * frac
            phase += 2.0 * PI * f / SAMPLE_RATE
            val env = (1.0 - exp(-t * 180.0)) * exp(-t * 11.0)
            buf[idx] += (sin(phase) + 0.20 * sin(phase * 2.0)) * amp * env
        }
    }

    private fun addMarimba(buf: DoubleArray, startSec: Double, durSec: Double, freq: Double, amp: Double) {
        val s0 = (startSec * SAMPLE_RATE).toInt().coerceAtLeast(0)
        val n = (durSec * SAMPLE_RATE).toInt()
        for (i in 0 until n) {
            val idx = s0 + i
            if (idx >= buf.size) break
            val t = i.toDouble() / SAMPLE_RATE
            val env = (1.0 - exp(-t * 260.0)) * exp(-t * 10.5)
            val sample = sin(2.0 * PI * freq * t) +
                0.28 * sin(2.0 * PI * freq * 3.98 * t) * exp(-t * 22.0)
            buf[idx] += sample * amp * env
        }
    }

    private fun addBell(buf: DoubleArray, startSec: Double, durSec: Double, freq: Double, amp: Double) {
        val s0 = (startSec * SAMPLE_RATE).toInt().coerceAtLeast(0)
        val n = (durSec * SAMPLE_RATE).toInt()
        for (i in 0 until n) {
            val idx = s0 + i
            if (idx >= buf.size) break
            val t = i.toDouble() / SAMPLE_RATE
            val env = (1.0 - exp(-t * 300.0)) * exp(-t * 8.5)
            val s = sin(2.0 * PI * freq * t) +
                0.35 * sin(2.0 * PI * freq * 2.756 * t) * exp(-t * 15.0) +
                0.15 * sin(2.0 * PI * freq * 5.404 * t) * exp(-t * 28.0)
            buf[idx] += s * amp * env
        }
    }

    private fun addChime(buf: DoubleArray, startSec: Double, durSec: Double, freq: Double, amp: Double) {
        val s0 = (startSec * SAMPLE_RATE).toInt().coerceAtLeast(0)
        val n = (durSec * SAMPLE_RATE).toInt()
        for (i in 0 until n) {
            val idx = s0 + i
            if (idx >= buf.size) break
            val t = i.toDouble() / SAMPLE_RATE
            val env = (1.0 - exp(-t * 140.0)) * exp(-t * 5.5)
            val s = sin(2.0 * PI * freq * t) +
                0.25 * sin(2.0 * PI * freq * 2.0 * t) * exp(-t * 9.0) +
                0.12 * sin(2.0 * PI * freq * 3.01 * t) * exp(-t * 12.0)
            buf[idx] += s * amp * env
        }
    }

    private fun addPiano(buf: DoubleArray, startSec: Double, durSec: Double, freq: Double, amp: Double) {
        val s0 = (startSec * SAMPLE_RATE).toInt().coerceAtLeast(0)
        val n = (durSec * SAMPLE_RATE).toInt()
        for (i in 0 until n) {
            val idx = s0 + i
            if (idx >= buf.size) break
            val t = i.toDouble() / SAMPLE_RATE
            val env = (1.0 - exp(-t * 180.0)) * exp(-t * 4.8)
            val s = sin(2.0 * PI * freq * t) +
                0.36 * sin(2.0 * PI * freq * 2.0 * t) * exp(-t * 6.5) +
                0.14 * sin(2.0 * PI * freq * 3.0 * t) * exp(-t * 10.0)
            buf[idx] += s * amp * env
        }
    }

    private fun sinWave(phase: Double): Double = sin(phase)

    private fun warmTri(phase: Double): Double =
        sin(phase) + 0.14 * sin(phase * 2.0) + 0.05 * sin(phase * 3.0)

    private fun softSquare(phase: Double): Double =
        sin(phase) + 0.30 * sin(phase * 3.0) + 0.14 * sin(phase * 5.0)

    private fun encodeWav(samples: ShortArray, sampleRate: Int): ByteArray {
        val dataSize = samples.size * 2
        val byteRate = sampleRate * 2
        val out = ByteArrayOutputStream(44 + dataSize)
        fun writeAscii(s: String) = s.forEach { out.write(it.code) }
        fun writeIntLE(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
            out.write((v shr 16) and 0xFF)
            out.write((v shr 24) and 0xFF)
        }
        fun writeShortLE(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
        }
        writeAscii("RIFF")
        writeIntLE(36 + dataSize)
        writeAscii("WAVE")
        writeAscii("fmt ")
        writeIntLE(16) // PCM chunk size
        writeShortLE(1) // PCM format
        writeShortLE(1) // mono
        writeIntLE(sampleRate)
        writeIntLE(byteRate)
        writeShortLE(2) // block align
        writeShortLE(16) // bits per sample
        writeAscii("data")
        writeIntLE(dataSize)
        for (s in samples) {
            writeShortLE(s.toInt())
        }
        return out.toByteArray()
    }
}

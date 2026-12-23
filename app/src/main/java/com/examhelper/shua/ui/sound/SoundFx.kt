package com.examhelper.shua.ui.sound

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap

/**
 * 全局音效播放器（纯内存 PCM + AudioTrack MODE_STATIC，走媒体音量流）。
 *
 * 相比 SoundPool + 磁盘 WAV：
 * - 无磁盘读写、无异步解码/OnLoadComplete 竞态，不会因长时间静置或切页导致 SoundPool 会话失效丢音；
 * - 走 AudioAttributes.USAGE_MEDIA + CONTENT_TYPE_MUSIC，静音/震动模式下按媒体音量稳定发声；
 * - 超过 12s 未发声时自动前置 65ms 静音唤醒功放/Audio HAL，避免首音被硬件冷启动吞掉；
 * - 并发声道数上限 3，超限时回收最早的 AudioTrack，既支持快答叠音又不泄漏轨数。
 */
object SoundFx {
    private const val MAX_CONCURRENT_TRACKS = 3
    private const val IDLE_WAKEUP_THRESHOLD_MS = 12_000L
    private const val WAKEUP_SILENCE_SAMPLES = (SoundSynthesizer.SAMPLE_RATE * 65) / 1000

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val trackLock = Any()
    private val activeTracks = ArrayDeque<AudioTrack>()
    private val pcmCache = ConcurrentHashMap<String, ShortArray>()

    @Volatile private var enabled: Boolean = true
    @Volatile private var volume: Float = 0.75f
    @Volatile private var studyPack: SoundPack = SoundPack.SHORT_BELL
    @Volatile private var pomodoroPack: SoundPack = SoundPack.GROOVE_SYNTH
    @Volatile private var lastPlayElapsedMs: Long = 0L

    private fun mediaAttributes(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    fun init(@Suppress("UNUSED_PARAMETER") context: Context) {
        preload(studyPack, SoundEvent.CORRECT)
        preload(studyPack, SoundEvent.WRONG)
        preload(pomodoroPack, SoundEvent.POMODORO_START)
    }

    fun syncConfig(
        enabled: Boolean,
        volume: Float,
        studyPack: SoundPack,
        pomodoroPack: SoundPack
    ) {
        val studyChanged = this.studyPack != studyPack
        val pomoChanged = this.pomodoroPack != pomodoroPack
        this.enabled = enabled
        this.volume = volume.coerceIn(0.1f, 1.0f)
        this.studyPack = studyPack
        this.pomodoroPack = pomodoroPack
        if (enabled && studyChanged) {
            preload(studyPack, SoundEvent.CORRECT)
            preload(studyPack, SoundEvent.WRONG)
        }
        if (enabled && pomoChanged) {
            preload(pomodoroPack, SoundEvent.POMODORO_START)
            preload(pomodoroPack, SoundEvent.POMODORO_FOCUS_END)
            preload(pomodoroPack, SoundEvent.POMODORO_BREAK_END)
        }
    }

    fun playStudy(event: SoundEvent) {
        if (!enabled) return
        playInternal(studyPack, event, volume)
    }

    fun playPomodoro(event: SoundEvent) {
        if (!enabled) return
        playInternal(pomodoroPack, event, volume)
    }

    fun preview(pack: SoundPack, event: SoundEvent, volumeOverride: Float = volume) {
        playInternal(pack, event, volumeOverride.coerceIn(0.1f, 1.0f))
    }

    private fun cacheKey(pack: SoundPack, event: SoundEvent): String = "${pack.id}_${event.id}"

    private fun preload(pack: SoundPack, event: SoundEvent) {
        val key = cacheKey(pack, event)
        if (pcmCache.containsKey(key)) return
        scope.launch {
            runCatching { pcmCache.getOrPut(key) { SoundSynthesizer.synthesizePcm(pack, event) } }
        }
    }

    private fun playInternal(pack: SoundPack, event: SoundEvent, vol: Float) {
        val clampedVol = vol.coerceIn(0.1f, 1.0f)
        scope.launch {
            runCatching {
                val key = cacheKey(pack, event)
                val basePcm = pcmCache.getOrPut(key) { SoundSynthesizer.synthesizePcm(pack, event) }
                val nowElapsed = SystemClock.elapsedRealtime()
                val needsWakeup = lastPlayElapsedMs == 0L || (nowElapsed - lastPlayElapsedMs) > IDLE_WAKEUP_THRESHOLD_MS
                lastPlayElapsedMs = nowElapsed

                val minBufBytes = AudioTrack.getMinBufferSize(
                    SoundSynthesizer.SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(4096)
                val minSamples = (minBufBytes + 1) / 2
                val leadIn = if (needsWakeup) WAKEUP_SILENCE_SAMPLES else 0
                val totalSamples = (leadIn + basePcm.size).coerceAtLeast(minSamples)
                val pcm = if (leadIn == 0 && totalSamples == basePcm.size) {
                    basePcm
                } else {
                    ShortArray(totalSamples).also { buf ->
                        basePcm.copyInto(buf, destinationOffset = leadIn)
                    }
                }

                val track = AudioTrack.Builder()
                    .setAudioAttributes(mediaAttributes())
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SoundSynthesizer.SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                // MODE_STATIC 构造成功后初始状态为 STATE_NO_STATIC_DATA，写入 PCM 后才转为 STATE_INITIALIZED
                if (track.state == AudioTrack.STATE_UNINITIALIZED) {
                    runCatching { track.release() }
                    return@runCatching
                }

                var written = 0
                while (written < pcm.size) {
                    val n = track.write(pcm, written, pcm.size - written)
                    if (n <= 0) break
                    written += n
                }
                if (written <= 0 || track.state != AudioTrack.STATE_INITIALIZED) {
                    runCatching { track.release() }
                    return@runCatching
                }

                val evicted = mutableListOf<AudioTrack>()
                synchronized(trackLock) {
                    while (activeTracks.size >= MAX_CONCURRENT_TRACKS) {
                        activeTracks.pollFirst()?.let { evicted.add(it) }
                    }
                    activeTracks.addLast(track)
                }
                evicted.forEach { old ->
                    runCatching { old.stop() }
                    runCatching { old.release() }
                }

                track.setVolume(clampedVol)
                track.play()

                val durationMs = (pcm.size * 1000L / SoundSynthesizer.SAMPLE_RATE) + 220L
                delay(durationMs)
                val shouldRelease = synchronized(trackLock) { activeTracks.remove(track) }
                if (shouldRelease) {
                    runCatching { track.stop() }
                    runCatching { track.release() }
                }
            }
        }
    }
}

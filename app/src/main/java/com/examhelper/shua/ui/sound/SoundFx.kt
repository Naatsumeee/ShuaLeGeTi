package com.examhelper.shua.ui.sound

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.SoundPool
import com.examhelper.shua.data.storage.AppStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * 全局音效播放器（SoundPool 媒体流 + 内存 AudioTrack 兜底）。
 *
 * 走 AudioAttributes.USAGE_MEDIA（媒体音量流），避免设备静音/震动模式下
 * STREAM_SYSTEM 被系统静音导致完全无声；缓存写入加锁并原子重命名，
 * 若 SoundPool 解码或播放异常则自动回退到纯内存 PCM AudioTrack 播放。
 */
object SoundFx {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val loadLock = Any()

    @Volatile private var appContext: Context? = null
    @Volatile private var pool: SoundPool? = null
    @Volatile private var enabled: Boolean = true
    @Volatile private var volume: Float = 0.75f
    @Volatile private var studyPack: SoundPack = SoundPack.SHORT_BELL
    @Volatile private var pomodoroPack: SoundPack = SoundPack.GROOVE_SYNTH

    private val sampleIds = ConcurrentHashMap<String, Int>()
    private val sampleKeyById = ConcurrentHashMap<Int, Pair<SoundPack, SoundEvent>>()
    private val loadedIds = ConcurrentHashMap.newKeySet<Int>()
    private val pendingPlays = ConcurrentHashMap<Int, Float>()
    private val pcmCache = ConcurrentHashMap<String, ShortArray>()

    private fun mediaAttributes(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    fun init(context: Context) {
        if (pool != null) return
        val ctx = context.applicationContext
        appContext = ctx
        val sp = SoundPool.Builder()
            .setMaxStreams(4)
            .setAudioAttributes(mediaAttributes())
            .build()
        sp.setOnLoadCompleteListener { soundPool, sampleId, status ->
            val vol = pendingPlays.remove(sampleId)
            val pair = sampleKeyById[sampleId]
            if (status == 0) {
                loadedIds.add(sampleId)
                if (vol != null) {
                    val streamId = runCatching { soundPool.play(sampleId, vol, vol, 1, 0, 1f) }.getOrDefault(0)
                    if (streamId == 0 && pair != null) {
                        scope.launch { playWithAudioTrack(pair.first, pair.second, vol) }
                    }
                }
            } else {
                // 加载失败时清理脏映射，允许后续重试并立即用 AudioTrack 兜底播放
                if (pair != null) {
                    sampleIds.remove(cacheKey(pair.first, pair.second), sampleId)
                    sampleKeyById.remove(sampleId)
                    if (vol != null) {
                        scope.launch { playWithAudioTrack(pair.first, pair.second, vol) }
                    }
                }
            }
        }
        pool = sp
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
        this.enabled = enabled
        this.volume = volume.coerceIn(0.1f, 1.0f)
        this.studyPack = studyPack
        this.pomodoroPack = pomodoroPack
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

    private fun cacheKey(pack: SoundPack, event: SoundEvent): String = "sfx_v2_${pack.id}_${event.id}"

    private fun preload(pack: SoundPack, event: SoundEvent) {
        scope.launch { ensureLoaded(pack, event, playVolume = null) }
    }

    private fun playInternal(pack: SoundPack, event: SoundEvent, vol: Float) {
        val sp = pool
        if (sp == null) {
            scope.launch { playWithAudioTrack(pack, event, vol) }
            return
        }
        val key = cacheKey(pack, event)
        val existingId = sampleIds[key]
        if (existingId != null && existingId in loadedIds) {
            val streamId = runCatching { sp.play(existingId, vol, vol, 1, 0, 1f) }.getOrDefault(0)
            if (streamId == 0) {
                scope.launch { playWithAudioTrack(pack, event, vol) }
            }
            return
        }
        if (existingId != null) {
            pendingPlays[existingId] = vol
            return
        }
        scope.launch { ensureLoaded(pack, event, playVolume = vol) }
    }

    private fun ensureLoaded(pack: SoundPack, event: SoundEvent, playVolume: Float?) {
        val ctx = appContext
        val sp = pool
        if (ctx == null || sp == null) {
            if (playVolume != null) playWithAudioTrack(pack, event, playVolume)
            return
        }
        val key = cacheKey(pack, event)
        var loadSuccess = false
        synchronized(loadLock) {
            val existing = sampleIds[key]
            if (existing != null) {
                if (playVolume != null) {
                    if (existing in loadedIds) {
                        val sid = runCatching { sp.play(existing, playVolume, playVolume, 1, 0, 1f) }.getOrDefault(0)
                        loadSuccess = sid != 0
                    } else {
                        pendingPlays[existing] = playVolume
                        loadSuccess = true
                    }
                } else {
                    loadSuccess = true
                }
                if (loadSuccess) return
            }

            val file = AppStorage.sfxFile(ctx, key)
            runCatching {
                if (!file.isFile || file.length() < 44L) {
                    val wav = SoundSynthesizer.synthesizeWav(pack, event)
                    file.parentFile?.mkdirs()
                    val tmp = File(file.parentFile, "${file.name}.tmp")
                    tmp.writeBytes(wav)
                    if (!tmp.renameTo(file)) {
                        file.writeBytes(wav)
                        tmp.delete()
                    }
                }
                val id = sp.load(file.absolutePath, 1)
                if (id > 0) {
                    sampleKeyById[id] = pack to event
                    sampleIds[key] = id
                    loadSuccess = true
                    if (playVolume != null) {
                        if (id in loadedIds) {
                            val sid = sp.play(id, playVolume, playVolume, 1, 0, 1f)
                            if (sid == 0) loadSuccess = false
                        } else {
                            pendingPlays[id] = playVolume
                        }
                    }
                }
            }
        }
        if (!loadSuccess && playVolume != null) {
            playWithAudioTrack(pack, event, playVolume)
        }
    }

    private fun playWithAudioTrack(pack: SoundPack, event: SoundEvent, vol: Float) {
        runCatching {
            val key = cacheKey(pack, event)
            val pcm = pcmCache.getOrPut(key) { SoundSynthesizer.synthesizePcm(pack, event) }
            val byteSize = (pcm.size * 2).coerceAtLeast(
                AudioTrack.getMinBufferSize(
                    SoundSynthesizer.SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
            )
            val track = AudioTrack.Builder()
                .setAudioAttributes(mediaAttributes())
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SoundSynthesizer.SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(byteSize)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            try {
                track.write(pcm, 0, pcm.size)
                track.setVolume(vol.coerceIn(0.1f, 1.0f))
                track.play()
                val durationMs = (pcm.size * 1000L / SoundSynthesizer.SAMPLE_RATE) + 80L
                Thread.sleep(durationMs)
                track.stop()
            } finally {
                track.release()
            }
        }
    }
}

package com.examhelper.shua.ui.sound

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import com.examhelper.shua.data.storage.AppStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * 全局音效播放器（基于 SoundPool + cache/sfx WAV 缓存）。
 *
 * 首次加载时异步合成对应风格 WAV 并缓存至 AppStorage.sfxFile，
 * 同时通过 pendingPlays 防止首次点击试听或首次做题静默丢音。
 */
object SoundFx {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile private var appContext: Context? = null
    @Volatile private var pool: SoundPool? = null
    @Volatile private var enabled: Boolean = true
    @Volatile private var volume: Float = 0.75f
    @Volatile private var studyPack: SoundPack = SoundPack.CRISP_MARIMBA
    @Volatile private var pomodoroPack: SoundPack = SoundPack.GROOVE_SYNTH

    private val sampleIds = ConcurrentHashMap<String, Int>()
    private val loadedIds = ConcurrentHashMap.newKeySet<Int>()
    private val pendingPlays = ConcurrentHashMap<Int, Float>()

    fun init(context: Context) {
        if (pool != null) return
        val ctx = context.applicationContext
        appContext = ctx
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val sp = SoundPool.Builder()
            .setMaxStreams(4)
            .setAudioAttributes(attrs)
            .build()
        sp.setOnLoadCompleteListener { soundPool, sampleId, status ->
            if (status == 0) {
                loadedIds.add(sampleId)
                val vol = pendingPlays.remove(sampleId)
                if (vol != null) {
                    runCatching { soundPool.play(sampleId, vol, vol, 1, 0, 1f) }
                }
            } else {
                pendingPlays.remove(sampleId)
            }
        }
        pool = sp
        // 预热默认做题与番茄钟音效，减少首次延迟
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

    private fun cacheKey(pack: SoundPack, event: SoundEvent): String = "sfx_v1_${pack.id}_${event.id}"

    private fun preload(pack: SoundPack, event: SoundEvent) {
        scope.launch { ensureLoaded(pack, event, playVolume = null) }
    }

    private fun playInternal(pack: SoundPack, event: SoundEvent, vol: Float) {
        val sp = pool ?: return
        val key = cacheKey(pack, event)
        val existingId = sampleIds[key]
        if (existingId != null && existingId in loadedIds) {
            runCatching { sp.play(existingId, vol, vol, 1, 0, 1f) }
            return
        }
        if (existingId != null) {
            pendingPlays[existingId] = vol
            return
        }
        scope.launch { ensureLoaded(pack, event, playVolume = vol) }
    }

    private fun ensureLoaded(pack: SoundPack, event: SoundEvent, playVolume: Float?) {
        val ctx = appContext ?: return
        val sp = pool ?: return
        val key = cacheKey(pack, event)
        val file = AppStorage.sfxFile(ctx, key)
        runCatching {
            if (!file.isFile || file.length() < 44L) {
                val wav = SoundSynthesizer.synthesizeWav(pack, event)
                file.parentFile?.mkdirs()
                file.writeBytes(wav)
            }
            val id = sp.load(file.absolutePath, 1)
            if (id > 0) {
                sampleIds[key] = id
                if (playVolume != null) {
                    if (id in loadedIds) {
                        sp.play(id, playVolume, playVolume, 1, 0, 1f)
                    } else {
                        pendingPlays[id] = playVolume
                    }
                }
            }
        }
    }
}

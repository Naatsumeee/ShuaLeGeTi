package com.examhelper.shua.data.analytics

import android.content.Context
import android.os.SystemClock
import android.util.AtomicFile
import androidx.work.*
import com.examhelper.shua.BuildConfig
import com.examhelper.shua.data.storage.AppStorage
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.UUID
import java.util.concurrent.TimeUnit

internal object UsageTracker {
    private const val JOB = "usage-summary"
    @OptIn(ExperimentalCoroutinesApi::class)
    private val serial = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + serial)
    val state = MutableStateFlow<UsageState?>(null)
    private lateinit var file: AtomicFile
    private lateinit var work: WorkManager
    private var foreground = false
    private var tick = 0L
    private var paused: Long? = null
    private var timer: Job? = null
    @Volatile private var active: Call? = null
    private val client by lazy { OkHttpClient.Builder().followRedirects(false)
        .followSslRedirects(false).callTimeout(15,TimeUnit.SECONDS).build() }

    fun init(context: Context) = dispatch {
        work = WorkManager.getInstance(context)
        file = AtomicFile(AppStorage.usageFile(context))
        state.value = try { Json.decodeFromString<UsageState>(file.readFully().decodeToString()) }
            catch (_: java.io.FileNotFoundException) { UsageState() }
        if (state.value?.deleting == true) schedule(0, keep = true)
    }

    private fun dispatch(action: () -> Unit) {
        scope.launch { runCatching(action).onFailure { error.value = "使用统计暂不可用，请稍后重试" } }
    }
    val error = MutableStateFlow("")
    private fun save(next: UsageState) {
        if (state.value == next) return
        val bytes = Json.encodeToString(next).encodeToByteArray()
        val stream = file.startWrite()
        try { stream.write(bytes); file.finishWrite(stream) }
        catch (e: Exception) { file.failWrite(stream); throw e }
        state.value = next
    }

    fun choose(allow: Boolean, details: Boolean, delete: Boolean = false, performance: Boolean = false) = dispatch {
        val old = state.value ?: return@dispatch
        if (old.deleting || (old.choice == allow && old.details == details && old.performance == performance && !delete)) return@dispatch
        active?.cancel()
        active = null
        work.cancelUniqueWork(JOB)
        error.value = ""
        if (!allow) {
            timer?.cancel()
            save(UsageState(false, floor = old.days.maxOfOrNull { it.revision } ?: old.floor, id = old.id, deleting = delete && old.id != null))
            if (delete && old.id != null) schedule(0)
        } else {
            val next = old.copy(choice = true, id = old.id ?: UUID.randomUUID().toString(), details = details,
                performance = performance,
                days = old.days.map {
                    it.copy(features = it.features.takeIf { details },
                        imports = if (performance) it.imports else emptyMap(), revision = it.revision + 1)
                })
            save(next)
            tick = SystemClock.elapsedRealtime()
            if (foreground) {
                record(start = old.choice != true)
                if (timer?.isActive != true) startTimer()
            }
            if (!foreground || old.days.any { it.date == day(System.currentTimeMillis()).toString() }) schedule(0)
        }
    }

    fun resume() = dispatch {
        if (foreground) return@dispatch
        foreground = true
        tick = SystemClock.elapsedRealtime()
        record(start = paused?.let { tick - it >= 30_000 } ?: true)
        if (state.value?.choice != true) return@dispatch
        startTimer()
    }

    private fun startTimer() {
        timer = scope.launch {
            while (isActive) { delay(60_000); dispatch { if (foreground) checkpoint() } }
        }
    }

    fun pause() = dispatch {
        timer?.cancel()
        foreground = false
        paused = SystemClock.elapsedRealtime()
        if (state.value?.choice == true) checkpoint()
    }

    private fun checkpoint() {
        val now = System.currentTimeMillis()
        val elapsed = SystemClock.elapsedRealtime()
        val seconds = ((elapsed - tick) / 1000).coerceIn(0, 86400).toInt()
        tick += seconds * 1000L
        val midnight = day(now).atStartOfDay(java.time.ZoneOffset.ofHours(8)).toInstant().toEpochMilli()
        val today = minOf(seconds, ((now - midnight) / 1000).toInt())
        if (today < seconds) record(midnight - 1, seconds = seconds - today)
        record(now, seconds = today)
    }

    fun imported(date: String, sample: ImportSample) = dispatch {
        val old = state.value ?: return@dispatch
        val updated = old.imported(date,sample)
        if (updated != old) {
            save(updated)
            schedule(360)
        }
    }

    fun feature(name: String, study: Boolean = false) = dispatch {
        if (foreground && state.value?.choice == true) record(feature = name, study = study)
    }

    private fun record(now: Long = System.currentTimeMillis(), start: Boolean = false,
                       seconds: Int = 0, feature: String? = null, study: Boolean = false) {
        val old = state.value ?: return
        val next = old.record(now, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, start, seconds, feature, study)
        if (next.choice != true) return
        save(next)
        if (old.days.none { it.date == day(now).toString() }) schedule(0)
        else if (next != old || start) schedule(360)
    }

    private fun schedule(minutes: Long, append: Boolean = false, keep: Boolean = false) {
        val request = OneTimeWorkRequestBuilder<UsageUploadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay(minutes, TimeUnit.MINUTES)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES).build()
        work.enqueueUniqueWork(JOB, when {
            append -> ExistingWorkPolicy.APPEND_OR_REPLACE
            minutes == 0L && !keep -> ExistingWorkPolicy.REPLACE
            else -> ExistingWorkPolicy.KEEP
        }, request)
    }

    suspend fun upload(): Boolean {
        val pendingCall = withContext(serial) {
            val s = state.value ?: return@withContext null
            val id = s.id ?: return@withContext null
            val rows = s.pending(System.currentTimeMillis())
            if (!s.deleting && (s.choice != true || rows.isEmpty())) return@withContext null
            val path = if (s.deleting) "delete" else "activity"
            val body = if (s.deleting) "{}" else usageBody(rows)
            val request = Request.Builder().url("https://naatsumeee.top/api/app/v1/$path")
                .header("Authorization","Bearer $id")
                .post(body.toRequestBody("application/json".toMediaType())).build()
            Triple(s, rows, client.newCall(request).also { active = it })
        } ?: return true
        val (before, rows, call) = pendingCall
        val ok = withContext(Dispatchers.IO) {
            call.execute().use { it.code == 204 }
        }
        return withContext(serial) {
            if (active !== call) return@withContext true
            active = null
            val current = state.value ?: return@withContext true
            if (!ok) return@withContext false
            if (before.deleting) save(UsageState(false))
            else {
                val updated = current.copy(sent = current.sent + rows.associate { it.date to it.revision })
                save(updated)
                if (updated.pending(System.currentTimeMillis()).isNotEmpty()) schedule(360, append = true)
            }
            true
        }
    }
}

class UsageUploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        if (UsageTracker.upload()) Result.success() else Result.retry()
    } catch (e: CancellationException) { throw e }
      catch (_: Exception) { Result.retry() }
}
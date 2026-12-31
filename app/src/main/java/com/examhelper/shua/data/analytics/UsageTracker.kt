package com.examhelper.shua.data.analytics

import android.content.Context
import android.os.SystemClock
import android.util.AtomicFile
import com.examhelper.shua.data.importjob.replaceTextAtomically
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

internal val UsageTracker = UsageService(
    if (BuildConfig.STATS_PILOT.isEmpty()) releaseUsagePolicy() else ownerPilotPolicy(),
    endpoint = "https://stats.naatsumeee.top/api/app/",
    pilot = BuildConfig.STATS_PILOT
)

internal class UsageService(
    val policy: UsagePolicy,
    private val endpoint: String = "https://naatsumeee.top/api/app/",
    client: OkHttpClient = OkHttpClient(),
    private val pilot: String = ""
) {
    // Recheck each actual network attempt, including transparent client retries.
    private val client by lazy {
        client.newBuilder().followRedirects(false).followSslRedirects(false)
            .callTimeout(15, TimeUnit.SECONDS)
            .addNetworkInterceptor { chain ->
                val request = chain.request()
                val deletion = request.url.encodedPath.endsWith("/delete")
                val current = state.value
                if (active !== chain.call() || current == null || current.deleting != deletion ||
                    (!deletion && !allowed(current))) throw java.io.IOException("授权已变更")
                chain.proceed(request)
            }.build()
    }
    val syncing = MutableStateFlow(false)
    private val activityJob = "usage-summary"
    private val deletionJob = "usage-deletion"
    private lateinit var agreements: AgreementStore
    private val ready = CompletableDeferred<Unit>()
    @Volatile private var suspended = false
    private fun allowed(s: UsageState? = state.value) = !suspended && policy.available &&
        ::agreements.isInitialized && policy.permits(s, agreements.valid)
    val performanceGrant get() = state.value?.takeIf { it.performance && allowed(it) }?.permission
    @OptIn(ExperimentalCoroutinesApi::class)
    private val serial = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + serial)
    val state = MutableStateFlow<UsageState?>(null)
    private lateinit var file: AtomicFile
    private var work: WorkManager? = null
    private var foreground = false
    private var tick = 0L
    private var paused: Long? = null
    private var timer: Job? = null
    @Volatile private var active: Call? = null
    fun init(context: Context, store: AgreementStore) =
        init(AppStorage.usageFile(context), store, runCatching { WorkManager.getInstance(context) }.getOrNull())

    internal fun init(path: java.io.File, store: AgreementStore, jobs: WorkManager?) {
        agreements = store
        scope.launch {
            store.load()
            try {
                work = jobs
                file = AtomicFile(path)
                val old = try { Json.decodeFromString<UsageState>(file.readFully().decodeToString()) }
                    catch (_: java.io.FileNotFoundException) { UsageState() }
                val safe = policy.clean(old, store.valid, System.currentTimeMillis())
                if (!allowed(safe)) work?.cancelUniqueWork(activityJob)
                if (safe != old) save(safe) else state.value = safe
                if (safe.deleting || allowed(safe) && safe.pending(System.currentTimeMillis()).isNotEmpty()) {
                    // Replace a 1251 job once to discard its 15-minute backoff.
                    schedule(0, keep = safe.scheduleVersion >= 1)
                }
            } catch (_: Exception) {
                error.value = "统计记录读取失败，已停用统计。可通过反馈邮箱联系开发者。"
            } finally { ready.complete(Unit) }
        }
    }

    suspend fun awaitReady() = ready.await()

    private fun dispatch(action: () -> Unit) {
        scope.launch { runCatching(action).onFailure { error.value = "使用统计暂不可用，请稍后重试" } }
    }
    val error = MutableStateFlow("")
    private fun save(next: UsageState) {
        if (state.value == next) return
        file.baseFile.parentFile?.mkdirs()
        file.baseFile.replaceTextAtomically(Json.encodeToString(next))
        state.value = next
    }

    suspend fun choose(allow: Boolean, details: Boolean = false, delete: Boolean = false,
                       performance: Boolean = false, transfer: Boolean = false): Boolean {
        ready.await()
        return withContext(serial) {
            val old = state.value ?: return@withContext false
            if (old.deleting || (delete && allow)) return@withContext false
            val now = System.currentTimeMillis()
            try {
                val permission = if (!allow) null else if (allowed(old)) old.permission
                    else policy.grant(agreements.valid, allow, transfer, now, old.permission)
                active?.cancel()
                active = null
                syncing.value = false
                work?.cancelUniqueWork(activityJob)
                timer?.cancel()
                error.value = ""
                if (!allow) {
                    val decision = old.permission ?: UsagePermission(policy.version, policy.scope, policy.hash, 0)
                    // A withdrawal clears the queue and requests erasure. Never create
                    // an identifier for someone who simply declined on first use.
                    val erase = old.id != null && (delete || old.choice != false)
                    save(UsageState(false, floor = maxOf(old.floor, old.days.maxOfOrNull { it.revision } ?: 0),
                        id = old.id, deleting = erase,
                        permission = decision.copy(revokedAt = now)))
                    if (erase) schedule(0)
                } else {
                    val next = old.copy(choice = true, permission = permission?.copy(
                        shareDetails = details, sharePerformance = performance), details = details,
                        performance = performance, days = old.days.map {
                            it.copy(features = it.features.takeIf { details },
                                imports = if (performance) it.imports else emptyMap(), revision = it.revision + 1)
                        })
                    check(policy.permits(next, agreements.valid))
                    suspended = false
                    save(next.copy(id = old.id ?: UUID.randomUUID().toString()))
                    tick = SystemClock.elapsedRealtime()
                    if (foreground) {
                        record(start = old.choice != true)
                        startTimer()
                    }
                    schedule(0)
                }
                true
            } catch (_: Exception) {
                if (!allow) suspended = true
                error.value = "无法保存统计选择，请重试"
                false
            }
        }
    }

    fun onAccepted() = dispatch {
        if (foreground && allowed() && timer?.isActive != true) {
            tick = SystemClock.elapsedRealtime()
            record(start = true)
            startTimer()
        }
    }

    fun resume() = dispatch {
        if (foreground) return@dispatch
        foreground = true
        if (!allowed()) return@dispatch
        tick = SystemClock.elapsedRealtime()
        record(start = paused?.let { tick - it >= 30_000 } ?: true)
        startTimer()
    }

    private fun startTimer() {
        timer = scope.launch {
            while (isActive) { delay(60_000); dispatch { if (foreground && allowed()) checkpoint() } }
        }
    }

    fun pause() = dispatch {
        foreground = false
        if (allowed() && timer?.isActive == true) checkpoint()
        timer?.cancel()
        paused = if (allowed()) SystemClock.elapsedRealtime() else null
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

    fun imported(grant: UsagePermission, date: String, sample: ImportSample) = dispatch {
        if (performanceGrant !== grant) return@dispatch
        val old = state.value ?: return@dispatch
        val updated = old.imported(date,sample)
        if (updated != old) {
            save(updated)
            schedule(360)
        }
    }

    fun feature(name: String, study: Boolean = false) = dispatch {
        if (foreground && allowed()) record(feature = name, study = study)
    }

    private fun record(now: Long = System.currentTimeMillis(), start: Boolean = false,
                       seconds: Int = 0, feature: String? = null, study: Boolean = false) {
        val old = state.value ?: return
        if (!allowed(old)) return
        val next = old.record(now, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, start, seconds, feature, study)
        if (next.choice != true) return
        save(next)
        if (old.days.none { it.date == day(now).toString() }) schedule(0)
        else if (next != old || start) schedule(360)
    }

    fun retryNow() = dispatch {
        val current = state.value ?: return@dispatch
        if (active != null || (!current.deleting && !allowed(current))) return@dispatch
        if (!current.deleting && foreground) checkpoint()
        if (current.deleting || state.value!!.pending(System.currentTimeMillis()).isNotEmpty()) {
            schedule(0)
        }
    }

    private fun schedule(minutes: Long, append: Boolean = false, keep: Boolean = false) {
        val deleting = state.value?.deleting == true
        if (!deleting && !allowed()) return
        if (work == null) return
        if (state.value?.scheduleVersion == 0) save(state.value!!.copy(scheduleVersion = 1))
        val request = OneTimeWorkRequestBuilder<UsageUploadWorker>()
            .setInputData(workDataOf("delete" to deleting))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay(minutes, TimeUnit.MINUTES)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
        work?.enqueueUniqueWork(if (deleting) deletionJob else activityJob, when {
            append -> ExistingWorkPolicy.APPEND_OR_REPLACE
            minutes == 0L && !keep -> ExistingWorkPolicy.REPLACE
            else -> ExistingWorkPolicy.KEEP
        }, request)
    }

    suspend fun upload(deletion: Boolean = false): Boolean {
        ready.await()
        val pendingCall = withContext(serial) {
            val s = state.value ?: return@withContext null
            if (active != null) return@withContext null
            if (s.deleting != deletion || (!deletion && !allowed(s))) return@withContext null
            val id = s.id ?: return@withContext null
            val rows = if (deletion) emptyList() else s.pending(System.currentTimeMillis())
            if (!s.deleting && (s.choice != true || rows.isEmpty())) return@withContext null
            val path = if (s.deleting) "v1/delete" else "v2/activity"
            val body = if (s.deleting) "{}" else usageBody(rows)
            val request = Request.Builder().url(endpoint + path)
                .apply {
                    if (!deletion && pilot.isNotEmpty()) header("X-Shua-Pilot", pilot)
                    if (!deletion && policy.scope == "public-1") header("X-Shua-Consent", policy.scope)
                }
                .header("Authorization","Bearer $id")
                .post(body.toRequestBody("application/json".toMediaType())).build()
            Triple(s, rows, client.newCall(request).also { active = it; syncing.value = true })
        } ?: return true
        val (before, rows, call) = pendingCall
        val ok = try {
            withContext(Dispatchers.IO) {
                if (active !== call || (!deletion && !allowed())) return@withContext false
                call.execute().use { it.code == 204 }
            }
        } catch (failure: Exception) {
            withContext(NonCancellable + serial) {
                if (active === call) {
                    active = null
                    syncing.value = false
                    if (failure !is CancellationException) state.value?.let { save(it.copy(syncFailed = true)) }
                }
            }
            throw failure
        }
        return withContext(NonCancellable + serial) {
            if (active !== call) return@withContext true
            active = null
            syncing.value = false
            val current = state.value ?: return@withContext true
            if (!ok) {
                save(current.copy(syncFailed = true))
                return@withContext false
            }
            if (before.deleting) save(UsageState(false, permission = current.permission))
            else {
                val updated = current.copy(lastSyncedAt = System.currentTimeMillis(), syncFailed = false,
                    sent = current.sent + rows.associate { it.date to it.revision })
                save(updated)
                if (updated.pending(System.currentTimeMillis()).isNotEmpty()) schedule(360, append = true)
            }
            true
        }
    }
}

class UsageUploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        if (UsageTracker.upload(inputData.getBoolean("delete", false))) Result.success() else Result.retry()
    } catch (e: CancellationException) { throw e }
      catch (_: Exception) { Result.retry() }
}
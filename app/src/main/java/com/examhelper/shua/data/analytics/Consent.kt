package com.examhelper.shua.data.analytics

import com.examhelper.shua.data.importjob.replaceTextAtomically
import com.examhelper.shua.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest

internal fun String.digest() = MessageDigest.getInstance("SHA-256")
    .digest(toByteArray()).joinToString("") { "%02x".format(it) }

@Serializable
internal data class Acceptance(
    val termsVersion: String, val privacyVersion: String,
    val termsHash: String, val privacyHash: String,
    val age14: Boolean, val time: Long, val app: String, val code: Int
)

internal const val PROCESSOR = "个人开发者 Naatsumeee · xu.tianhao@outlook.com"

internal object Agreements {
    const val TERMS = "1.0"
    const val PRIVACY = "1.2"
    private fun hash(body: List<Pair<String,String>>) =
        body.joinToString("\n", prefix = "$PROCESSOR\n") { it.first + "\n" + it.second }.digest()
    private val termsHash by lazy { hash(terms) }
    private val privacyHash by lazy { hash(privacy) }

    // Bump only the affected version on material changes. A typo fix does not
    // invalidate a receipt; its stored digest still identifies the accepted text.
    fun valid(r: Acceptance?) = r != null && r.age14 && r.time > 0 &&
        r.termsVersion == TERMS && r.privacyVersion == PRIVACY &&
        r.termsHash.length == 64 && r.privacyHash.length == 64

    fun receipt() = Acceptance(TERMS, PRIVACY, termsHash, privacyHash, true,
        System.currentTimeMillis(), BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
}

internal class AgreementStore(path: File) {
    private val file = path
    private val lock = Mutex()
    val record = MutableStateFlow<Acceptance?>(null)
    val loaded = MutableStateFlow(false)
    val valid get() = Agreements.valid(record.value)

    suspend fun load() = withContext(Dispatchers.IO) {
        lock.withLock {
            if (!loaded.value) {
                record.value = runCatching { Json.decodeFromString<Acceptance>(file.readText()) }.getOrNull()
                loaded.value = true
            }
        }
    }

    suspend fun allowed(): Boolean {
        loaded.first { it }
        return valid
    }

    suspend fun accept(confirmed: Boolean) = withContext(Dispatchers.IO) {
        require(confirmed)
        lock.withLock {
            check(loaded.value)
            if (!valid) {
                val next = Agreements.receipt()
                file.parentFile?.mkdirs()
                file.replaceTextAtomically(Json.encodeToString(next))
                record.value = next
            }
        }
    }
}

@Serializable
internal data class UsagePermission(
    val version: String, val scope: String, val noticeHash: String,
    val acceptedAt: Long, val recipient: String? = null, val transferScope: String? = null,
    val transferHash: String? = null, val transferAt: Long? = null,
    val revokedAt: Long? = null, val invalidatedAt: Long? = null,
    val shareDetails: Boolean = false, val sharePerformance: Boolean = false
)

internal data class TransferNotice(
    val recipientVersion: String, val scopeVersion: String, val recipient: String,
    val region: String, val contact: String, val purposeAndMethod: String,
    val fields: String, val retention: String, val rights: String,
    val introduction: String = "仅适用于自愿参加的使用体验改进计划，拒绝不影响正常使用。授权不涵盖 AI、更新、网页或第三方 SDK。",
    val minors: String = "本计划不面向未满 14 周岁的儿童。监护人可通过反馈邮箱申请处理误提交的信息。"
) {
    val declaration = "我已阅读《个人信息出境说明》，单独同意将上述使用统计信息提供给境外接收方 $recipient。"
    val sections = listOf("适用范围" to introduction, "境外接收方" to recipient, "处理地区" to region, "联系方式" to contact,
        "目的与处理方式" to purposeAndMethod, "数据范围" to fields, "保存期限" to retention, "行使权利" to rights, "未成年人" to minors)
    val complete = recipientVersion.isNotBlank() && scopeVersion.isNotBlank() && sections.all { it.second.isNotBlank() }
    val hash = Json.encodeToString(listOf(recipientVersion, scopeVersion, declaration) +
        sections.flatMap { listOf(it.first, it.second) }).digest()
}

internal data class UsagePolicy(
    val enabled: Boolean = false, val overseas: Boolean = true,
    val notice: TransferNotice? = null, val version: String = "1.2", val scope: String = "1.0",
    val reviewedDigest: String? = null
) {
    val introduction = if (scope == "public-1")
        "自愿分享使用和学习数据，帮助改善刷题与导入体验。拒绝不影响使用，可随时在设置中撤回。"
    else "仅供开发者本人实机测试。管理员可看到活跃安装数，单人测试时可推知您是否使用了应用。暂不参与不影响正常使用，可以随时在设置中关闭。"
    val boundary = "统计不含题库、个人答案、图片、AI 对话或 API Key。撤回后停止统计并联网请求删除本次安装的关联明细。"
    val declaration = "我同意参与使用体验改进计划"
    val summary = "参与后向 stats.naatsumeee.top（由 naatsumeee.top 后台处理） 分享随机安装标识、日期、应用版本、记录修订号、前台次数与时长、当天是否学习、使用过的功能类别和 OCR 性能汇总，用于分析活跃情况及改善体验。"
    val hash = Json.encodeToString(listOf(PROCESSOR, version, scope, introduction, summary, boundary, declaration) +
        privacy.flatMap { listOf(it.first, it.second) }).digest()
    // Pin the approved text outside the preview. Never derive the production approval from a draft.
    val reviewDigest = "$hash|$overseas|${notice?.hash}".digest()
    val available = enabled && reviewedDigest == reviewDigest && (!overseas || notice?.complete == true)
    // Same Worker, processor and scope. Preserve the signed-off pair of notices
    // only across the 1251 hostname move. Never rewrite the original receipt.
    private fun priorHost(p: UsagePermission) =
        reviewDigest == OWNER_STATS_DOMAIN_PIN && p.transferHash != null &&
            "${p.noticeHash}|true|${p.transferHash}".digest() == OWNER_1251_PIN

    fun accepts(p: UsagePermission?) = p != null && p.acceptedAt > 0 && p.revokedAt == null &&
        p.invalidatedAt == null && p.version == version && p.scope == scope && (p.noticeHash == hash || priorHost(p))
    fun transferValid(p: UsagePermission?) = !overseas || (notice?.complete == true && p != null &&
        p.recipient == notice.recipientVersion && p.transferScope == notice.scopeVersion &&
        (p.transferHash == notice.hash || priorHost(p)) && (p.transferAt ?: 0) > 0)

    fun permits(s: UsageState?, basic: Boolean) = basic && available && s != null &&
        !s.deleting && s.choice == true && accepts(s.permission) && transferValid(s.permission)

    fun clean(s: UsageState, basic: Boolean, now: Long): UsageState {
        if (permits(s, basic)) return s
        // A new basic agreement alone must not expand or reset an independent opt-in.
        if (permits(s, true)) return s.copy(days = emptyList(), sent = emptyMap(),
            floor = maxOf(s.floor, s.days.maxOfOrNull { it.revision } ?: 0))
        val stale = s.choice == true
        return UsageState(choice = if (s.deleting || s.choice == false) false else null,
            floor = maxOf(s.floor, s.days.maxOfOrNull { it.revision } ?: 0),
            id = s.id, deleting = s.deleting, permission = s.permission?.let {
                if (stale && (!available || !accepts(it))) it.copy(invalidatedAt = now) else it
            })
    }

    fun grant(basic: Boolean, optedIn: Boolean, transfer: Boolean, now: Long,
              previous: UsagePermission? = null): UsagePermission {
        require(basic && available && optedIn && (!overseas || transfer))
        val target = notice.takeIf { overseas }
        return UsagePermission(version, scope, hash, previous?.takeIf { accepts(it) }?.acceptedAt ?: now,
            target?.recipientVersion, target?.scopeVersion, target?.hash, target?.let { now })
    }
}

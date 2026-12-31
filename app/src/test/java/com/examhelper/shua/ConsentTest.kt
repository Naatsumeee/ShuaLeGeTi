package com.examhelper.shua

import com.examhelper.shua.data.analytics.*
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.Protocol
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class ConsentTest {
    @Test fun publicScopeRequiresFreshConsent() {
        val public = releaseUsagePolicy()
        assertTrue(public.available)
        assertEquals(public.reviewedDigest, public.reviewDigest)
        assertTrue(public.permits(UsageState(choice = true, id = "new",
            permission = public.grant(true,true,true,1)), true))
        val old = ownerPilotPolicy().grant(true,true,true,1)
        val state = UsageState(choice=true,id="pilot",permission=old)
        assertFalse(public.permits(state,true))
        assertNull(public.clean(state,true,2).choice)
        assertEquals(false,public.clean(state.copy(choice=false),true,2).choice)
        assertTrue(runCatching { public.grant(true,true,false,3) }.isFailure)
    }

    @Test fun ownerNoticeIsPinned() {
        assertEquals(ownerPilotPolicy().reviewedDigest, ownerPilotPolicy().reviewDigest)
    }

    @get:Rule val tmp = TemporaryFolder()
    private val notice = TransferNotice("1","1","fixture","test","localhost","test","usage","test","test")
    private fun UsagePolicy.reviewedForTest() = copy(reviewedDigest = reviewDigest)
    private val policy = UsagePolicy(enabled = true, notice = notice).reviewedForTest()
    private val requests = CopyOnWriteArrayList<String>()
    private val fake = OkHttpClient.Builder().addInterceptor {
        val req = it.request()
        val buf = okio.Buffer()
        req.body!!.writeTo(buf)
        requests.add(req.url.encodedPath + " " + buf.readUtf8())
        Response.Builder().protocol(Protocol.HTTP_1_1).request(req).code(204)
            .message("no content").body("".toResponseBody()).build()
    }.build()
    private fun file(name: String) = tmp.root.resolve(name)
    private suspend fun start(p: UsagePolicy, gate: AgreementStore, client: OkHttpClient = fake): UsageService {
        val service = UsageService(p, "http://127.0.0.1/", client)
        service.init(file("usage"), gate, null)
        withTimeout(5000) { service.awaitReady() }
        assertNotNull(service.state.value)
        return service
    }

    @Test fun hostMoveKeepsOnlyTheExactDualReceiptAndRetriesPendingRows() = runBlocking {
        val current = ownerPilotPolicy()
        val target = requireNotNull(current.notice)
        fun String.legacy() = replace("stats.naatsumeee.top", "shua-activity.xu-tianhao.workers.dev")
        val oldHash = Json.encodeToString(listOf(PROCESSOR, current.version, current.scope,
            current.introduction, current.summary, current.boundary, current.declaration) +
            privacy.flatMap { listOf(it.first, it.second) }).legacy().digest()
        val receipt = current.grant(true,true,true,1).copy(noticeHash = oldHash,
            transferHash = target.copy(purposeAndMethod = target.purposeAndMethod.legacy()).hash)
        val original = UsageState(choice = true, id = "fixture", permission = receipt)
            .record(System.currentTimeMillis(),"1.10.0",1251,start=true,study=true)
        assertTrue(current.permits(original,true))
        for (bad in listOf(receipt.copy(transferHash=null), receipt.copy(transferAt=null),
            receipt.copy(recipient="other"), receipt.copy(revokedAt=5),receipt.copy(noticeHash=current.hash)))
            assertFalse(current.permits(original.copy(permission=bad),true))
        val gate = AgreementStore(file("legal"))
        gate.load()
        gate.accept(true)
        file("usage").writeText(Json.encodeToString(original))
        val failed = start(current,gate,OkHttpClient.Builder().addInterceptor {
            throw java.io.IOException("offline")
        }.build())
        assertTrue(runCatching { failed.upload() }.isFailure)
        assertFalse(failed.syncing.value)
        assertTrue(failed.state.value!!.syncFailed)
        val resumed = start(current, gate)
        assertEquals(receipt,resumed.state.value!!.permission)
        assertTrue(resumed.upload())
        val saved = resumed.state.value!!
        assertFalse(saved.syncFailed)
        assertTrue(saved.lastSyncedAt > 0)
        assertTrue(saved.pending(System.currentTimeMillis()).isEmpty())
        assertTrue(resumed.upload())
        assertEquals(1,requests.size)
        assertFalse(requests.single().contains("lastSyncedAt"))
    }

    @Test fun mandatoryReceiptSurvivesRestartButNotCorruption() = runBlocking {
        val gate = AgreementStore(file("legal"))
        gate.load()
        assertFalse(gate.valid)
        assertTrue(runCatching { gate.accept(false) }.isFailure)
        gate.accept(true)
        val receipt = gate.record.value!!
        val again = AgreementStore(file("legal"))
        again.load()
        assertEquals(receipt, again.record.value)
        assertTrue(Agreements.valid(receipt.copy(code = 42)))
        assertFalse(Agreements.valid(receipt.copy(age14 = false)))
        assertFalse(Agreements.valid(receipt.copy(termsVersion = "old")))
        assertFalse(Agreements.valid(receipt.copy(privacyVersion = "old")))
        file("legal").writeText("{")
        val broken = AgreementStore(file("legal"))
        broken.load()
        assertFalse(broken.valid)
    }

    @Test fun versionAndRecipientChangesFailClosed() {
        val permission = policy.grant(true, true, true, 1)
        val old = UsageState(true, id = "old", permission = permission)
        assertTrue(policy.permits(old, true))
        assertFalse(policy.permits(old, false))
        assertFalse(policy.permits(old.copy(permission = null), true))
        assertFalse(policy.copy(scope = "2").reviewedForTest().permits(old, true))
        assertFalse(policy.copy(version = "2").reviewedForTest().permits(old, true))
        assertFalse(policy.copy(notice = notice.copy(recipientVersion = "2")).reviewedForTest().permits(old, true))
        assertFalse(policy.copy(notice = notice.copy(scopeVersion = "2")).reviewedForTest().permits(old, true))
        assertFalse(policy.copy(notice = notice.copy(region = "changed")).reviewedForTest().permits(old, true))
        assertFalse(policy.copy(notice = notice.copy(contact = "")).available)
        assertFalse(UsagePolicy(enabled = true).available)
        assertFalse(UsagePolicy(enabled = true, notice = notice).available)
        assertFalse(policy.copy(notice = notice.copy(minors = "new")).available)
        assertFalse(policy.copy(notice = notice.copy(introduction = "new")).available)
        assertFalse(policy.copy(notice = notice.copy(contact = "")).reviewedForTest().available)
        assertFalse(UsagePolicy().available)
        assertTrue(UsageTracker.policy.available)
        assertTrue(runCatching { policy.grant(true,false,true,1) }.isFailure)
        assertTrue(runCatching { policy.grant(true,true,false,1) }.isFailure)
        assertTrue(runCatching { policy.grant(false,true,true,1) }.isFailure)
    }

    @Test fun disabledUpgradeDropsValidQueueAndNewInstallDoesNotGenerateId() = runBlocking {
        val gate = AgreementStore(file("legal"))
        gate.load()
        gate.accept(true)
        val off = start(UsagePolicy(),gate)
        off.resume()
        off.feature("study",true)
        assertFalse(off.choose(true,true,transfer=true))
        assertNull(off.state.value!!.id)
        assertFalse(file("usage").exists())
        val old = UsageState(choice = true, id = "legacy",
            permission = policy.grant(true,true,true,1)).record(System.currentTimeMillis(),"old",1250)
        file("usage").writeText(Json.encodeToString(old))
        val upgrade = start(UsagePolicy(), gate)
        assertTrue(upgrade.upload())
        assertTrue(upgrade.state.value!!.days.isEmpty())
        assertNull(upgrade.state.value!!.choice)
        assertNotNull(upgrade.state.value!!.permission!!.invalidatedAt)
        assertTrue(requests.isEmpty())
    }

    @Test fun oldChoicesAndDisabledProduction() = runBlocking {
        val gate = AgreementStore(file("legal"))
        gate.load()
        gate.accept(true)
        file("usage").writeText("""{"choice":false}""")
        assertEquals(false, start(policy,gate).state.value!!.choice)
        val old = UsageState(true, true, id = "legacy", performance = true)
            .record(System.currentTimeMillis(),"old",1250,feature="secret")
        file("usage").writeText(Json.encodeToString(old))
        val migrated = start(policy,gate)
        assertNull(migrated.state.value!!.choice)
        assertTrue(migrated.state.value!!.days.isEmpty())
        val off = start(UsagePolicy(),gate)
        off.resume()
        off.feature("exam")
        assertFalse(off.choose(true,true,performance=true,transfer=true))
        assertTrue(off.upload())
        assertTrue(requests.isEmpty())
        assertTrue(off.state.value!!.days.isEmpty())
        assertTrue(off.choose(false,delete=true))
        val restored = start(UsagePolicy(), AgreementStore(file("other")))
        assertTrue(restored.upload())
        assertTrue(requests.isEmpty())
        assertTrue(restored.upload(deletion=true))
        assertEquals(listOf("/v1/delete {}"),requests)
        assertNull(restored.state.value!!.id)
    }

    @Test fun grantUploadRevokeReopen() = runBlocking {
        val gate = AgreementStore(file("legal"))
        val service = start(policy,gate)
        assertFalse(service.choose(true,true,transfer=true))
        gate.accept(true)
        service.resume()
        service.feature("before")
        assertFalse(service.choose(true,true))
        assertNull(service.state.value!!.id)
        assertTrue(service.choose(true,true,performance=true,transfer=true))
        service.feature("exam")
        assertTrue(service.upload())
        assertTrue(requests.single().contains("exam"))
        assertFalse(requests.single().contains("before"))
        service.feature("pending")
        assertTrue(service.choose(false))
        val again = start(policy,AgreementStore(file("legal")))
        assertEquals(false,again.state.value!!.choice)
        assertTrue(again.state.value!!.days.isEmpty())
        assertTrue(again.upload())
        assertEquals(1,requests.size)
        assertNotNull(again.state.value!!.permission!!.revokedAt)
        assertTrue(again.state.value!!.deleting)
        assertFalse(again.choose(true, transfer=true))
        assertTrue(again.upload(deletion=true))
        assertNull(again.state.value!!.id)
        assertEquals("/v1/delete {}", requests.last())
    }

    @Test fun changedRecipientDoesNotRestoreOldUploadsOrOptionalFields() = runBlocking {
        val gate = AgreementStore(file("legal"))
        gate.load()
        gate.accept(true)
        val initial = start(policy,gate)
        initial.resume()
        assertTrue(initial.choose(true, details = false, performance = false, transfer = true))
        initial.feature("previous", study = true)
        initial.pause()
        assertTrue(initial.upload())
        requests.clear()
        val changed = policy.copy(notice = notice.copy(region = "test2", recipientVersion = "2")).reviewedForTest()
        val next = start(changed, gate)
        val pending = next.state.value!!
        assertTrue(changed.accepts(pending.permission))
        assertFalse(changed.transferValid(pending.permission))
        assertNull(pending.choice)
        assertTrue(pending.days.isEmpty())
        assertTrue(next.upload())
        assertTrue(requests.isEmpty())
        assertFalse(next.choose(true, transfer = false))
        assertTrue(next.choose(true, transfer = true))
        assertFalse(next.state.value!!.details)
        assertFalse(next.state.value!!.performance)
        assertTrue(next.state.value!!.days.isEmpty())
        val restart = start(changed, AgreementStore(file("legal")))
        assertTrue(changed.permits(restart.state.value,true))
        assertTrue(restart.upload())
        assertTrue(requests.isEmpty())
    }

    @Test fun realLoopbackOnlyAfterBothConsents() = runBlocking(Dispatchers.IO) {
        val gate = AgreementStore(file("legal"))
        gate.load()
        gate.accept(true)
        java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5000
            val service = UsageService(policy,"http://127.0.0.1:" + server.localPort + "/")
            service.init(file("usage"),gate,null)
            service.awaitReady()
            service.resume()
            assertFalse(service.choose(true, transfer = false))
            assertTrue(service.upload())
            assertNull(service.state.value!!.id)
            val request = async {
                server.accept().use { socket ->
                    socket.soTimeout = 5000
                    val input = java.io.DataInputStream(socket.getInputStream())
                    val header = StringBuilder()
                    while (!header.endsWith("\r\n\r\n")) header.append(input.readUnsignedByte().toChar())
                    assertTrue(header.startsWith("POST /v2/activity "))
                    val size = Regex("""(?i)content-length:\s*(\d+)""").find(header)!!.groupValues[1].toInt()
                    val text = ByteArray(size).also(input::readFully).decodeToString()
                    socket.getOutputStream().write("HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n".toByteArray())
                    text
                }
            }
            assertTrue(service.choose(true,details=true,transfer=true))
            service.feature("study")
            assertTrue(service.upload())
            val body = request.await()
            assertTrue(body.contains("study"))
            assertFalse(body.contains("permission") || body.contains("transfer") || body.contains("age14"))
            assertTrue(service.choose(false))
        }
    }

    @Test fun offlineWithdrawalSurvivesRestartWithCollectionDisabled() = runBlocking {
        val gate = AgreementStore(file("legal"))
        gate.load()
        gate.accept(true)
        val offline = OkHttpClient.Builder().addInterceptor { throw java.io.IOException("offline") }.build()
        val first = start(policy, gate, offline)
        assertTrue(first.choose(true, transfer = true))
        val id = first.state.value!!.id
        assertNotNull(id)
        assertTrue(first.choose(false))
        assertTrue(runCatching { first.upload(deletion = true) }.exceptionOrNull() is java.io.IOException)
        assertTrue(first.state.value!!.deleting)
        val again = start(UsagePolicy(), AgreementStore(file("legal")))
        assertEquals(id, again.state.value!!.id)
        assertTrue(again.upload())
        assertTrue(requests.isEmpty())
        assertTrue(again.upload(deletion = true))
        assertEquals(listOf("/v1/delete {}"), requests)
        assertNull(again.state.value!!.id)
    }

    @Test fun withdrawalCancelsInFlight() = runBlocking(Dispatchers.IO) {
        val gate = AgreementStore(file("legal"))
        gate.load()
        gate.accept(true)
        val sent = CountDownLatch(1)
        val release = CountDownLatch(1)
        val client = OkHttpClient.Builder().addInterceptor {
            sent.countDown()
            release.await(5,TimeUnit.SECONDS)
            assertTrue(it.call().isCanceled())
            throw java.io.IOException("cancelled")
        }.build()
        val service = start(policy,gate,client)
        service.resume()
        assertTrue(service.choose(true,true,transfer=true))
        val pending = async { try { service.upload() } catch (_: java.io.IOException) { false } }
        assertTrue(sent.await(5,TimeUnit.SECONDS))
        assertTrue(service.choose(false))
        release.countDown()
        assertFalse(pending.await())
        assertTrue(service.state.value!!.days.isEmpty())
    }
}

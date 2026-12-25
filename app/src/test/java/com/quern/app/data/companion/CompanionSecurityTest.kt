package com.quern.app.data.companion

import com.quern.app.domain.model.AddonManifest
import com.quern.app.domain.model.AppSettings
import com.quern.app.domain.model.InstalledAddon
import com.quern.app.domain.model.MediaServerConfig
import com.quern.app.domain.model.MediaServerType
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import okio.Buffer
import okio.ByteString.Companion.encodeUtf8
import org.junit.Assert.*
import org.junit.Test

class CompanionSecurityTest {
    private var time = 1_000_000L
    private var ticks = 0L
    private var ended = 0
    private val sessions = CompanionSessions(now = { time }, nanos = { ticks }, onSessionEnd = { ended++ })
    private val phone = "192.168.1.10"
    private val other = "192.168.1.11"

    private fun advance(ms: Long) {
        time += ms
        ticks += ms * 1_000_000L
    }

    /** Ticks first, as the server does, so an expired code has been replaced. */
    private fun pair(ip: String = phone): CompanionSession {
        sessions.tick()
        return (sessions.pair(sessions.state.value.shortCode, ip) as PairResult.Paired).session
    }

    @Test fun codeWorksOnceAndRotatesAtOnce() {
        val code = sessions.state.value.shortCode
        val session = (sessions.pair(code, phone) as PairResult.Paired).session
        assertEquals(64, session.token.length)
        assertNotEquals(session.token, session.formToken)
        assertNotEquals(code, sessions.state.value.shortCode)
        assertTrue(sessions.pair(code, phone) is PairResult.Invalid)
        assertTrue(sessions.pair(code, other) is PairResult.Invalid)
        // The code is not a credential for anything else.
        assertNull(sessions.authorize(code, phone))
        assertEquals(Admission.BadToken, sessions.admit(session.token, phone, true, false, "", code))
    }

    @Test fun wrongCodesStillLockOutOneAddress() {
        repeat(4) { assertTrue(sessions.pair("AAA-AAA", other) is PairResult.Invalid) }
        assertTrue(sessions.pair("AAA-AAA", other) is PairResult.LockedOut)
        assertTrue(sessions.pair(sessions.state.value.shortCode, other) is PairResult.LockedOut)
        pair(phone)
    }

    @Test fun tokenIsBoundToItsAddressAndReplacedByTheNextPairing() {
        val first = pair()
        assertNull(sessions.authorize(first.token, other))
        assertNotNull(sessions.authorize(first.token, phone))
        val second = pair(other)
        assertNull(sessions.authorize(first.token, phone))
        assertNotNull(sessions.authorize(second.token, other))
        assertEquals(1, ended)
        sessions.revoke()
        assertNull(sessions.authorize(second.token, other))
        assertEquals(2, ended)
    }

    @Test fun idleSessionExpiresAndActivityNeverPassesTheCap() {
        val idle = pair()
        advance(COMPANION_IDLE_MS)
        assertNull(sessions.authorize(idle.token, phone))
        assertFalse(sessions.hasActive())

        val busy = pair()
        repeat(29) {
            advance(60_000L)
            sessions.touch(busy)
            assertTrue(sessions.hasActive())
        }
        assertEquals(60L, sessions.cookieMaxAgeSeconds(busy))
        advance(60_000L)
        sessions.touch(busy)
        assertFalse(sessions.hasActive())
        assertNull(sessions.authorize(busy.token, phone))
        assertFalse(sessions.state.value.isConnected)
    }

    @Test fun theCapHoldsWhenTheClockMovesBackwards() {
        val session = pair()
        repeat(29) {
            advance(60_000L)
            sessions.touch(session)
        }
        time -= 20 * 60_000L
        ticks += 60_000L * 1_000_000L
        assertNull(sessions.authorize(session.token, phone))
    }

    @Test fun anExpiredCodeIsReplacedWithoutUnpairing() {
        val session = pair()
        val code = sessions.state.value.shortCode
        advance(9 * 60_000L)
        sessions.touch(session)
        advance(2 * 60_000L)
        sessions.touch(session)
        sessions.tick()
        assertNotEquals(code, sessions.state.value.shortCode)
        assertNotNull(sessions.authorize(session.token, phone))
        assertEquals(0, ended)
    }

    @Test fun changesNeedTheValueFromThePage() {
        val s = pair()
        fun admit(post: Boolean, backup: Boolean, header: String = "", field: String? = null) =
            sessions.admit(s.token, phone, post, backup, header, field)
        assertTrue(admit(post = false, backup = false) is Admission.Allowed)
        assertEquals(Admission.BadToken, admit(post = true, backup = false))
        assertEquals(Admission.BadToken, admit(post = true, backup = false, field = s.token))
        assertEquals(Admission.BadToken, admit(post = true, backup = false, field = "wrong"))
        assertTrue(admit(post = true, backup = false, field = s.formToken) is Admission.Allowed)
        assertEquals(Admission.BadToken, admit(post = true, backup = true, field = s.formToken))
        assertEquals(Admission.BadToken, admit(post = false, backup = true, header = s.formToken))
        assertTrue(admit(post = true, backup = true, header = s.formToken) is Admission.Allowed)
        assertEquals(Admission.NotPaired, sessions.admit("", phone, true, false, "", s.formToken))
        assertEquals(Admission.NotPaired, sessions.admit(s.token, other, true, false, "", s.formToken))
    }

    private val secretUrl = "https://addon.example.com/SECRETKEY/manifest.json"
    private val addon = InstalledAddon(
        secretUrl, "https://addon.example.com/SECRETKEY",
        AddonManifest(id = "a", name = "Sample", version = "1.0.0")
    )

    private val media = MediaServerConfig("s1", "Home server", MediaServerType.entries.first(), "http://192.168.1.20:8096")

    private inner class FakeActions : CompanionActions {
        override val json = Json { ignoreUnknownKeys = true; isLenient = true }
        val calls = mutableListOf<String>()
        override suspend fun addons() = listOf(addon)
        override suspend fun servers() = listOf(media)
        override suspend fun installAddon(url: String) = Result.success("x").also { calls += "install" }
        override suspend fun removeAddon(manifestUrl: String) { calls += "remove $manifestUrl" }
        override suspend fun removeServer(id: String) { calls += "server" }
        override suspend fun importJson(data: String) = Result.success("ok").also { calls += "json" }
        override suspend fun importSyncCode(code: String) = Result.success("ok").also { calls += "sync" }
        override suspend fun exportSyncCode() = "QUERN1:x".also { calls += "export" }
    }

    private fun forms(session: CompanionSession) = listOf(
        "/addon" to mapOf("url" to secretUrl),
        "/addon-remove" to mapOf("id" to session.addonId(secretUrl)),
        "/json-import" to mapOf("data" to secretUrl),
        "/server-remove" to mapOf("id" to "s1"),
        "/sync-import" to mapOf("code" to syncCode(secretUrl)),
        "/sync-export" to emptyMap<String, String>()
    )

    private fun syncCode(url: String) =
        "QUERN1:" + """{"addonUrls":["$url"]}""".encodeUtf8().base64Url()

    /** The target the TV would show, then a refusal. */
    private fun targetOf(path: String, form: Map<String, String>): String = runBlocking {
        val session = pair()
        val approvals = CompanionApprovals()
        val outcome = async(start = CoroutineStart.UNDISPATCHED) {
            runConfirmedPost(path, form, session, FakeActions(), approvals) { true }
        }
        val request = approvals.pending.first { it != null }!!
        approvals.answer(request.id, false)
        outcome.await()
        request.target
    }

    @Test fun theShownHostIsTheOneThatWouldBeContacted() = runBlocking {
        val escaped = """{"addons":["https://good.example/manifest.json","https:\/\/evil.example\/manifest.json"]}"""
        assertTrue(targetOf("/json-import", mapOf("data" to escaped)).contains("evil.example"))
        val hidden = syncCode("""https:\/\/evil.example\/manifest.json""")
        assertEquals("evil.example", targetOf("/sync-import", mapOf("code" to hidden)))
        assertEquals("evil.example", targetOf("/addon", mapOf("url" to "evil.example/x://good.example/manifest.json")))
        assertEquals("evil.example", targetOf("/addon", mapOf("url" to "https://good.example@evil.example/")))

        val approvals = CompanionApprovals()
        val unreadable = runConfirmedPost("/sync-import", mapOf("code" to "QUERN1:abc"), pair(), FakeActions(), approvals) { true }
        assertFalse(unreadable!!.changed)
        assertNull(approvals.pending.value)
    }

    @Test fun everyDashboardFormCarriesTheToken() {
        val html = renderCompanionDashboard(
            CompanionDashboardData(
                settings = AppSettings(), installedAddons = listOf(addon), servers = listOf(media)
            ),
            pair(), "", "overview", null
        )
        val forms = Regex("""<form method="POST".*?</form>""", RegexOption.DOT_MATCHES_ALL).findAll(html).toList()
        assertTrue(forms.size >= 9)
        forms.forEach { assertTrue(it.value, it.value.contains("name=\"session_token\"")) }
        assertTrue(html.contains("action=\"/server-remove\""))
    }

    @Test fun deniedOrUnansweredRequestsChangeNothing() = runBlocking {
        val session = pair()
        val actions = FakeActions()
        val approvals = CompanionApprovals()
        for ((path, form) in forms(session)) {
            val outcome = async(start = CoroutineStart.UNDISPATCHED) {
                runConfirmedPost(path, form, session, actions, approvals) { sessions.isLive(session) }
            }
            val request = approvals.pending.first { it != null }!!
            assertEquals(phone, request.ip)
            assertFalse(request.target, request.target.contains("SECRETKEY"))
            approvals.answer(request.id, false)
            assertEquals(DENIED_MESSAGE, outcome.await()!!.message)
            assertFalse(outcome.await()!!.changed)
        }
        val unanswered = CompanionApprovals(timeoutMs = 20L)
        val outcome = runConfirmedPost("/addon", mapOf("url" to secretUrl), session, actions, unanswered) { true }
        assertEquals(DENIED_MESSAGE, outcome!!.message)
        assertNull(unanswered.pending.value)
        assertEquals(emptyList<String>(), actions.calls)
    }

    @Test fun approvalRunsOnceAndOnlyOneRequestWaits() = runBlocking {
        val session = pair()
        val actions = FakeActions()
        val approvals = CompanionApprovals()
        val form = mapOf("id" to session.addonId(secretUrl))
        val first = async(start = CoroutineStart.UNDISPATCHED) {
            runConfirmedPost("/addon-remove", form, session, actions, approvals) { sessions.isLive(session) }
        }
        val request = approvals.pending.first { it != null }!!
        assertEquals("Sample · addon.example.com", request.target)
        val second = runConfirmedPost("/addon", mapOf("url" to secretUrl), session, actions, approvals) { true }
        assertEquals(BUSY_MESSAGE, second!!.message)
        approvals.answer(request.id + 1, true)
        assertNotNull(approvals.pending.value)
        approvals.answer(request.id, true)
        assertTrue(first.await()!!.changed)
        assertEquals(listOf("remove $secretUrl"), actions.calls)
    }

    @Test fun aRevokedSessionDropsThePendingRequest() = runBlocking {
        val approvals = CompanionApprovals()
        val owner = CompanionSessions(onSessionEnd = approvals::cancel)
        val session = (owner.pair(owner.state.value.shortCode, phone) as PairResult.Paired).session
        val actions = FakeActions()
        val outcome = async(start = CoroutineStart.UNDISPATCHED) {
            runConfirmedPost("/sync-export", emptyMap(), session, actions, approvals) { owner.isLive(session) }
        }
        approvals.pending.first { it != null }
        owner.revoke()
        assertNull(outcome.await()!!.syncCode)
        assertNull(approvals.pending.value)
        assertEquals(emptyList<String>(), actions.calls)
    }

    @Test fun backupDownloadAndRestoreWaitForTheTv() = runBlocking {
        val calls = mutableListOf<String>()
        val source = object : BackupSource {
            override suspend fun preview(bytes: ByteArray) = BackupPreview(false, { JsonNull }) { replace, _ ->
                calls += "restore $replace"
                "{}"
            }
            override suspend fun export() = "backup".also { calls += "export" }
        }
        val approvals = CompanionApprovals()
        val backups = CompanionBackup(source, approvals)
        suspend fun send(path: String, body: String) = Buffer().writeUtf8(body).let {
            backups.handle(path, "token", phone, it, it.size.toInt()) { true }
        }
        suspend fun answered(path: String, body: String, yes: Boolean) = run {
            val reply = async(start = CoroutineStart.UNDISPATCHED) { send(path, body) }
            val request = approvals.pending.first { it != null }!!
            approvals.answer(request.id, yes)
            request.action to reply.await()
        }

        val (action, denied) = answered("/backup/download", "{}", false)
        assertEquals(CompanionAction.BACKUP_DOWNLOAD, action)
        assertEquals("403 Forbidden", (denied as BackupReply.Body).status)

        val preview = (send("/backup/preview", "{}") as BackupReply.Body).json
        val ticket = Regex("\"ticket\":\"([^\"]+)\"").find(preview)!!.groupValues[1]
        val restore = """{"ticket":"$ticket","replace":true,"confirmation":"Replace"}"""
        val (replace, refused) = answered("/backup/restore", restore, false)
        assertEquals(CompanionAction.BACKUP_REPLACE, replace)
        assertFalse((refused as BackupReply.Body).changed)
        assertEquals(emptyList<String>(), calls)

        // A refusal leaves the ticket usable; a yes uses it up.
        assertTrue((answered("/backup/restore", restore, true).second as BackupReply.Body).changed)
        assertEquals(listOf("restore true"), calls)
        assertTrue(runCatching { send("/backup/restore", restore) }.isFailure)
    }

    @Test fun dashboardCarriesNeitherTheCodeNorFullAddonLinks() {
        val session = pair()
        val html = renderCompanionDashboard(
            CompanionDashboardData(settings = AppSettings(), installedAddons = listOf(addon)),
            session, "", "addons", null
        )
        assertTrue(html.contains("addon.example.com"))
        assertTrue(html.contains(session.addonId(secretUrl)))
        assertTrue(html.contains(session.formToken))
        assertFalse(html.contains("SECRETKEY"))
        assertFalse(html.contains("manifest.json\""))
        assertFalse(html.contains(session.token))
        assertFalse(html.contains(sessions.state.value.shortCode))
        assertFalse(html.contains("QUERN1:ey"))
        assertFalse(html.contains("pair_code"))
    }
}

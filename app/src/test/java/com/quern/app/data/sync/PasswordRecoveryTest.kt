package com.quern.app.data.sync

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class PasswordRecoveryTest {
    private val old = ByteArray(32) { 1 }
    private val fresh = ByteArray(32) { 2 }
    private val sections = listOf("addons", "plugins", "secrets", "progress")
    private val server = sections.associateWith { AccountCrypto.encrypt(it, old) }.toMutableMap()

    @Test fun upToDateDeviceMustReadAllPrivateRowsAfterReset() {
        val fetched = server.filterKeys { PasswordRecovery.needsPull(5, 5, true, true) }
        assertEquals(sections, fetched.keys.toList())
        assertTrue(fetched.values.all { AccountCrypto.decrypt(it, fresh) == null })
    }

    private fun sample(section: String, label: String = "local") = buildJsonObject {
        put("formatVersion", 1)
        when (section) {
            "addons" -> putJsonArray("addons") { addJsonObject { put("manifestUrl", "https://example.com/$label") } }
            "plugins" -> putJsonArray("repositories") { addJsonObject { put("repoId", label) } }
            "progress" -> putJsonArray("items") { addJsonObject { put("contentId", label) } }
            "secrets" -> putJsonObject("profilePins") { put("id", label) }
        }
    }

    private inner class FakeServer {
        val rows = sections.associateWith { row(it, old, 10) }.toMutableMap()
        val writes = mutableListOf<String>()
        val applied = mutableMapOf<String, JsonObject>()
        val device = sections.associateWith { sample(it) }.toMutableMap()
        val revisions = sections.associateWith { 5L }.toMutableMap()
        val hashes = device.mapValues { it.value.toString() }.toMutableMap()
        var offer: FreshStartOffer? = null
        var mismatch = false
        var incomplete = false
        var restored = false
        var failureAfterApply = false
        val publicRows = listOf("favorites", "settings", "profiles", "collections")
        val published = mutableListOf<String>()

        suspend fun publish(pending: Boolean = mismatch) {
            PasswordRecovery.publish(publicRows + sections, pending, { it in sections }, { name ->
                if (name in publicRows || PasswordRecovery.dirty(device[name].toString(), hashes[name].orEmpty())) {
                    published.add(name)
                    if (name in sections) {
                        val rev = rows.getValue(name).revision + 1
                        rows[name] = RemoteRow(name, rev, true, AccountCrypto.encrypt(device[name].toString(), activeKey), 30)
                    }
                }
            }, { published.add("device") })
        }
        var fingerprint = PasswordRecovery.fingerprint(old)
        var interruptAt = -1
        var race = false
        var activeKey = fresh
        var reads = 0
        fun row(name: String, key: ByteArray, time: Long, rev: Long = 5) =
            RemoteRow(name, rev, true, AccountCrypto.encrypt(sample(name, "remote").toString(), key), time)

        suspend fun sync(key: ByteArray = fresh, restoring: Boolean = false, empty: Boolean = false, consent: FreshStartOffer? = null): Boolean {
            activeKey = key
            val verify = PasswordRecovery.needsVerification(key, fingerprint, restoring, mismatch)
            val fetched = rows.values.filter { PasswordRecovery.needsPull(it.revision, revisions[it.section] ?: 0, it.encrypted, verify) }
            reads += fetched.size
            if (!verify && fetched.isEmpty()) return true
            val complete = PasswordRecovery.reconcile(fetched, key, fingerprint, 20, restoring,
                local = {
                    if (empty) buildJsonObject {
                        putJsonObject("tmdb") { put("language", "en") }
                        putJsonArray("items") { addJsonObject { put("deleted", true) } }
                        putJsonArray("repositories") {}
                        putJsonArray("addons") {}
                    } else device.getValue(it)
                },
                revision = { revisions[it] ?: 0 }, incompleteAddons = { incomplete },
                generation = 1, confirmed = consent, offer = { offer = it },
                apply = { r, obj ->
                    val name = r.section
                    val merge = name == "addons" && PasswordRecovery.firstLink(
                        revisions[name] ?: 0, hashes[name].orEmpty(), restoring)
                    applied[name] = obj
                    device[name] = if (merge) buildJsonObject {
                        put("addons", JsonArray(obj.getValue("addons").jsonArray +
                            device.getValue(name).getValue("addons").jsonArray))
                    } else obj
                    revisions[name] = r.revision
                    hashes[name] = if (merge) "" else obj.toString()
                    if (failureAfterApply) throw IOException("interrupted")
                },
                replace = { r, data ->
                    val name = r.section
                    if (writes.size == interruptAt) throw IOException("offline")
                    if (race) rows[name] = row(name, fresh, 25, 6)
                    if (rows.getValue(name).revision != r.revision) throw IOException("conflict")
                    rows[name] = RemoteRow(name, r.revision + 1, true, AccountCrypto.encrypt(data.toString(), key), 30)
                    revisions[name] = r.revision + 1
                    hashes[name] = data.toString()
                    writes.add(name)
                },
                checkpoint = { fingerprint = it; restored = true }
            )
            mismatch = !complete
            return complete
        }

        fun assertRestored() {
            assertEquals(sections, writes)
            assertEquals(PasswordRecovery.fingerprint(fresh), fingerprint)
            rows.forEach { (name, r) ->
                assertEquals(sample(name).toString(), AccountCrypto.decrypt(r.payload!!, fresh))
                assertNull(AccountCrypto.decrypt(r.payload, old))
            }
        }
    }

    @Test fun resetRestoresAllFour() = runBlocking {
        val fake = FakeServer()
        assertTrue(fake.sync())
        fake.assertRestored()
    }

    @Test fun interruptedRestorationResumesWithoutDoubleWrites() = runBlocking {
        val fake = FakeServer()
        fake.interruptAt = 2
        assertTrue(runCatching { fake.sync() }.exceptionOrNull() is IOException)
        assertEquals(PasswordRecovery.fingerprint(old), fake.fingerprint)
        fake.interruptAt = -1
        assertTrue(fake.sync())
        assertEquals(8, fake.reads)
        fake.assertRestored()
    }

    @Test fun retryVerifiesCompletedRowWithoutRevertingLaterLocalEdit() = runBlocking {
        val fake = FakeServer()
        fake.interruptAt = 3
        assertTrue(runCatching { fake.sync() }.exceptionOrNull() is IOException)
        val edited = sample("secrets", "edited")
        fake.device["secrets"] = edited
        fake.interruptAt = -1
        assertTrue(fake.sync())
        assertEquals(8, fake.reads)
        assertEquals(edited, fake.device["secrets"])
    }

    @Test fun readableRowFromAnotherDeviceWins() = runBlocking {
        val fake = FakeServer()
        fake.rows["addons"] = fake.row("addons", fresh, 24, 6)
        assertTrue(fake.sync())
        assertEquals(sample("addons", "remote"), fake.applied["addons"])
        assertEquals(sections.drop(1), fake.writes)
    }

    @Test fun unreadableNewOrUndatedRowsBlockCheckpoint() = runBlocking {
        for (time in listOf(0L, 20L, 21L)) {
            val fake = FakeServer()
            fake.rows["progress"] = fake.row("progress", old, time)
            assertFalse(fake.sync())
            assertFalse("progress" in fake.writes)
            assertEquals(PasswordRecovery.fingerprint(old), fake.fingerprint)
        }
    }

    @Test fun fullSignOutNeverOverwrites() = runBlocking {
        val fake = FakeServer()
        fake.fingerprint = ""
        assertFalse(fake.sync(restoring = true, empty = true))
        assertFalse(fake.sync(restoring = true))
        assertTrue(fake.writes.isEmpty())
    }

    private fun emptySections() = FakeServer().also {
        it.device["plugins"] = buildJsonObject { putJsonArray("repositories") {} }
        it.device["secrets"] = buildJsonObject { putJsonObject("tmdb") { put("language", "en") } }
    }

    @Test fun syncedEmptyCopiesRecover() = runBlocking {
        val fake = emptySections()
        assertTrue(fake.sync())
        assertEquals(sections, fake.writes)
        assertEquals(PasswordRecovery.fingerprint(fresh), fake.fingerprint)
    }

    @Test fun unseenEmptyCopiesStayProtected() = runBlocking {
        val fake = emptySections()
        fake.revisions["plugins"] = 4
        fake.revisions["secrets"] = 4
        assertFalse(fake.sync())
        assertEquals(listOf("addons", "progress"), fake.writes)
        assertEquals(mapOf("plugins" to 5L, "secrets" to 5L), fake.offer?.revisions)
        assertTrue(fake.sync(consent = requireNotNull(fake.offer)))
        assertEquals(listOf("addons", "progress", "plugins", "secrets"), fake.writes)
    }

    @Test fun mismatchAndPendingKeepPublicSync() = runBlocking {
        val fake = FakeServer()
        fake.fingerprint = ""
        fake.hashes.clear()
        assertFalse(fake.sync())
        fake.publish()
        assertEquals(fake.publicRows + "device", fake.published)
        fake.published.clear()
        fake.mismatch = false
        fake.publish(pending = PasswordRecovery.needsVerification(fresh, fake.fingerprint, false, false))
        assertEquals(fake.publicRows + "device", fake.published)
    }

    @Test fun interruptedFirstLinkPreservesMergedAddons() = runBlocking {
        val fake = FakeServer()
        fake.fingerprint = ""
        fake.hashes.clear()
        fake.revisions.clear()
        fake.failureAfterApply = true
        assertTrue(runCatching { fake.sync(old) }.exceptionOrNull() is IOException)
        fake.failureAfterApply = false
        assertTrue(fake.sync(old))
        fake.publish()
        assertTrue("addons" in fake.published)
        val result = Json.parseToJsonElement(AccountCrypto.decrypt(fake.rows.getValue("addons").payload!!, old)!!)
        assertEquals(2, result.jsonObject.getValue("addons").jsonArray.size)
    }

    @Test fun upgradeKeepsUnsyncedEdit() = runBlocking {
        val fake = FakeServer()
        fake.fingerprint = ""
        fake.device["secrets"] = sample("secrets", "edited")
        assertTrue(fake.sync(old))
        fake.publish()
        assertTrue("secrets" in fake.published)
        assertEquals(sample("secrets", "edited").toString(),
            AccountCrypto.decrypt(fake.rows.getValue("secrets").payload!!, old))
    }

    @Test fun restoreAndIncompleteAddonsStillApply() = runBlocking {
        val fake = FakeServer()
        fake.fingerprint = ""
        fake.hashes["addons"] = sample("addons", "remote").toString()
        fake.incomplete = true
        assertTrue(fake.sync(old))
        assertTrue("addons" in fake.applied)
        fake.applied.clear()
        fake.incomplete = false
        assertTrue(fake.sync(old, restoring = true))
        assertEquals(sections.toSet(), fake.applied.keys)
    }

    private fun newDevice() = FakeServer().apply {
        fingerprint = ""
        revisions.clear()
        hashes.clear()
    }

    @Test fun freshOnlyForStrictlyOlderUnreadableRows() = runBlocking {
        for (time in listOf(0L, 20L, 21L, 10L)) {
            val fake = newDevice()
            fake.rows["progress"] = fake.row("progress", old, time)
            assertFalse(fake.sync())
            assertEquals(time == 10L, fake.offer != null)
        }
    }

    @Test fun cancelDoesNotWriteAndConfirmOnlyReplacesUnreadable() = runBlocking {
        val fake = newDevice()
        fake.rows["addons"] = fake.row("addons", fresh, 25, 6)
        assertFalse(fake.sync(restoring = true))
        assertFalse(fake.sync(restoring = true, consent = null))
        assertTrue(fake.writes.isEmpty())
        assertEquals("", fake.fingerprint)
        assertTrue(fake.sync(restoring = true, consent = requireNotNull(fake.offer), empty = true))
        assertEquals(sections.drop(1), fake.writes)
        assertEquals(sample("addons", "remote"), fake.applied["addons"])
        assertTrue(fake.restored)
    }

    @Test fun interruptedFreshRequiresNewConfirmation() = runBlocking {
        val fake = newDevice()
        fake.sync()
        fake.interruptAt = 2
        assertTrue(runCatching { fake.sync(consent = requireNotNull(fake.offer)) }.exceptionOrNull() is IOException)
        assertEquals("", fake.fingerprint)
        fake.interruptAt = -1
        assertFalse(fake.sync())
        assertEquals(2, fake.writes.size)
        assertTrue(fake.sync(consent = requireNotNull(fake.offer)))
        fake.assertRestored()
    }

    @Test fun changedRevisionVoidsConsent() = runBlocking {
        val fake = newDevice()
        fake.sync()
        val offer = requireNotNull(fake.offer)
        assertFalse(fake.sync(consent = FreshStartOffer(0, offer.revisions)))
        assertTrue(fake.writes.isEmpty())
        fake.rows["progress"] = fake.row("progress", old, 15, 6)
        assertFalse(fake.sync(consent = offer))
        assertTrue(fake.writes.isEmpty())
    }

    @Test fun freshConflictRereadsWinner() = runBlocking {
        val fake = newDevice()
        fake.sync()
        fake.race = true
        assertTrue(runCatching { fake.sync(consent = requireNotNull(fake.offer)) }.exceptionOrNull() is IOException)
        fake.race = false
        assertFalse(fake.sync())
        assertEquals(sample("addons", "remote"), fake.applied["addons"])
        assertTrue(fake.writes.isEmpty())
    }

    @Test fun samePasswordSkipsCleanRows() = runBlocking {
        val fake = FakeServer()
        assertTrue(fake.sync(old))
        assertEquals(0, fake.reads)
        assertTrue(fake.writes.isEmpty())
    }

    @Test fun legacyFingerprintRequiresProofAndOnlyChecksOnce() = runBlocking {
        val fake = FakeServer()
        fake.fingerprint = ""
        assertFalse(fake.sync())
        assertEquals("", fake.fingerprint)
        assertTrue(fake.sync(old))
        assertTrue(fake.sync(old))
        assertEquals(8, fake.reads)
        assertTrue(fake.writes.isEmpty())
    }

    @Test fun revisionRaceNeverOverwritesOtherDevice() = runBlocking {
        val fake = FakeServer()
        fake.race = true
        assertTrue(runCatching { fake.sync() }.exceptionOrNull() is IOException)
        fake.race = false
        assertTrue(fake.sync())
        assertFalse("addons" in fake.writes)
        assertEquals(sample("addons", "remote"), fake.applied["addons"])
    }

    @Test fun mismatchNeverDirectsSignOut() {
        val strings = File("src/main/res/values/strings.xml").readLines().single { "qa_sync_key_mismatch" in it }
        assertFalse(strings.contains("sign out", ignoreCase = true))
    }

    @Test fun signedInCardOffersInPlaceRecovery() {
        val card = File("src/main/java/com/quern/app/ui/screens/QuernAccountCard.kt").readText()
        assertTrue(card.substringBefore("qa_desc_signed_out").contains("R.string.qa_enter_new_password"))
    }
}

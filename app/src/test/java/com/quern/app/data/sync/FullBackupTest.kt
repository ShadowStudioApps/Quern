package com.quern.app.data.sync

import kotlinx.serialization.json.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class FullBackupTest {
    private fun obj(text: String) = Json.parseToJsonElement(text).jsonObject
    private val rows = obj("""{"formatVersion":1,"items":[{"profileId":"p","contentId":"srv:s:1","title":"Test","updatedAt":8},{"profileId":"p","contentId":"2","updatedAt":7,"deleted":true}]}""")
    private val sections = mapOf(
        "settings" to obj("""{"formatVersion":1,"values":{"showHeroBanner":true}}"""),
        "settings_tv" to obj("""{"formatVersion":1,"values":{"screenScalePercent":85}}"""),
        "settings_phone" to obj("""{"formatVersion":1,"values":{"screenScalePercent":95}}"""),
        "profiles" to obj("""{"formatVersion":1,"profiles":[{"id":"p","name":"Test"}]}"""),
        "addons" to obj("""{"formatVersion":1,"addons":[{"manifestUrl":"https://example.com/manifest.json","enabled":true,"order":0}],"hiddenCatalogKeys":["a"],"homeRowOrder":["b","a"]}"""),
        "collections" to obj("""{"version":1,"collections":[{"id":"a","name":"Test","folders":[]}]}"""),
        "plugins" to obj("""{"formatVersion":1,"repositories":[{"repoId":"r","updatedAt":2,"manifestUrl":"https://example.com/plugins.json","plugins":[{"pluginId":"p","enabled":true,"order":0}]}]}"""),
        "servers" to obj("""{"formatVersion":1,"servers":[{"id":"s","name":"Test","type":"PLEX","baseUrl":"https://example.com","enabled":true}]}"""),
        "favorites" to rows, "progress" to rows
    )
    private val secrets = obj("""{"debrid":{"test":"private-key"},"tmdb":{"apiKey":"user-only"},"trakt":{"accessToken":"private-access"},"profilePins":{"p":"private-hash"},"servers":[{"baseUrl":"https://example.com","password":"private-password","token":"private-token"}]}""")
    private fun file(keys: Boolean, items: Map<String, JsonObject> = sections) =
        FullBackup.encode(items, secrets.takeIf { keys }, "passphrase".takeIf { keys }, "tv", "test")

    @Test fun roundTripWithAndWithoutSecretsFiltersDeviceSettings() {
        for (keys in listOf(false, true)) {
            val bytes = file(keys)
            for (device in listOf("tv","phone")) {
                val preview = FullBackup.parse(bytes, device)
                assertEquals(keys, preview.needsPassword)
                val plan = if (keys) FullBackup.unlock(preview, "passphrase", device, BackupAttempts())!! else preview
                assertTrue(plan.bad.toString(), plan.bad.isEmpty())
                assertEquals(1, plan.count("progress"))
                assertEquals(keys, plan.hasSecrets)
                for ((key, item) in sections) {
                    if (key.startsWith("settings_") && key != "settings_$device") assertFalse(key in plan.sections)
                    else assertEquals(key, item, plan.sections[key])
                }
                if (keys) assertEquals(secrets, plan.sections.getValue("secrets").jsonObject)
            }
        }
    }

    @Test fun noPlaintextCredentialsStreamsOrScripts() {
        val unsafe = sections + mapOf(
            "servers" to obj("""{"servers":[{"id":"s","type":"PLEX","password":"private-password","token":"private-token","baseUrl":"https://u:private-password@example.com/?token=private-token"}]}"""),
            "progress" to obj("""{"items":[{"contentId":"srv:s:2","posterUrl":"https://example.com/p?token=private-token","lastStreamUrl":"https://example.com/play"}]}"""),
            "plugins" to obj("""{"formatVersion":1,"repositories":[{"repoId":"r","updatedAt":2,"manifestUrl":"https://example.com/plugins.json","cachedScript":"script-body"}]}""")
        )
        for (keys in listOf(false,true)) {
            val output = file(keys, unsafe).decodeToString()
            for (word in listOf("private-", "user-only", "passphrase", "lastStreamUrl", "cachedScript", "script-body", "TMDB_DEFAULT_API_KEY"))
                assertFalse(word, output.contains(word))
        }
    }

    @Test fun passwordsProtectAllSectionsAndUnprotectedFilesKeepAddonUrls() {
        val url = "https://example.com/long-private-config/manifest.json"
        val items = sections + ("addons" to obj("""{"addons":[{"manifestUrl":"$url"}]}"""))
        val raw = file(false, items).decodeToString()
        assertTrue(raw.contains(url))
        val encrypted = file(true, items).decodeToString()
        assertFalse(encrypted.contains(url))
        assertFalse(encrypted.contains("example.com"))
        assertEquals(JsonPrimitive(true), obj(encrypted)["encrypted"])
        val preview = FullBackup.parse(encrypted.encodeToByteArray(), "phone")
        assertTrue(preview.sections.isEmpty())
        assertFalse("addons" in preview.summary())
        val unlocked = FullBackup.unlock(preview, "passphrase", "phone", BackupAttempts())!!
        assertEquals(items["addons"], unlocked.sections["addons"])
    }

    @Test fun wrongPasswordHidesCountsAndLocksForThirtySeconds() {
        val plan = FullBackup.parse(file(true), "phone")
        var time = 0L
        val gate = BackupAttempts { time }
        repeat(5) { assertNull(FullBackup.unlock(plan, "wrong", "phone", gate)) }
        assertEquals(30L, gate.remaining())
        assertNull(FullBackup.unlock(plan, "passphrase", "phone", gate))
        assertTrue(plan.sections.isEmpty())
        time += 30000
        assertEquals(secrets, FullBackup.unlock(plan,"passphrase","phone",gate)!!.sections["secrets"])
    }

    @Test fun tamperingFailsAuthenticationAndMalformedSectionsStayIsolated() {
        val invalid = sections + mapOf(
            "profiles" to obj("""{"profiles":[{"id":"p","name":"A"},{"id":"p","name":"B"}]}"""),
            "favorites" to obj("""{"formatVersion":2,"items":[]}""")
        )
        val locked = FullBackup.parse(file(true, invalid), "tv")
        val plan = FullBackup.unlock(locked, "passphrase", "tv", BackupAttempts())!!
        assertEquals(setOf("profiles", "favorites"), plan.bad)
        val box = locked.envelope!!
        val original = box.getValue("ciphertext").jsonPrimitive.content
        val changed = (if (original.startsWith("A")) "B" else "A") + original.drop(1)
        assertNull(BackupAttempts().unlock(JsonObject(box + ("ciphertext" to JsonPrimitive(changed))), "passphrase", true))
        assertEquals(rows, plan.sections["progress"])
    }

    @Test fun offlineReplacementDoesNotClearOrPushAndSuccessReusesFetchedData() = runBlocking {
        val addons = obj("""{"addons":[{"manifestUrl":"https://example.com/a/manifest.json"},{"manifestUrl":"https://example.com/b/manifest.json"}]}""")
        val plan = FullBackup.parse(file(false, sections + ("addons" to addons)), "phone")
        val local = mutableListOf("existing")
        var pushes = 0
        var calls = 0
        suspend fun replace(offline: Boolean) = withPreparedReplacement(plan, "settings_phone",
            { emptyList() }, { it }, fetch = { url ->
                calls++
                if (offline && "/b/" in url) throw java.io.IOException()
                url
            }, connected = { true }, commit = { prepared ->
                local.clear()
                local.addAll(prepared.manifests.values)
                pushes++
            })
        val error = runCatching { replace(true) }.exceptionOrNull()
        assertEquals("addons", (error as BackupFailure).part)
        assertEquals(listOf("existing"), local)
        assertEquals(0, pushes)
        calls = 0
        replace(false)
        assertEquals(2, calls)
        assertEquals(2, local.size)
        assertEquals(1, pushes)
    }

    @Test fun collectionFailureStopsReplacementBeforeFetchingOrWriting() = runBlocking {
        val plan = FullBackup.parse(file(false), "tv")
        val failure = runCatching {
            withPreparedReplacement(plan, "settings_tv", { error("invalid") }, { it },
                fetch = { throw AssertionError() }, connected = { true }, commit = { throw AssertionError() })
        }.exceptionOrNull()
        assertEquals("collections", (failure as BackupFailure).part)
    }

    @Test fun offlineEvenWithoutManifestsRejectsReplace() = runBlocking {
        val plain = file(false, sections + ("addons" to obj("""{"addons":[]}""")))
        val plan = FullBackup.parse(plain, "tv")
        val failure = runCatching {
            withPreparedReplacement(plan, "settings_tv", { emptyList() }, { it },
                fetch = { throw AssertionError() }, connected = { false }, commit = { throw AssertionError() })
        }.exceptionOrNull()
        assertEquals("network", (failure as BackupFailure).part)
    }

    @Test fun embeddedServerCredentialsAreRemovedFromBothServerLists() {
        val raw = "https://user:private-password@example.com/?password=private-password&token=private-token"
        val server = obj("""{"servers":[{"id":"s","name":"Test","type":"PLEX","baseUrl":"$raw"}]}""")
        val bytes = FullBackup.encode(sections + ("servers" to server), server, "passphrase", "tv", "test")
        assertFalse(bytes.decodeToString().contains("private-"))
        val plan = FullBackup.unlock(FullBackup.parse(bytes, "phone"), "passphrase", "phone", BackupAttempts())!!
        val unlocked = plan.sections.getValue("secrets").jsonObject
        assertEquals(plan.sections["servers"], unlocked)
        assertEquals("https://example.com", unlocked.getValue("servers").jsonArray.first().jsonObject.getValue("baseUrl").jsonPrimitive.content)
    }

    @Test fun mergeKeepsNewerItemsAndDoesNotReviveTombstones() {
        assertTrue(QuernSyncEngine.shouldKeepLocalItem(2,false,1,false,true))
        assertTrue(QuernSyncEngine.shouldKeepLocalItem(3,true,2,false,true))
        assertTrue(QuernSyncEngine.shouldKeepLocalItem(3,true,3,false,true))
        assertFalse(QuernSyncEngine.shouldKeepLocalItem(2,false,3,true,true))
    }

    @Test fun validatesHeaderSizeAndSkipsInvalidRepository() {
        val raw = file(false).decodeToString()
        for (bad in listOf(raw.replace("quern-backup","future"),raw.replaceFirst("\"version\":1","\"version\":2"))) {
            assertThrows(IllegalArgumentException::class.java) { FullBackup.parse(bad.encodeToByteArray(),"tv") }
        }
        assertThrows(IllegalArgumentException::class.java) { ByteArray(BACKUP_LIMIT + 1).inputStream().readBackup() }
        val plan = FullBackup.parse(raw.replace("https://example.com/plugins.json","http://example.com/p").encodeToByteArray(),"phone")
        assertEquals(setOf("plugins"), plan.bad)
        assertEquals(rows, plan.sections["favorites"])
    }

    @Test fun existingStremioAndJsonLibraryShapesStillDecode() {
        val items = JsonArray(listOf(obj("""{"_id":"a","type":"movie","name":"Test"}""")))
        for (key in listOf("library","watchlist","favorites","libraryItems"))
            assertEquals(items, legacyLibraryArrays(JsonObject(mapOf(key to items))).single())
        assertEquals(items, stremioLibraryItems(JsonObject(mapOf("result" to items))))
    }
}

package com.quern.app.domain.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KidsProfileCreationTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun kidsProfileRoundTripsThroughSettingsJsonAndProfilesSyncPayload() {
        val created = UserProfile(
            id = "prof_kids1",
            name = "Kids",
            avatarColorHex = 0xFF10B981L,
            pinCode = "pbkdf2:1234",
            avatarKey = "star",
            isKids = true
        )

        // 1. Settings save/load JSON round-trip (profiles_json in SettingsStore)
        val encodedSettingsProfiles = json.encodeToString(listOf(created))
        val decodedSettingsProfiles = json.decodeFromString<List<UserProfile>>(encodedSettingsProfiles)
        assertEquals(1, decodedSettingsProfiles.size)
        assertTrue(decodedSettingsProfiles.first().isKids)
        assertEquals("prof_kids1", decodedSettingsProfiles.first().id)

        // 2. PROFILES sync section push/apply round-trip (matches QuernSyncEngine Section.PROFILES)
        val syncPayload = buildJsonObject {
            put("formatVersion", 1)
            put("profiles", buildJsonArray {
                add(buildJsonObject {
                    put("id", created.id)
                    put("name", created.name)
                    put("avatarColorHex", created.avatarColorHex)
                    put("avatarKey", created.avatarKey)
                    put("isKids", created.isKids)
                })
                add(buildJsonObject {
                    put("id", "prof_legacy")
                    put("name", "Legacy Adult")
                    put("avatarColorHex", 0xFF345372L)
                    // Older sync snapshot omitting "isKids"
                })
            })
        }

        val parsedProfiles = (syncPayload["profiles"] as kotlinx.serialization.json.JsonArray)
            .map { it as JsonObject }
            .map { p ->
                UserProfile(
                    id = (p["id"] as JsonPrimitive).content,
                    name = (p["name"] as JsonPrimitive).content,
                    avatarColorHex = (p["avatarColorHex"] as JsonPrimitive).content.toLong(),
                    isKids = (p["isKids"] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull() ?: false
                )
            }

        assertEquals(true, parsedProfiles.first { it.id == "prof_kids1" }.isKids)
        assertEquals(false, parsedProfiles.first { it.id == "prof_legacy" }.isKids)
    }
}

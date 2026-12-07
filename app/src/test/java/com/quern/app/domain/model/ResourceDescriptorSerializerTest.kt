package com.quern.app.domain.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ResourceDescriptorSerializerTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun toleratesNullAndNonArrayTypesAndIdPrefixes() {
        val manifestJson = """
            {
              "id": "com.example.test",
              "name": "Test Addon",
              "version": "1.0.0",
              "resources": [
                "catalog",
                {
                  "name": "meta",
                  "types": null,
                  "idPrefixes": null
                },
                {
                  "name": "stream",
                  "types": ["movie", "series"],
                  "idPrefixes": "not-an-array"
                }
              ]
            }
        """.trimIndent()

        val manifest = json.decodeFromString<AddonManifest>(manifestJson)
        assertEquals(3, manifest.resources.size)
        assertEquals("catalog", manifest.resources[0].name)

        assertEquals("meta", manifest.resources[1].name)
        assertNull(manifest.resources[1].types)
        assertNull(manifest.resources[1].idPrefixes)

        assertEquals("stream", manifest.resources[2].name)
        assertEquals(listOf("movie", "series"), manifest.resources[2].types)
        assertNull(manifest.resources[2].idPrefixes)
    }
}

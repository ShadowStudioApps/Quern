package com.quern.app.data.local

import androidx.room.withTransaction
import com.quern.app.domain.model.CollectionSet
import com.quern.app.domain.model.FolderSource
import com.quern.app.domain.model.HomeCollection
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

class CollectionStore(private val db: QuernDatabase) {
    private val dao = db.collectionDao()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    val changes = dao.observe().map { decodeStored(it) }

    suspend fun read(): List<HomeCollection> = decodeStored(dao.load())

    suspend fun update(transform: (List<HomeCollection>) -> List<HomeCollection>) {
        db.withTransaction {
            val current = read()
            val updated = decode(encode(transform(current)))
            if (updated != current) dao.put(CollectionSetEntity(0, encode(updated)))
        }
    }

    fun encode(collections: List<HomeCollection>): String =
        json.encodeToString(CollectionSet.serializer(), CollectionSet(collections = collections))

    fun decode(payload: String): List<HomeCollection> {
        require(payload.length <= 250_000)
        val set = json.decodeFromString(CollectionSet.serializer(), payload)
        require(set.version == 1 && set.collections.size <= 100)
        require(set.collections.map { it.id }.distinct().size == set.collections.size)
        val folderIds = hashSetOf<String>()
        return set.collections.map { collection ->
            require(collection.id.matches(ID) && collection.name.isNotBlank() &&
                collection.name.length <= 120 && collection.folders.size <= 100)
            collection.copy(folders = collection.folders.map { folder ->
                require(folder.id.matches(ID) && folderIds.add(folder.id) &&
                    folder.title.isNotBlank() && folder.title.length <= 120)
                require(when (folder.source) {
                    FolderSource.CATALOG -> folder.sourceId.isNotBlank() && folder.sourceId.length <= 512 &&
                        !folder.sourceId.contains("://") && !folder.sourceId.contains('?') && !folder.sourceId.contains('@')
                    else -> folder.sourceId.toIntOrNull()?.let { it > 0 } == true
                })
                folder.copy(image = folder.image?.takeIf { it.matches(TMDB_IMAGE) })
            })
        }
    }

    private fun decodeStored(row: CollectionSetEntity?): List<HomeCollection> =
        row?.let { runCatching { decode(it.payload) }.getOrDefault(emptyList()) }.orEmpty()

    private companion object {
        val ID = Regex("[a-zA-Z0-9_-]{1,64}")
        val TMDB_IMAGE = Regex("https://image\\.tmdb\\.org/t/p/[a-zA-Z0-9_]+/[a-zA-Z0-9_.-]+")
    }
}

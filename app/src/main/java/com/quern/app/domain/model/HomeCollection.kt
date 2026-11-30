package com.quern.app.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class FolderSource { DISCOVER, CATALOG, LIST }

@Serializable
enum class DiscoverBy(val parameter: String) {
    NETWORK("with_networks"), COMPANY("with_companies"), GENRE("with_genres"), KEYWORD("with_keywords")
}

@Serializable
enum class CollectionSort(val parameter: String) {
    POPULAR("popularity.desc"), NEWEST("date"), TOP_RATED("vote_average.desc")
}

@Serializable
data class CollectionFolder(
    val id: String,
    val title: String,
    val source: FolderSource,
    val sourceId: String,
    val discoverBy: DiscoverBy = DiscoverBy.GENRE,
    val mediaType: MediaType = MediaType.MOVIE,
    val sort: CollectionSort = CollectionSort.POPULAR,
    val image: String? = null
)

@Serializable
data class HomeCollection(
    val id: String,
    val name: String,
    val pinned: Boolean = false,
    val folders: List<CollectionFolder> = emptyList()
) {
    val rowKey: String get() = "collection_$id"
}

@Serializable
data class CollectionSet(val version: Int = 1, val collections: List<HomeCollection> = emptyList())

data class CollectionSourceOption(val id: String, val label: String, val image: String? = null)

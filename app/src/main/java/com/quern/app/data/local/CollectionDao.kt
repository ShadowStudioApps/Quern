package com.quern.app.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "collection_sets")
data class CollectionSetEntity(@PrimaryKey val id: Int, val payload: String)

@Dao
interface CollectionDao {
    @Query("SELECT * FROM collection_sets WHERE id = 0")
    fun observe(): Flow<CollectionSetEntity?>

    @Query("SELECT * FROM collection_sets WHERE id = 0")
    suspend fun load(): CollectionSetEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entity: CollectionSetEntity)
}

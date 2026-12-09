package com.mockgo.app.core.data

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

data class RouteWithPoints(
    @Embedded val route: RouteEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "route_id"
    )
    val points: List<RoutePointEntity>
)

@Dao
interface LocationHistoryDao {
    @Query("SELECT * FROM location_history ORDER BY pinned DESC, timestamp DESC, id DESC")
    fun observeAll(): Flow<List<LocationHistoryEntity>>

    @Query("SELECT * FROM location_history WHERE is_favorite = 1 ORDER BY pinned DESC, timestamp DESC, id DESC")
    fun observeFavorites(): Flow<List<LocationHistoryEntity>>

    @Query(
        "SELECT * FROM location_history WHERE name LIKE '%' || :query || '%' OR address LIKE '%' || :query || '%' ORDER BY pinned DESC, timestamp DESC"
    )
    fun search(query: String): Flow<List<LocationHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: LocationHistoryEntity): Long

    @Query("UPDATE location_history SET is_favorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: Long, favorite: Boolean)

    @Query("UPDATE location_history SET pinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: Long, pinned: Boolean)

    @Query("DELETE FROM location_history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM location_history WHERE is_favorite = 0")
    suspend fun clearNonFavorites()

    @Query("DELETE FROM location_history")
    suspend fun clearAll()
}

@Dao
interface RouteDao {
    @Query("SELECT * FROM route ORDER BY pinned DESC, timestamp DESC, id DESC")
    fun observeRoutes(): Flow<List<RouteEntity>>

    @Transaction
    @Query("SELECT * FROM route WHERE id = :routeId LIMIT 1")
    suspend fun getRouteWithPoints(routeId: Long): RouteWithPoints?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRoute(route: RouteEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPoints(points: List<RoutePointEntity>)

    @Query("DELETE FROM route_point WHERE route_id = :routeId")
    suspend fun deletePointsForRoute(routeId: Long)

    @Query("UPDATE route SET is_favorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: Long, favorite: Boolean)

    @Query("UPDATE route SET pinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: Long, pinned: Boolean)

    @Query("DELETE FROM route WHERE id = :id")
    suspend fun deleteRoute(id: Long)

    @Query("DELETE FROM route")
    suspend fun clearAll()
}

@Dao
interface SearchHistoryDao {
    @Query("SELECT * FROM search_history ORDER BY timestamp DESC LIMIT 50")
    fun observeRecent(): Flow<List<SearchHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SearchHistoryEntity)

    @Query("DELETE FROM search_history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM search_history")
    suspend fun clearAll()
}

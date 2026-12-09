package com.mockgo.app.core.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "location_history",
    indices = [
        Index(value = ["timestamp"]),
        Index(value = ["longitude", "latitude"])
    ]
)
data class LocationHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val address: String = "",
    val longitude: Double,
    val latitude: Double,
    val altitude: Double = 35.0,
    val timestamp: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "is_favorite") val isFavorite: Boolean = false,
    val pinned: Boolean = false,
    @ColumnInfo(name = "group_name") val groupName: String = ""
)

@Entity(
    tableName = "route",
    indices = [Index(value = ["timestamp"])]
)
data class RouteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String = "",
    val distance: Double = 0.0,
    val duration: Long = 0L,
    @ColumnInfo(name = "point_count") val pointCount: Int = 0,
    val timestamp: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "is_favorite") val isFavorite: Boolean = false,
    val pinned: Boolean = false,
    @ColumnInfo(name = "group_name") val groupName: String = ""
)

@Entity(
    tableName = "route_point",
    foreignKeys = [
        ForeignKey(
            entity = RouteEntity::class,
            parentColumns = ["id"],
            childColumns = ["route_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["route_id", "point_order"])]
)
data class RoutePointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "route_id") val routeId: Long,
    @ColumnInfo(name = "point_order") val pointOrder: Int,
    val longitude: Double,
    val latitude: Double,
    val altitude: Double = 35.0,
    val speed: Float = 0f,
    val timestamp: Long? = null
)

@Entity(
    tableName = "search_history",
    indices = [Index(value = ["keyword"], unique = true)]
)
data class SearchHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val keyword: String,
    val timestamp: Long = System.currentTimeMillis()
)

package com.mockgo.app.feature.map

import com.mockgo.app.core.model.MapLayerType
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.MapTileIndex

/**
 * Online map tile sources accessible directly from mainland China without an API key,
 * aligned with WGS-84 coordinates.
 *
 * Uses OSM-DE / OSM-FR street mirrors (verified high-zoom tiles in China) and ArcGIS World Imagery
 * for satellite view, avoiding ArcGIS World_Street_Map's zoom>=14 blank placeholder tiles in China.
 */
object MapTileSources {

    private fun createArcGisSource(
        name: String,
        serviceName: String,
        maxZoom: Int = 18
    ): OnlineTileSourceBase {
        return object : OnlineTileSourceBase(
            name,
            1,
            maxZoom,
            256,
            ".jpg",
            arrayOf("https://server.arcgisonline.com/ArcGIS/rest/services/$serviceName/MapServer/tile/")
        ) {
            override fun getTileURLString(pMapTileIndex: Long): String {
                val z = MapTileIndex.getZoom(pMapTileIndex)
                val x = MapTileIndex.getX(pMapTileIndex)
                val y = MapTileIndex.getY(pMapTileIndex)
                return "$baseUrl$z/$y/$x"
            }
        }
    }

    val OSM_DE_STREET: OnlineTileSourceBase = XYTileSource(
        "OSM-DE-Street",
        1,
        18,
        256,
        ".png",
        arrayOf("https://tile.openstreetmap.de/")
    )

    val OSM_FR_STREET: OnlineTileSourceBase = XYTileSource(
        "OSM-FR-Street",
        1,
        18,
        256,
        ".png",
        arrayOf("https://a.tile.openstreetmap.fr/osmfr/")
    )

    val ARCGIS_SATELLITE: OnlineTileSourceBase = createArcGisSource("ArcGIS-Imagery", "World_Imagery", 18)

    fun fromLayerType(layerType: MapLayerType): OnlineTileSourceBase = when (layerType) {
        MapLayerType.STANDARD -> OSM_DE_STREET
        MapLayerType.TOPO -> OSM_FR_STREET
        MapLayerType.SATELLITE -> ARCGIS_SATELLITE
    }
}

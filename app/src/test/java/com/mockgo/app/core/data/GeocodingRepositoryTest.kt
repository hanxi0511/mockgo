package com.mockgo.app.core.data

import com.mockgo.app.core.model.CoordinateConverter
import com.mockgo.app.core.model.MapLayerType
import com.mockgo.app.feature.map.MapTileSources
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.osmdroid.util.MapTileIndex
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class GeocodingRepositoryTest {

    @Test
    fun `tile sources build valid urls cleanly`() {
        val idx = MapTileIndex.getTileIndex(12, 3373, 1551)
        val streetUrl = MapTileSources.fromLayerType(MapLayerType.STANDARD).getTileURLString(idx)
        val topoUrl = MapTileSources.fromLayerType(MapLayerType.TOPO).getTileURLString(idx)
        val satUrl = MapTileSources.fromLayerType(MapLayerType.SATELLITE).getTileURLString(idx)

        assertEquals(
            "https://tile.openstreetmap.de/12/3373/1551.png",
            streetUrl
        )
        assertEquals(
            "https://a.tile.openstreetmap.fr/osmfr/12/3373/1551.png",
            topoUrl
        )
        assertEquals(
            "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/12/1551/3373",
            satUrl
        )
    }

    @Test
    fun `splits chinese intersection and relaxes corporate poi queries`() {
        assertEquals(
            listOf("锦业一路", "丈八四路"),
            GeocodingRepository.splitSearchTokens("锦业一路与丈八四路")
        )
        assertEquals(
            listOf("锦业一路", "丈八四路"),
            GeocodingRepository.splitSearchTokens("锦业一路 和 丈八四路 交叉口")
        )
        val relaxed = GeocodingRepository.buildRelaxedQueries("陕西省移动公司")
        assertTrue(relaxed.contains("陕西省移动"))
        assertTrue(relaxed.contains("陕西移动"))
    }

    @Test
    fun `parses amap poi json and converts gcj02 to wgs84`() {
        val gcj = CoordinateConverter.wgs84ToGcj02(39.908722, 116.397499)
        val json = """
            {
              "status": "1",
              "pois": [
                {
                  "name": "天安门",
                  "pname": "北京市",
                  "cityname": "北京市",
                  "adname": "东城区",
                  "address": [],
                  "location": "${gcj.longitude},${gcj.latitude}"
                }
              ]
            }
        """.trimIndent()
        val parsed = GeocodingRepository.parseAmapSearchJson(json)
        assertEquals(1, parsed.size)
        assertEquals("天安门", parsed[0].name)
        assertEquals("北京市 东城区", parsed[0].address)
        assertEquals(39.908722, parsed[0].latitude, 1e-5)
        assertEquals(116.397499, parsed[0].longitude, 1e-5)
    }

    @Test
    fun `parses photon search and reverse json`() {
        val searchJson = """
            {
              "type": "FeatureCollection",
              "features": [
                {
                  "geometry": {"coordinates": [120.14897, 30.24280]},
                  "properties": {
                    "name": "西湖",
                    "street": "苏堤",
                    "district": "西湖区",
                    "city": "杭州市",
                    "state": "浙江省",
                    "country": "中国"
                  }
                }
              ]
            }
        """.trimIndent()
        val results = GeocodingRepository.parsePhotonJson(searchJson)
        assertEquals(1, results.size)
        assertEquals("西湖", results[0].name)
        assertTrue(results[0].address.contains("杭州市"))
        assertEquals(30.24280, results[0].latitude, 1e-5)
        assertEquals(120.14897, results[0].longitude, 1e-5)

        val rev = GeocodingRepository.parsePhotonReverseJson(searchJson)
        assertTrue(rev.contains("苏堤"))
        assertTrue(rev.contains("西湖"))
    }

    @Test
    fun `parses open meteo json and coordinate input search`() = runTest {
        val meteoJson = """
            {
              "results": [
                {
                  "name": "上海",
                  "latitude": 31.22222,
                  "longitude": 121.45806,
                  "country": "中国",
                  "admin1": "上海市"
                }
              ]
            }
        """.trimIndent()
        val parsed = GeocodingRepository.parseOpenMeteoJson(meteoJson)
        assertEquals(1, parsed.size)
        assertEquals("上海", parsed[0].name)
        assertEquals("中国 上海市", parsed[0].address)

        val repo = GeocodingRepository()
        val coordRes = repo.search("31.239666, 121.499809")
        assertEquals(1, coordRes.size)
        assertEquals(31.239666, coordRes[0].latitude, 1e-6)
    }
}

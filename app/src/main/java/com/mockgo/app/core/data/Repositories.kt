package com.mockgo.app.core.data

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import android.util.Log
import com.mockgo.app.core.model.CoordinateConverter
import com.mockgo.app.core.model.RouteWaypoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

class LocationRepository(
    private val locationDao: LocationHistoryDao,
    private val searchDao: SearchHistoryDao
) {
    fun observeHistory(): Flow<List<LocationHistoryEntity>> = locationDao.observeAll()
    fun observeFavorites(): Flow<List<LocationHistoryEntity>> = locationDao.observeFavorites()
    fun searchHistory(query: String): Flow<List<LocationHistoryEntity>> = locationDao.search(query)
    fun observeSearchKeywords(): Flow<List<SearchHistoryEntity>> = searchDao.observeRecent()

    suspend fun recordTeleport(
        name: String,
        address: String,
        latitude: Double,
        longitude: Double,
        altitude: Double,
        isFavorite: Boolean = false
    ): Long {
        return locationDao.insert(
            LocationHistoryEntity(
                name = name.ifBlank { String.format("%.5f, %.5f", latitude, longitude) },
                address = address,
                longitude = longitude,
                latitude = latitude,
                altitude = altitude,
                timestamp = System.currentTimeMillis(),
                isFavorite = isFavorite
            )
        )
    }

    suspend fun setFavorite(id: Long, favorite: Boolean) = locationDao.setFavorite(id, favorite)
    suspend fun setPinned(id: Long, pinned: Boolean) = locationDao.setPinned(id, pinned)
    suspend fun deleteHistory(id: Long) = locationDao.deleteById(id)
    suspend fun clearNonFavorites() = locationDao.clearNonFavorites()
    suspend fun clearAllHistory() = locationDao.clearAll()

    suspend fun recordSearchKeyword(keyword: String) {
        val trimmed = keyword.trim()
        if (trimmed.isNotEmpty()) {
            searchDao.upsert(SearchHistoryEntity(keyword = trimmed, timestamp = System.currentTimeMillis()))
        }
    }

    suspend fun deleteSearchKeyword(id: Long) = searchDao.deleteById(id)
    suspend fun clearSearchHistory() = searchDao.clearAll()
}

class RouteRepository(private val routeDao: RouteDao) {

    fun observeRoutes(): Flow<List<RouteEntity>> = routeDao.observeRoutes()

    suspend fun getRouteWithPoints(routeId: Long): RouteWithPoints? = routeDao.getRouteWithPoints(routeId)

    suspend fun saveRoute(
        name: String,
        description: String,
        waypoints: List<RouteWaypoint>,
        existingId: Long? = null,
        estimatedSpeedMps: Float = 1.5f
    ): Long {
        val totalDistance = calculateTotalDistance(waypoints)
        val estDurationSec = (totalDistance / estimatedSpeedMps.coerceAtLeast(0.1f)).toLong()
        val routeId = if (existingId != null && existingId > 0) {
            routeDao.deletePointsForRoute(existingId)
            routeDao.insertRoute(
                RouteEntity(
                    id = existingId,
                    name = name,
                    description = description,
                    distance = totalDistance,
                    duration = estDurationSec,
                    pointCount = waypoints.size,
                    timestamp = System.currentTimeMillis()
                )
            )
            existingId
        } else {
            routeDao.insertRoute(
                RouteEntity(
                    name = name,
                    description = description,
                    distance = totalDistance,
                    duration = estDurationSec,
                    pointCount = waypoints.size,
                    timestamp = System.currentTimeMillis()
                )
            )
        }
        val pointEntities = waypoints.mapIndexed { index, wp ->
            RoutePointEntity(
                routeId = routeId,
                pointOrder = index,
                longitude = wp.longitude,
                latitude = wp.latitude,
                altitude = wp.altitude,
                speed = wp.speedOverride ?: 0f,
                timestamp = System.currentTimeMillis()
            )
        }
        routeDao.insertPoints(pointEntities)
        return routeId
    }

    suspend fun setFavorite(id: Long, favorite: Boolean) = routeDao.setFavorite(id, favorite)
    suspend fun setPinned(id: Long, pinned: Boolean) = routeDao.setPinned(id, pinned)
    suspend fun deleteRoute(id: Long) = routeDao.deleteRoute(id)
    suspend fun clearAll() = routeDao.clearAll()

    companion object {
        fun calculateTotalDistance(waypoints: List<RouteWaypoint>): Double {
            if (waypoints.size < 2) return 0.0
            var total = 0.0
            for (i in 0 until waypoints.lastIndex) {
                total += CoordinateConverter.distanceMeters(
                    waypoints[i].latitude,
                    waypoints[i].longitude,
                    waypoints[i + 1].latitude,
                    waypoints[i + 1].longitude
                )
            }
            return total
        }
    }
}

data class PlaceSearchResult(
    val name: String,
    val address: String,
    val latitude: Double,
    val longitude: Double
)

class GeocodingRepository(private val appContext: Context? = null) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    private val presetPlaces = listOf(
        PlaceSearchResult("天安门广场", "北京市东城区东长安街", 39.908722, 116.397499),
        PlaceSearchResult("北京奥林匹克公园", "北京市朝阳区北辰东路", 39.992943, 116.396512),
        PlaceSearchResult("上海东方明珠", "上海市浦东新区世纪大道1号", 31.239666, 121.499809),
        PlaceSearchResult("上海陆家嘴", "上海市浦东新区陆家嘴金融贸易区", 31.236922, 121.497919),
        PlaceSearchResult("广州塔", "广州市海珠区阅江西路222号", 23.106414, 113.324553),
        PlaceSearchResult("深圳科技园", "深圳市南山区高新南一道", 22.540367, 113.952248),
        PlaceSearchResult("杭州西湖", "浙江省杭州市西湖区龙井路1号", 30.242799, 120.148972),
        PlaceSearchResult("成都天府广场", "四川省成都市青羊区人民南路一段", 30.657427, 104.065861),
        PlaceSearchResult("西安钟楼", "陕西省西安市碑林区东大街", 34.259427, 108.947040),
        PlaceSearchResult("南京新街口", "江苏省南京市秦淮区中山南路", 32.041840, 118.784130),
        PlaceSearchResult("武汉黄鹤楼", "湖北省武汉市武昌区蛇山西山坡特1号", 30.544630, 114.302550)
    )

    suspend fun search(query: String, amapWebKey: String = ""): List<PlaceSearchResult> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()

        CoordinateConverter.parseCoordinateInput(trimmed)?.let { parsed ->
            return@withContext listOf(
                PlaceSearchResult(
                    name = "坐标点",
                    address = String.format(Locale.US, "%.6f, %.6f (WGS-84)", parsed.latitude, parsed.longitude),
                    latitude = parsed.latitude,
                    longitude = parsed.longitude
                )
            )
        }

        val key = amapWebKey.trim()
        if (key.isNotEmpty()) {
            val amapResults = runCatching { queryAmapPoi(trimmed, key) }.getOrDefault(emptyList())
            if (amapResults.isNotEmpty()) return@withContext amapResults
        }

        val tokens = splitSearchTokens(trimmed)
        if (tokens.size >= 2) {
            val intersectionAndExact = coroutineScope {
                val exactDeferred = async { searchExactPublicSources(trimmed) }
                val tokenDeferreds = tokens.take(3).map { token ->
                    async {
                        val direct = searchExactPublicSources(token)
                        if (direct.isNotEmpty()) direct else queryAndroidGeocoder(token, allowCoarseFallback = false)
                    }
                }
                val exactList = exactDeferred.await()
                val tokenResults = tokenDeferreds.map { it.await() }
                val combined = ArrayList<PlaceSearchResult>()
                val firstList = tokenResults.getOrNull(0).orEmpty()
                val secondList = tokenResults.getOrNull(1).orEmpty()
                if (firstList.isNotEmpty() && secondList.isNotEmpty()) {
                    findClosestPair(firstList, secondList, maxDistanceMeters = 15_000.0)?.let { (a, b) ->
                        val midLat = (a.latitude + b.latitude) / 2.0
                        val midLng = (a.longitude + b.longitude) / 2.0
                        val dist = CoordinateConverter.distanceMeters(a.latitude, a.longitude, b.latitude, b.longitude).toInt()
                        combined.add(
                            PlaceSearchResult(
                                name = "${tokens[0]} × ${tokens[1]} (交汇附近)",
                                address = "参考交汇处 · 相距约${dist}米 · ${a.address.ifBlank { a.name }}",
                                latitude = midLat,
                                longitude = midLng
                            )
                        )
                    }
                }
                combined.addAll(exactList)
                for (list in tokenResults) {
                    combined.addAll(list)
                }
                deduplicateResults(combined)
            }
            if (intersectionAndExact.isNotEmpty()) return@withContext intersectionAndExact
        }

        val exactMerged = searchExactPublicSources(trimmed)
        val sysDetailed = if (exactMerged.isNotEmpty()) emptyList() else queryAndroidGeocoder(trimmed, allowCoarseFallback = false)
        val primaryCombined = deduplicateResults(exactMerged + sysDetailed)
        if (primaryCombined.isNotEmpty()) return@withContext primaryCombined

        // Chinese POI / corporate suffix / administrative filler relaxation (e.g., "陕西省移动公司" -> "陕西移动")
        val relaxedQueries = buildRelaxedQueries(trimmed)
        if (relaxedQueries.isNotEmpty()) {
            val relaxedMerged = coroutineScope {
                relaxedQueries.take(3).map { candidate ->
                    async { searchExactPublicSources(candidate) }
                }.flatMap { it.await() }
            }
            val dedupedRelaxed = deduplicateResults(relaxedMerged)
            if (dedupedRelaxed.isNotEmpty()) return@withContext dedupedRelaxed

            for (relaxed in relaxedQueries) {
                val sysRelaxed = queryAndroidGeocoder(relaxed, allowCoarseFallback = false)
                if (sysRelaxed.isNotEmpty()) return@withContext sysRelaxed
            }
        }

        val sysCoarse = queryAndroidGeocoder(trimmed, allowCoarseFallback = true)
        if (sysCoarse.isNotEmpty()) return@withContext sysCoarse

        return@withContext emptyList()
    }

    private suspend fun searchExactPublicSources(query: String): List<PlaceSearchResult> = coroutineScope {
        val photonDeferred = async { runCatching { queryPhoton(query) }.getOrDefault(emptyList()) }
        val meteoDeferred = async { runCatching { queryOpenMeteo(query) }.getOrDefault(emptyList()) }
        val presetMatches = presetPlaces.filter {
            it.name.contains(query, ignoreCase = true) ||
                it.address.contains(query, ignoreCase = true)
        }
        val photonList = photonDeferred.await()
        val meteoList = meteoDeferred.await()
        deduplicateResults(presetMatches + photonList + meteoList)
    }

    private fun deduplicateResults(items: List<PlaceSearchResult>): List<PlaceSearchResult> {
        val combined = LinkedHashMap<String, PlaceSearchResult>()
        for (item in items) {
            val dedupKey = "${item.name}_${String.format(Locale.US, "%.3f_%.3f", item.latitude, item.longitude)}"
            combined.putIfAbsent(dedupKey, item)
        }
        return combined.values.take(12)
    }

    private fun findClosestPair(
        aList: List<PlaceSearchResult>,
        bList: List<PlaceSearchResult>,
        maxDistanceMeters: Double
    ): Pair<PlaceSearchResult, PlaceSearchResult>? {
        var bestPair: Pair<PlaceSearchResult, PlaceSearchResult>? = null
        var bestDist = Double.MAX_VALUE
        for (a in aList) {
            for (b in bList) {
                val d = CoordinateConverter.distanceMeters(a.latitude, a.longitude, b.latitude, b.longitude)
                if (d < bestDist && d <= maxDistanceMeters) {
                    bestDist = d
                    bestPair = a to b
                }
            }
        }
        return bestPair
    }

    private suspend fun queryAndroidGeocoder(query: String, allowCoarseFallback: Boolean): List<PlaceSearchResult> {
        val ctx = appContext ?: return emptyList()
        val present = runCatching { Geocoder.isPresent() }.getOrDefault(false)
        if (!present) return emptyList()
        val geocoder = Geocoder(ctx, Locale.CHINA)
        val rawAddresses: List<Address> = withTimeoutOrNull(3500L) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    runCatching {
                        geocoder.getFromLocationName(
                            query,
                            5,
                            object : Geocoder.GeocodeListener {
                                override fun onGeocode(addresses: MutableList<Address>) {
                                    if (cont.isActive) cont.resume(addresses)
                                }

                                override fun onError(errorMessage: String?) {
                                    if (cont.isActive) cont.resume(emptyList())
                                }
                            }
                        )
                    }.onFailure {
                        if (cont.isActive) cont.resume(emptyList())
                    }
                }
            } else {
                withContext(Dispatchers.IO) {
                    @Suppress("DEPRECATION")
                    runCatching { geocoder.getFromLocationName(query, 5).orEmpty() }.getOrDefault(emptyList())
                }
            }
        } ?: emptyList()

        return rawAddresses.mapNotNull { addr ->
            if (!addr.hasLatitude() || !addr.hasLongitude()) return@mapNotNull null
            val lat = addr.latitude
            val lng = addr.longitude
            if (!CoordinateConverter.isValidCoordinate(lat, lng)) return@mapNotNull null
            val line = (0..addr.maxAddressLineIndex.coerceAtLeast(0))
                .mapNotNull { runCatching { addr.getAddressLine(it) }.getOrNull() }
                .filter { it.isNotBlank() }
                .joinToString(" ")
            val isCoarse = isCoarseAdminFallback(query, line)
            if (!allowCoarseFallback && isCoarse) return@mapNotNull null
            runCatching {
                Log.d("MockGoGeocode", "System Geocoder '$query' -> ($lat, $lng), line=$line, coarse=$isCoarse")
            }
            val title = addr.featureName?.takeIf { it.isNotBlank() } ?: query
            PlaceSearchResult(
                name = if (isCoarse) "$title (仅匹配到省级中心)" else title,
                address = line.ifBlank { "${addr.adminArea.orEmpty()} ${addr.locality.orEmpty()} (系统定位服务)".trim() },
                latitude = lat,
                longitude = lng
            )
        }
    }

    private fun isCoarseAdminFallback(query: String, addressLine: String): Boolean {
        val cleanLine = addressLine.trim()
        if (cleanLine.isEmpty()) return false
        return query.length > 4 &&
            cleanLine.length <= 5 &&
            (cleanLine.endsWith("省") || cleanLine.endsWith("市") || cleanLine.endsWith("自治区"))
    }

    suspend fun reverseGeocode(lat: Double, lng: Double, amapWebKey: String = ""): String = withContext(Dispatchers.IO) {
        val key = amapWebKey.trim()
        if (key.isNotEmpty()) {
            val amapAddr = runCatching { queryAmapReverse(lat, lng, key) }.getOrDefault("")
            if (amapAddr.isNotBlank()) return@withContext amapAddr
        }
        runCatching { queryPhotonReverse(lat, lng) }.getOrDefault("")
    }

    private fun queryAmapPoi(query: String, key: String): List<PlaceSearchResult> {
        val url = "https://restapi.amap.com/v3/place/text".toHttpUrl().newBuilder()
            .addQueryParameter("key", key)
            .addQueryParameter("keywords", query)
            .addQueryParameter("offset", "10")
            .addQueryParameter("page", "1")
            .addQueryParameter("extensions", "base")
            .build()
        val req = Request.Builder().url(url).build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            return parseAmapSearchJson(resp.body?.string().orEmpty())
        }
    }

    private fun queryAmapReverse(wgsLat: Double, wgsLng: Double, key: String): String {
        val gcj = CoordinateConverter.wgs84ToGcj02(wgsLat, wgsLng)
        val url = "https://restapi.amap.com/v3/geocode/regeo".toHttpUrl().newBuilder()
            .addQueryParameter("key", key)
            .addQueryParameter("location", String.format(Locale.US, "%.6f,%.6f", gcj.longitude, gcj.latitude))
            .build()
        val req = Request.Builder().url(url).build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return ""
            return parseAmapRegeoJson(resp.body?.string().orEmpty())
        }
    }

    private fun queryPhoton(query: String): List<PlaceSearchResult> {
        val url = "https://photon.komoot.io/api/".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("limit", "10")
            .build()
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "MockGo/1.0 (Android)")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            return parsePhotonJson(resp.body?.string().orEmpty())
        }
    }

    private fun queryPhotonReverse(lat: Double, lng: Double): String {
        val url = "https://photon.komoot.io/reverse".toHttpUrl().newBuilder()
            .addQueryParameter("lat", lat.toString())
            .addQueryParameter("lon", lng.toString())
            .build()
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "MockGo/1.0 (Android)")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return ""
            return parsePhotonReverseJson(resp.body?.string().orEmpty())
        }
    }

    private fun queryOpenMeteo(query: String): List<PlaceSearchResult> {
        val url = "https://geocoding-api.open-meteo.com/v1/search".toHttpUrl().newBuilder()
            .addQueryParameter("name", query)
            .addQueryParameter("count", "6")
            .addQueryParameter("language", "zh")
            .build()
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "MockGo/1.0 (Android)")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            return parseOpenMeteoJson(resp.body?.string().orEmpty())
        }
    }

    companion object {
        fun parseAmapSearchJson(body: String): List<PlaceSearchResult> {
            if (body.isBlank()) return emptyList()
            val root = JSONObject(body)
            if (root.optString("status") != "1") return emptyList()
            val pois = root.optJSONArray("pois") ?: return emptyList()
            val results = ArrayList<PlaceSearchResult>(pois.length())
            for (i in 0 until pois.length()) {
                val poi = pois.optJSONObject(i) ?: continue
                val name = poi.optString("name", "").trim()
                val locParts = poi.optString("location", "").split(",")
                if (locParts.size != 2) continue
                val gcjLng = locParts[0].toDoubleOrNull() ?: continue
                val gcjLat = locParts[1].toDoubleOrNull() ?: continue
                if (!CoordinateConverter.isValidCoordinate(gcjLat, gcjLng)) continue
                val wgs = CoordinateConverter.gcj02ToWgs84Exact(gcjLat, gcjLng)
                val rawAddr = poi.opt("address") as? String ?: ""
                val addr = listOf(
                    poi.optString("pname", ""),
                    poi.optString("cityname", ""),
                    poi.optString("adname", ""),
                    rawAddr
                ).filter { it.isNotBlank() }.distinct().joinToString(" ")
                results.add(
                    PlaceSearchResult(
                        name = name.ifBlank { "高德地点" },
                        address = addr.ifBlank { "高德检索结果 (已转WGS-84)" },
                        latitude = wgs.latitude,
                        longitude = wgs.longitude
                    )
                )
            }
            return results
        }

        fun parseAmapRegeoJson(body: String): String {
            if (body.isBlank()) return ""
            val root = JSONObject(body)
            if (root.optString("status") != "1") return ""
            return root.optJSONObject("regeocode")?.optString("formatted_address", "").orEmpty()
        }

        fun parsePhotonJson(body: String): List<PlaceSearchResult> {
            if (body.isBlank()) return emptyList()
            val root = JSONObject(body)
            val features = root.optJSONArray("features") ?: return emptyList()
            val results = ArrayList<PlaceSearchResult>(features.length())
            for (i in 0 until features.length()) {
                val feat = features.optJSONObject(i) ?: continue
                val coords = feat.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
                if (coords.length() < 2) continue
                val lon = coords.optDouble(0, Double.NaN)
                val lat = coords.optDouble(1, Double.NaN)
                if (!CoordinateConverter.isValidCoordinate(lat, lon)) continue
                val props = feat.optJSONObject("properties") ?: continue
                val name = props.optString("name", "").trim()
                val addrParts = listOf(
                    props.optString("country", ""),
                    props.optString("state", ""),
                    props.optString("city", ""),
                    props.optString("district", ""),
                    props.optString("street", ""),
                    props.optString("housenumber", "")
                ).filter { it.isNotBlank() }.distinct()
                val address = addrParts.joinToString(" ")
                val title = name.ifBlank { addrParts.lastOrNull() ?: "地图位置" }
                results.add(PlaceSearchResult(title, address, lat, lon))
            }
            // Prefer China results first when mixing global results
            return results.sortedByDescending { it.address.contains("中国") }
        }

        fun parsePhotonReverseJson(body: String): String {
            if (body.isBlank()) return ""
            val root = JSONObject(body)
            val features = root.optJSONArray("features") ?: return ""
            if (features.length() == 0) return ""
            val props = features.optJSONObject(0)?.optJSONObject("properties") ?: return ""
            return listOf(
                props.optString("state", ""),
                props.optString("city", ""),
                props.optString("district", ""),
                props.optString("street", ""),
                props.optString("name", "")
            ).filter { it.isNotBlank() }.distinct().joinToString(" ")
        }

        fun parseOpenMeteoJson(body: String): List<PlaceSearchResult> {
            if (body.isBlank()) return emptyList()
            val root = JSONObject(body)
            val arr = root.optJSONArray("results") ?: return emptyList()
            val results = ArrayList<PlaceSearchResult>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val lat = obj.optDouble("latitude", Double.NaN)
                val lon = obj.optDouble("longitude", Double.NaN)
                if (!CoordinateConverter.isValidCoordinate(lat, lon)) continue
                val name = obj.optString("name", "").trim()
                if (name.isEmpty()) continue
                val addr = listOf(
                    obj.optString("country", ""),
                    obj.optString("admin1", ""),
                    obj.optString("admin2", "")
                ).filter { it.isNotBlank() }.distinct().joinToString(" ")
                results.add(PlaceSearchResult(name, addr, lat, lon))
            }
            return results
        }

        private val INTERSECTION_STOP_SUFFIX = Regex("(交叉口|交汇处|十字路口|交口|十字|路口|附近|周边|旁边|对面)")
        private val TOKEN_DELIMITERS = Regex("[\\s,，、与和及跟/&+\\-]+")
        private val CORP_SUFFIX = Regex("(股份有限公司|有限责任公司|有限公司|分公司|集团公司|总公司|营业厅|公司|集团)$")
        private val ADMIN_UNIT = Regex("([\\u4e00-\\u9fa5]{2,})(?:省|市)")

        fun splitSearchTokens(query: String): List<String> {
            val cleaned = query.trim().replace(INTERSECTION_STOP_SUFFIX, " ")
            return cleaned.split(TOKEN_DELIMITERS)
                .map { it.trim() }
                .filter { it.length >= 2 }
                .distinct()
        }

        fun buildRelaxedQueries(query: String): List<String> {
            val trimmed = query.trim()
            if (trimmed.length < 3) return emptyList()
            val candidates = LinkedHashSet<String>()
            val noCorp = CORP_SUFFIX.replace(trimmed, "").trim()
            if (noCorp.length >= 2 && noCorp != trimmed) {
                candidates.add(noCorp)
            }
            val baseForAdmin = noCorp.ifBlank { trimmed }
            val noAdminUnit = ADMIN_UNIT.replace(baseForAdmin, "$1").trim()
            if (noAdminUnit.length >= 2 && noAdminUnit != trimmed) {
                candidates.add(noAdminUnit)
            }
            val noAdminFull = ADMIN_UNIT.replace(trimmed, "$1").trim()
            if (noAdminFull.length >= 2 && noAdminFull != trimmed) {
                candidates.add(noAdminFull)
            }
            // Strip leading administrative prefix such as "西安市高新区锦业一路" -> "锦业一路"
            val afterPrefix = Regex("^(?:[\\u4e00-\\u9fa5]{2,4}[省市区县]|高新区|经开区|新区)+").replace(trimmed, "").trim()
            if (afterPrefix.length >= 3 && afterPrefix != trimmed && !afterPrefix.endsWith("公司")) {
                candidates.add(afterPrefix)
            }
            return candidates.toList()
        }
    }
}

package com.mockgo.app.core.model

import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Parses and exports GPX 1.1 tracks/routes/waypoints with coordinate & altitude validation.
 */
object GpxParser {

    data class GpxDocument(
        val name: String,
        val waypoints: List<RouteWaypoint>
    )

    sealed class ParseResult {
        data class Success(val document: GpxDocument) : ParseResult()
        data class Error(val message: String) : ParseResult()
    }

    fun parse(xmlContent: String, defaultAltitude: Double = 35.0): ParseResult {
        if (xmlContent.isBlank()) {
            return ParseResult.Error("GPX 内容为空")
        }
        return try {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
                isExpandEntityReferences = false
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            }
            val builder = factory.newDocumentBuilder()
            val doc = builder.parse(InputSource(StringReader(xmlContent)))
            doc.documentElement.normalize()

            var docName = "导入线路"
            val nameNodes = doc.getElementsByTagName("name")
            if (nameNodes.length > 0) {
                val rawName = nameNodes.item(0)?.textContent?.trim().orEmpty()
                if (rawName.isNotEmpty()) {
                    docName = rawName
                }
            }

            val points = mutableListOf<RouteWaypoint>()
            val tags = listOf("trkpt", "rtept", "wpt")
            for (tag in tags) {
                val nodeList = doc.getElementsByTagName(tag)
                for (i in 0 until nodeList.length) {
                    val elem = nodeList.item(i) as? Element ?: continue
                    val latStr = elem.getAttribute("lat")
                    val lonStr = elem.getAttribute("lon")
                    val lat = latStr.toDoubleOrNull()
                    val lon = lonStr.toDoubleOrNull()
                    if (lat == null || lon == null || !CoordinateConverter.isValidCoordinate(lat, lon)) {
                        return ParseResult.Error("无效 GPX 坐标: lat=$latStr, lon=$lonStr")
                    }

                    var alt = defaultAltitude
                    val eleNodes = elem.getElementsByTagName("ele")
                    if (eleNodes.length > 0) {
                        val eleText = eleNodes.item(0)?.textContent?.trim().orEmpty()
                        if (eleText.isNotEmpty()) {
                            alt = eleText.toDoubleOrNull()
                                ?: return ParseResult.Error("无效 GPX 海拔: $eleText")
                        }
                    }
                    points.add(RouteWaypoint(lat, lon, alt))
                }
                if (points.isNotEmpty()) break
            }

            if (points.size < 2) {
                ParseResult.Error("GPX 至少需要 2 个有效坐标点，当前只有 ${points.size} 个")
            } else {
                ParseResult.Success(GpxDocument(docName, points))
            }
        } catch (e: Exception) {
            ParseResult.Error("GPX 解析失败: ${e.message ?: "格式错误"}")
        }
    }

    fun export(name: String, waypoints: List<RouteWaypoint>): String {
        val safeName = name
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
        return buildString {
            appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
            appendLine("""<gpx version="1.1" creator="MockGo" xmlns="http://www.topografix.com/GPX/1/1">""")
            appendLine("  <trk>")
            appendLine("    <name>$safeName</name>")
            appendLine("    <trkseg>")
            for (pt in waypoints) {
                appendLine(
                    String.format(
                        Locale.US,
                        """      <trkpt lat="%.7f" lon="%.7f"><ele>%.2f</ele></trkpt>""",
                        pt.latitude,
                        pt.longitude,
                        pt.altitude
                    )
                )
            }
            appendLine("    </trkseg>")
            appendLine("  </trk>")
            appendLine("</gpx>")
        }
    }
}

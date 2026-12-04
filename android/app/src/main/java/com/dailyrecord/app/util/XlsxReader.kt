package com.dailyrecord.app.util

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

/**
 * 轻量 XLSX 读取器：只依赖 Android 自带的 XmlPullParser + java.util.zip，无第三方库。
 * 支持 inlineStr / sharedStrings / 数字 / 布尔，足以读取本 App 导出的文件以及 Excel/WPS 另存的文件。
 */
object XlsxReader {

    data class Table(val name: String, val rows: List<List<String>>)

    fun read(bytes: ByteArray): List<Table> {
        val parts = HashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && parts.size < 200) parts[entry.name] = zip.readBytes()
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        val workbook = parts["xl/workbook.xml"] ?: throw IllegalArgumentException("不是有效的 Excel 文件")

        // 工作表名 -> rId
        val sheets = mutableListOf<Pair<String, String>>()
        parse(workbook) { p, event ->
            if (event == XmlPullParser.START_TAG && p.name == "sheet") {
                sheets.add((attr(p, "name") ?: "Sheet") to (attr(p, "id") ?: ""))
            }
        }

        // rId -> 实际 sheet xml 路径
        val rels = HashMap<String, String>()
        parts["xl/_rels/workbook.xml.rels"]?.let { relBytes ->
            parse(relBytes) { p, event ->
                if (event == XmlPullParser.START_TAG && p.name == "Relationship") {
                    val id = attr(p, "Id") ?: ""
                    val target = attr(p, "Target") ?: ""
                    if (id.isNotBlank() && target.isNotBlank()) {
                        rels[id] = when {
                            target.startsWith("/") -> target.removePrefix("/")
                            target.startsWith("xl/") -> target
                            else -> "xl/$target"
                        }
                    }
                }
            }
        }

        // 共享字符串：Excel/WPS 保存的文件普遍用 t="s" + sharedStrings
        val shared = mutableListOf<String>()
        parts["xl/sharedStrings.xml"]?.let { ssBytes ->
            var current = StringBuilder()
            var inText = false
            parse(ssBytes) { p, event ->
                when {
                    event == XmlPullParser.START_TAG && p.name == "si" -> current = StringBuilder()
                    event == XmlPullParser.START_TAG && p.name == "t" -> inText = true
                    event == XmlPullParser.END_TAG && p.name == "t" -> inText = false
                    event == XmlPullParser.END_TAG && p.name == "si" -> shared.add(current.toString())
                    (event == XmlPullParser.TEXT || event == XmlPullParser.CDSECT) && inText -> current.append(p.text)
                }
            }
        }

        return sheets.mapIndexed { index, (name, rid) ->
            val path = rels[rid] ?: "xl/worksheets/sheet${index + 1}.xml"
            val sheetBytes = parts[path] ?: throw IllegalArgumentException("工作表 $name 内容缺失")
            Table(name, readSheet(sheetBytes, shared))
        }
    }

    private fun readSheet(bytes: ByteArray, shared: List<String>): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        var col = 0
        var type = ""
        var value = StringBuilder()
        var captureTag = ""

        parse(bytes) { p, event ->
            when {
                event == XmlPullParser.START_TAG && p.name == "row" -> row = mutableListOf()
                event == XmlPullParser.END_TAG && p.name == "row" -> rows.add(row.toList())
                event == XmlPullParser.START_TAG && p.name == "c" -> {
                    col = columnOf(attr(p, "r") ?: "")
                    type = attr(p, "t") ?: ""
                    value = StringBuilder()
                }
                event == XmlPullParser.START_TAG && (p.name == "v" || p.name == "t") -> captureTag = p.name
                event == XmlPullParser.END_TAG && (p.name == "v" || p.name == "t") -> captureTag = ""
                (event == XmlPullParser.TEXT || event == XmlPullParser.CDSECT) && captureTag.isNotEmpty() -> value.append(p.text)
                event == XmlPullParser.END_TAG && p.name == "c" -> {
                    val final = when (type) {
                        "s" -> value.toString().toIntOrNull()?.let { shared.getOrNull(it) } ?: ""
                        "b" -> if (value.toString() == "1") "true" else "false"
                        else -> value.toString()
                    }
                    while (row.size <= col) row.add("")
                    row[col] = final
                }
            }
        }
        return rows
    }

    private fun columnOf(ref: String): Int {
        var result = -1
        for (ch in ref) {
            if (!ch.isLetter()) break
            result = result * 26 + (ch.uppercaseChar().code - 'A'.code + 1)
        }
        return (result - 1).coerceAtLeast(0)
    }

    /** 按 localName 找属性，自动兼容带命名空间的 r:id / r:embed 等 */
    private fun attr(p: XmlPullParser, localName: String): String? {
        for (i in 0 until p.attributeCount) {
            val name = p.getAttributeName(i)
            if (name == localName || name.substringAfter(':') == localName) {
                return p.getAttributeValue(i)
            }
        }
        return null
    }

    private inline fun parse(bytes: ByteArray, crossinline onEvent: (XmlPullParser, Int) -> Unit) {
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setInput(ByteArrayInputStream(bytes), "UTF-8")
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            onEvent(parser, event)
            event = parser.next()
        }
    }
}

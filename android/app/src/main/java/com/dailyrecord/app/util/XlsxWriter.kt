package com.dailyrecord.app.util

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 极简 XLSX 生成器：直接按 OOXML 规范拼装 zip 包，不依赖 Apache POI（体积 0 增加）。
 *
 * 支持：多工作表、加粗蓝底表头、冻结首行、列宽、自动筛选、单元格自动换行。
 * 文本一律用 inlineStr 写入，避免 sharedStrings 索引复杂度。
 */
data class XlsxSheet(
    val name: String,
    val header: List<String>,
    val rows: List<List<Any?>>,
    val widths: List<Int> = emptyList(),
)

object XlsxWriter {

    fun build(sheets: List<XlsxSheet>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.put("[Content_Types].xml", contentTypes(sheets.size))
            zip.put("_rels/.rels", rootRels())
            zip.put("xl/workbook.xml", workbook(sheets))
            zip.put("xl/_rels/workbook.xml.rels", workbookRels(sheets.size))
            zip.put("xl/styles.xml", styles())
            sheets.forEachIndexed { i, s -> zip.put("xl/worksheets/sheet${i + 1}.xml", sheet(s)) }
        }
        return out.toByteArray()
    }

    // ---------- 包结构 ----------

    private fun ZipOutputStream.put(name: String, text: String) {
        putNextEntry(ZipEntry(name))
        write(text.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private fun contentTypes(sheetCount: Int): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
        sb.append("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">")
        sb.append("<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>")
        sb.append("<Default Extension=\"xml\" ContentType=\"application/xml\"/>")
        sb.append("<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>")
        sb.append("<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>")
        for (i in 1..sheetCount) {
            sb.append("<Override PartName=\"/xl/worksheets/sheet$i.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>")
        }
        sb.append("</Types>")
        return sb.toString()
    }

    private fun rootRels(): String =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>" +
            "</Relationships>"

    private fun workbook(sheets: List<XlsxSheet>): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
        sb.append("<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" ")
        sb.append("xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">")
        sb.append("<sheets>")
        sheets.forEachIndexed { i, s ->
            sb.append("<sheet name=\"").append(esc(safeSheetName(s.name, i))).append("\" sheetId=\"")
                .append(i + 1).append("\" r:id=\"rId").append(i + 1).append("\"/>")
        }
        sb.append("</sheets></workbook>")
        return sb.toString()
    }

    private fun workbookRels(sheetCount: Int): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
        sb.append("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">")
        for (i in 1..sheetCount) {
            sb.append("<Relationship Id=\"rId$i\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet$i.xml\"/>")
        }
        sb.append("<Relationship Id=\"rId${sheetCount + 1}\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>")
        sb.append("</Relationships>")
        return sb.toString()
    }

    /** 样式：0=正文（垂直居中）、1=表头（白字 + 品牌蓝底 + 细边框）、2=正文带边框自动换行 */
    private fun styles(): String =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">" +
            "<fonts count=\"2\">" +
            "<font><sz val=\"11\"/><color rgb=\"FF222A3E\"/><name val=\"Calibri\"/></font>" +
            "<font><b/><sz val=\"11\"/><color rgb=\"FFFFFFFF\"/><name val=\"Calibri\"/></font>" +
            "</fonts>" +
            "<fills count=\"3\">" +
            "<fill><patternFill patternType=\"none\"/></fill>" +
            "<fill><patternFill patternType=\"gray125\"/></fill>" +
            "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FF4F6BED\"/><bgColor indexed=\"64\"/></patternFill></fill>" +
            "</fills>" +
            "<borders count=\"2\">" +
            "<border><left/><right/><top/><bottom/><diagonal/></border>" +
            "<border>" +
            "<left style=\"thin\"><color rgb=\"FFDCE3F5\"/></left>" +
            "<right style=\"thin\"><color rgb=\"FFDCE3F5\"/></right>" +
            "<top style=\"thin\"><color rgb=\"FFDCE3F5\"/></top>" +
            "<bottom style=\"thin\"><color rgb=\"FFDCE3F5\"/></bottom>" +
            "<diagonal/>" +
            "</border>" +
            "</borders>" +
            "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>" +
            "<cellXfs count=\"3\">" +
            "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyAlignment=\"1\">" +
            "<alignment vertical=\"center\"/></xf>" +
            "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"2\" borderId=\"1\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\">" +
            "<alignment horizontal=\"center\" vertical=\"center\"/></xf>" +
            "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"1\" xfId=\"0\" applyBorder=\"1\" applyAlignment=\"1\">" +
            "<alignment vertical=\"center\" wrapText=\"1\"/></xf>" +
            "</cellXfs>" +
            "<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles>" +
            "</styleSheet>"

    // ---------- 工作表 ----------

    private fun sheet(s: XlsxSheet): String {
        val colCount = maxOf(s.header.size, s.rows.maxOfOrNull { it.size } ?: 0).coerceAtLeast(1)
        val rowCount = s.rows.size + 1
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
        sb.append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">")
        sb.append("<dimension ref=\"A1:").append(colRef(colCount - 1)).append(rowCount).append("\"/>")
        // 冻结首行
        sb.append("<sheetViews><sheetView workbookViewId=\"0\">")
        sb.append("<pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/>")
        sb.append("</sheetView></sheetViews>")
        sb.append("<sheetFormatPr defaultRowHeight=\"18\"/>")
        // 列宽
        sb.append("<cols>")
        for (c in 0 until colCount) {
            val w = s.widths.getOrNull(c) ?: defaultWidth(s.header.getOrNull(c) ?: "")
            sb.append("<col min=\"").append(c + 1).append("\" max=\"").append(c + 1)
                .append("\" width=\"").append(w).append("\" customWidth=\"1\"/>")
        }
        sb.append("</cols>")
        sb.append("<sheetData>")
        // 表头
        sb.append("<row r=\"1\" ht=\"26\" customHeight=\"1\">")
        s.header.forEachIndexed { c, h -> cell(sb, c, 1, h, headerStyle = true) }
        sb.append("</row>")
        // 数据行
        s.rows.forEachIndexed { ri, row ->
            val r = ri + 2
            sb.append("<row r=\"").append(r).append("\">")
            row.forEachIndexed { c, v -> cell(sb, c, r, v, headerStyle = false) }
            sb.append("</row>")
        }
        sb.append("</sheetData>")
        sb.append("<autoFilter ref=\"A1:").append(colRef(colCount - 1)).append(rowCount).append("\"/>")
        sb.append("<pageMargins left=\"0.7\" right=\"0.7\" top=\"0.75\" bottom=\"0.75\" header=\"0.3\" footer=\"0.3\"/>")
        sb.append("</worksheet>")
        return sb.toString()
    }

    private fun cell(sb: StringBuilder, col: Int, row: Int, value: Any?, headerStyle: Boolean) {
        val ref = colRef(col) + row
        val style = if (headerStyle) 1 else 2
        when (value) {
            null -> sb.append("<c r=\"").append(ref).append("\" s=\"").append(style).append("\"/>")
            is Number -> {
                val d = value.toDouble()
                if (d == Math.floor(d) && !d.isInfinite() && kotlin.math.abs(d) < 1e15) {
                    sb.append("<c r=\"").append(ref).append("\" s=\"").append(style).append("\"><v>")
                        .append(value.toLong()).append("</v></c>")
                } else {
                    sb.append("<c r=\"").append(ref).append("\" s=\"").append(style).append("\"><v>")
                        .append(d).append("</v></c>")
                }
            }
            is Boolean -> sb.append("<c r=\"").append(ref).append("\" s=\"").append(style)
                .append("\" t=\"b\"><v>").append(if (value) 1 else 0).append("</v></c>")
            else -> {
                val text = value.toString()
                if (text.isEmpty()) {
                    sb.append("<c r=\"").append(ref).append("\" s=\"").append(style).append("\"/>")
                } else {
                    sb.append("<c r=\"").append(ref).append("\" s=\"").append(style).append("\" t=\"inlineStr\"><is><t xml:space=\"preserve\">")
                    sb.append(esc(text)).append("</t></is></c>")
                }
            }
        }
    }

    // ---------- 工具 ----------

    private fun defaultWidth(header: String): Int = when {
        header.isBlank() -> 14
        header.contains("备注") || header.contains("内容") -> 40
        header.contains("标题") -> 24
        header.contains("日期") || header.contains("时间") -> 16
        else -> 16
    }

    private fun colRef(index: Int): String {
        var i = index
        val sb = StringBuilder()
        while (i >= 0) {
            sb.insert(0, ('A' + (i % 26)))
            i = i / 26 - 1
        }
        return sb.toString()
    }

    /** Excel 工作表名限制：≤31 字符，且不能含 : \ / ? * [ ] */
    private fun safeSheetName(name: String, index: Int): String {
        val cleaned = name.replace(Regex("[:\\\\/?*\\[\\]]"), " ").trim().ifBlank { "Sheet${index + 1}" }
        return cleaned.take(31)
    }

    /** XML 转义 + 剔除非法控制字符（否则 Excel 会报文件损坏） */
    private fun esc(s: String): String {
        val sb = StringBuilder(s.length + 8)
        s.forEach { ch ->
            when {
                ch == '&' -> sb.append("&amp;")
                ch == '<' -> sb.append("&lt;")
                ch == '>' -> sb.append("&gt;")
                ch == '"' -> sb.append("&quot;")
                ch == '\'' -> sb.append("&apos;")
                ch == '\n' -> sb.append("&#10;")
                ch == '\r' -> {}
                ch == '\t' -> sb.append("&#9;")
                ch.code < 0x20 -> {}
                ch.code in 0xD800..0xDFFF -> sb.append(ch) // 代理对（emoji）原样保留
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}

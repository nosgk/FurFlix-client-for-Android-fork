package com.furflix.app.utils

import android.util.Base64
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * 文档类作品（FA 文档/story 类型：txt/md/html/docx/odt/rtf/epub/fb2）的纯 JVM/轻量解析器，
 * 供自研文档查看器取有序图文块（标题、段落、内嵌图片）与纯文本段落。
 * 零外部重型依赖：docx/odt/epub 走 zip+xml（jsoup），fb2/html 走 jsoup，rtf 走控制词状态机，
 * txt/md 直解码。
 */
object DocumentTextExtractor {

    /** 文档内保序内容块：支持标题、正文段落与内嵌图片混排。 */
    sealed class DocumentBlock {
        data class Heading(val text: String, val level: Int = 1) : DocumentBlock()
        data class Paragraph(val text: String) : DocumentBlock()
        data class Image(val bytes: ByteArray, val caption: String = "") : DocumentBlock()
    }

    /** 解析产物：段落列表（兼容旧调用方/翻译链路）+ 内嵌媒体图 + 保序图文块。 */
    data class ParsedDocument(
        val paragraphs: List<String>,
        val media: List<ByteArray> = emptyList(),
        val blocks: List<DocumentBlock> = emptyList()
    ) {
        val effectiveBlocks: List<DocumentBlock>
            get() = if (blocks.isNotEmpty()) {
                blocks
            } else {
                buildList {
                    paragraphs.forEach { add(DocumentBlock.Paragraph(it)) }
                    media.forEach { add(DocumentBlock.Image(it)) }
                }
            }
    }

    private val SUPPORTED_EXTS = setOf("txt", "md", "markdown", "html", "htm", "doc", "docx", "odt", "rtf", "epub", "fb2")
    private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp")

    fun isSupported(ext: String): Boolean = ext.lowercase(Locale.ROOT) in SUPPORTED_EXTS

    /** FA 文本多为 UTF-8；老上传可能是 cp1252——先按 UTF-8 严格解码，失败回落单字节。 */
    fun decodeText(bytes: ByteArray): String = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
            .decode(java.nio.ByteBuffer.wrap(bytes)).toString()
            .removePrefix("\uFEFF")
    } catch (_: Exception) {
        String(bytes, java.nio.charset.Charset.forName("windows-1252")).removePrefix("\uFEFF")
    }

    /** 纯文本 → 段落（空行分隔；归一化 CRLF）。 */
    fun textToParagraphs(text: String): List<String> =
        text.replace("\r\n", "\n")
            .replace("\r", "\n")
            .split(Regex("\n{2,}"))
            .map { it.trim('\n', ' ') }
            .filter { it.isNotBlank() }

    /** Markdown 轻量解析：识别标题行（#..###）与正文段落。 */
    private fun parseMarkdown(text: String): ParsedDocument {
        val blocks = ArrayList<DocumentBlock>()
        val paragraphs = ArrayList<String>()
        val rawBlocks = textToParagraphs(text)
        val headingRe = Regex("^(#{1,4})\\s+(.+)$")
        for (chunk in rawBlocks) {
            val lines = chunk.split('\n')
            if (lines.size == 1) {
                val m = headingRe.matchEntire(lines[0].trim())
                if (m != null) {
                    val level = m.groupValues[1].length
                    val clean = m.groupValues[2].trim().trim('#').trim()
                    if (clean.isNotEmpty()) {
                        blocks.add(DocumentBlock.Heading(clean, level))
                        paragraphs.add(clean)
                        continue
                    }
                }
            }
            blocks.add(DocumentBlock.Paragraph(chunk))
            paragraphs.add(chunk)
        }
        return ParsedDocument(paragraphs = paragraphs, blocks = blocks)
    }

    /**
     * 作品描述（FA 详情页的 HTML）→ 段落列表，供「从作品描述查看故事」把描述
     * 当正文送进文档查看器。
     */
    fun htmlToParagraphs(html: String): List<String> {
        if (html.isBlank()) return emptyList()
        val withBreaks = html
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("(?i)</(p|div|li|h[1-6]|blockquote|tr)>"), "\n\n")
        val doc = Jsoup.parse(withBreaks)
        return textToParagraphs(
            Parser.unescapeEntities(doc.wholeText(), false)
        )
    }

    /** HTML/XHTML 文档解析（保留标题、段落与内嵌 base64/相对路径图片）。 */
    private fun parseHtmlDocument(
        html: String,
        imageResolver: ((String) -> ByteArray?)? = null
    ): ParsedDocument {
        if (html.isBlank()) return ParsedDocument(emptyList())
        val doc = Jsoup.parse(html)
        doc.select("script, style, noscript").remove()
        val blocks = ArrayList<DocumentBlock>()
        val paragraphs = ArrayList<String>()
        val media = ArrayList<ByteArray>()

        fun emitImage(src: String, alt: String) {
            if (src.isBlank()) return
            val bytes = when {
                src.startsWith("data:image/", ignoreCase = true) && src.contains("base64,", ignoreCase = true) -> {
                    val b64 = src.substringAfter("base64,").trim()
                    runCatching { decodeBase64Flexible(b64) }.getOrNull()
                }
                imageResolver != null -> imageResolver(src)
                else -> null
            }
            if (bytes != null && bytes.isNotEmpty()) {
                blocks.add(DocumentBlock.Image(bytes, alt.trim()))
                media.add(bytes)
            }
        }

        fun walk(el: Element) {
            val tag = el.normalName()
            when (tag) {
                "h1", "h2", "h3", "h4", "h5", "h6" -> {
                    val txt = Parser.unescapeEntities(el.text(), false).trim()
                    if (txt.isNotEmpty()) {
                        blocks.add(DocumentBlock.Heading(txt, tag.drop(1).toIntOrNull() ?: 2))
                        paragraphs.add(txt)
                    }
                }
                "img" -> emitImage(el.attr("src").trim(), el.attr("alt"))
                "image" -> {
                    val href = el.attr("xlink:href").ifBlank { el.attr("href") }.trim()
                    emitImage(href, "")
                }
                "p", "li", "blockquote", "pre" -> {
                    el.select("img").forEach { img -> emitImage(img.attr("src").trim(), img.attr("alt")) }
                    val txt = Parser.unescapeEntities(
                        el.html().replace(Regex("(?i)<br\\s*/?>"), "\n").let { Jsoup.parse(it).wholeText() },
                        false
                    ).trim()
                    if (txt.isNotEmpty()) {
                        blocks.add(DocumentBlock.Paragraph(txt))
                        paragraphs.add(txt)
                    }
                }
                else -> {
                    if (el.children().isEmpty()) {
                        val txt = Parser.unescapeEntities(el.text(), false).trim()
                        if (txt.isNotEmpty()) {
                            blocks.add(DocumentBlock.Paragraph(txt))
                            paragraphs.add(txt)
                        }
                    } else {
                        for (child in el.children()) {
                            walk(child)
                        }
                    }
                }
            }
        }

        val body = doc.body()
        walk(body)
        if (blocks.isEmpty()) {
            val fallback = htmlToParagraphs(html)
            return ParsedDocument(
                paragraphs = fallback,
                media = media,
                blocks = fallback.map { DocumentBlock.Paragraph(it) } + media.map { DocumentBlock.Image(it) }
            )
        }
        return ParsedDocument(paragraphs = paragraphs, media = media, blocks = blocks)
    }

    private fun decodeBase64Flexible(b64: String): ByteArray {
        val cleaned = b64.replace(Regex("\\s+"), "")
        return try {
            java.util.Base64.getDecoder().decode(cleaned)
        } catch (_: Throwable) {
            Base64.decode(cleaned, Base64.DEFAULT)
        }
    }

    private fun zipMediaEntries(entries: Map<String, ByteArray>, prefix: String): List<ByteArray> =
        entries.entries.asSequence()
            .filter { it.key.startsWith(prefix) }
            .filter { it.key.substringAfterLast('.', "").lowercase(Locale.ROOT) in IMAGE_EXTS }
            .sortedBy { it.key }
            .map { it.value }
            .toList()

    private fun readZipEntries(bytes: ByteArray): Map<String, ByteArray> {
        val map = LinkedHashMap<String, ByteArray>()
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                val buf = ByteArray(8192)
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val out = ByteArrayOutputStream()
                        while (true) {
                            val n = zis.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                        }
                        map[entry.name] = out.toByteArray()
                    }
                    entry = zis.nextEntry
                }
            }
        } catch (_: Exception) {
            // 坏 zip：返回已读到的部分，调用方按空文档降级
        }
        return map
    }

    /** docx：按文档流顺序解析 word/document.xml 中的标题、段落与内嵌图片（通过 word/_rels/document.xml.rels 映射）。 */
    private fun parseDocx(bytes: ByteArray): ParsedDocument {
        val entries = readZipEntries(bytes)
        val relsMap = HashMap<String, String>()
        entries["word/_rels/document.xml.rels"]?.let { relBytes ->
            val relDoc = Jsoup.parse(String(relBytes, Charsets.UTF_8), "", Parser.xmlParser())
            for (rel in relDoc.getElementsByTag("Relationship")) {
                val id = rel.attr("Id")
                val target = rel.attr("Target").trimStart('/')
                if (id.isNotEmpty() && target.isNotEmpty()) {
                    val normalized = if (target.startsWith("word/")) target else "word/$target"
                    relsMap[id] = normalized
                }
            }
        }

        val xml = entries["word/document.xml"]?.let { String(it, Charsets.UTF_8) }
        val blocks = ArrayList<DocumentBlock>()
        val paragraphs = ArrayList<String>()
        val orderedMedia = ArrayList<ByteArray>()
        val usedMediaPaths = HashSet<String>()

        if (xml != null) {
            val doc = Jsoup.parse(xml, "", Parser.xmlParser())
            for (p in doc.getElementsByTag("w:p")) {
                // 内嵌图片（DrawingML a:blip 或旧版 VML v:imagedata）
                val embedIds = buildList {
                    p.getElementsByTag("a:blip").forEach { el ->
                        el.attr("r:embed").takeIf { it.isNotEmpty() }?.let(::add)
                    }
                    p.getElementsByTag("v:imagedata").forEach { el ->
                        el.attr("r:id").takeIf { it.isNotEmpty() }?.let(::add)
                    }
                }
                for (rId in embedIds) {
                    val path = relsMap[rId] ?: continue
                    val ext = path.substringAfterLast('.', "").lowercase(Locale.ROOT)
                    if (ext in IMAGE_EXTS) {
                        val imgBytes = entries[path]
                        if (imgBytes != null && imgBytes.isNotEmpty()) {
                            usedMediaPaths.add(path)
                            orderedMedia.add(imgBytes)
                            blocks.add(DocumentBlock.Image(imgBytes))
                        }
                    }
                }

                // w:t 内文本用原始 TextNode 拼接，保留词间空格
                val text = p.getElementsByTag("w:t").joinToString("") { t ->
                    t.textNodes().joinToString("") { n -> n.getWholeText() }
                }.trim()
                if (text.isNotEmpty()) {
                    val styleVal = p.getElementsByTag("w:pStyle").firstOrNull()?.attr("w:val").orEmpty()
                    val isHeading = styleVal.startsWith("Heading", ignoreCase = true) ||
                        styleVal.equals("Title", ignoreCase = true)
                    if (isHeading) {
                        val level = styleVal.filter { it.isDigit() }.toIntOrNull() ?: 1
                        blocks.add(DocumentBlock.Heading(text, level.coerceIn(1, 4)))
                    } else {
                        blocks.add(DocumentBlock.Paragraph(text))
                    }
                    paragraphs.add(text)
                }
            }
        }

        // 未被段落引用的 word/media/* 图片追加到文末
        val extraMedia = entries.entries.asSequence()
            .filter { it.key.startsWith("word/media/") && it.key !in usedMediaPaths }
            .filter { it.key.substringAfterLast('.', "").lowercase(Locale.ROOT) in IMAGE_EXTS }
            .sortedBy { it.key }
            .map { it.value }
            .toList()
        extraMedia.forEach { img ->
            orderedMedia.add(img)
            blocks.add(DocumentBlock.Image(img))
        }

        return ParsedDocument(paragraphs = paragraphs, media = orderedMedia, blocks = blocks)
    }

    /** odt：按顺序解析 content.xml 的 text:h / text:p 与内嵌 draw:image。 */
    private fun parseOdt(bytes: ByteArray): ParsedDocument {
        val entries = readZipEntries(bytes)
        val xml = entries["content.xml"]?.let { String(it, Charsets.UTF_8) }
        val blocks = ArrayList<DocumentBlock>()
        val paragraphs = ArrayList<String>()
        val orderedMedia = ArrayList<ByteArray>()
        val usedPaths = HashSet<String>()

        if (xml != null) {
            val doc = Jsoup.parse(xml, "", Parser.xmlParser())
            val body = doc.getElementsByTag("office:text").firstOrNull() ?: doc
            for (el in body.allElements) {
                val tag = el.tagName()
                if (tag == "draw:image") {
                    val href = el.attr("xlink:href").trimStart('/')
                    val ext = href.substringAfterLast('.', "").lowercase(Locale.ROOT)
                    val imgBytes = entries[href]
                    if (ext in IMAGE_EXTS && imgBytes != null && imgBytes.isNotEmpty() && usedPaths.add(href)) {
                        orderedMedia.add(imgBytes)
                        blocks.add(DocumentBlock.Image(imgBytes))
                    }
                } else if (tag == "text:h") {
                    val txt = el.text().trim()
                    if (txt.isNotEmpty()) {
                        val lvl = el.attr("text:outline-level").toIntOrNull()?.coerceIn(1, 4) ?: 1
                        blocks.add(DocumentBlock.Heading(txt, lvl))
                        paragraphs.add(txt)
                    }
                } else if (tag == "text:p") {
                    val txt = el.text().trim()
                    if (txt.isNotEmpty()) {
                        blocks.add(DocumentBlock.Paragraph(txt))
                        paragraphs.add(txt)
                    }
                }
            }
        }

        entries.entries.asSequence()
            .filter { it.key.startsWith("Pictures/") && it.key !in usedPaths }
            .filter { it.key.substringAfterLast('.', "").lowercase(Locale.ROOT) in IMAGE_EXTS }
            .sortedBy { it.key }
            .forEach { (_, img) ->
                orderedMedia.add(img)
                blocks.add(DocumentBlock.Image(img))
            }

        return ParsedDocument(paragraphs = paragraphs, media = orderedMedia, blocks = blocks)
    }

    /** EPUB 电子书解析：解析 OPF spine 顺序与章节 XHTML/内嵌图片。 */
    private fun parseEpub(bytes: ByteArray): ParsedDocument {
        val entries = readZipEntries(bytes)
        if (entries.isEmpty()) return ParsedDocument(emptyList())

        // 1. 定位 OPF 路径
        val opfPath = entries["META-INF/container.xml"]?.let { cBytes ->
            val cDoc = Jsoup.parse(String(cBytes, Charsets.UTF_8), "", Parser.xmlParser())
            cDoc.getElementsByTag("rootfile").firstOrNull()?.attr("full-path")?.trim()
        } ?: entries.keys.firstOrNull { it.endsWith(".opf", ignoreCase = true) }

        val opfBaseDir = opfPath?.substringBeforeLast('/', "")?.takeIf { opfPath.contains('/') }.orEmpty()
        val spinePaths = ArrayList<String>()

        if (opfPath != null && entries[opfPath] != null) {
            val opfDoc = Jsoup.parse(String(entries[opfPath]!!, Charsets.UTF_8), "", Parser.xmlParser())
            val manifest = HashMap<String, String>()
            for (item in opfDoc.getElementsByTag("item")) {
                val id = item.attr("id")
                val href = item.attr("href")
                if (id.isNotEmpty() && href.isNotEmpty()) {
                    manifest[id] = resolveRelativePath(opfBaseDir, href)
                }
            }
            for (ref in opfDoc.getElementsByTag("itemref")) {
                val idref = ref.attr("idref")
                val path = manifest[idref] ?: continue
                spinePaths.add(path)
            }
        }

        if (spinePaths.isEmpty()) {
            spinePaths.addAll(
                entries.keys
                    .filter { it.endsWith(".xhtml", true) || it.endsWith(".html", true) || it.endsWith(".htm", true) }
                    .sorted()
            )
        }

        val allBlocks = ArrayList<DocumentBlock>()
        val allParagraphs = ArrayList<String>()
        val allMedia = ArrayList<ByteArray>()

        for (chapterPath in spinePaths) {
            val chBytes = entries[chapterPath] ?: continue
            val chDir = chapterPath.substringBeforeLast('/', "").takeIf { chapterPath.contains('/') }.orEmpty()
            val parsed = parseHtmlDocument(decodeText(chBytes)) { relSrc ->
                val resolved = resolveRelativePath(chDir, relSrc.substringBefore('#').substringBefore('?'))
                entries[resolved] ?: entries.entries.firstOrNull {
                    it.key.endsWith("/${relSrc.substringAfterLast('/')}", ignoreCase = true)
                }?.value
            }
            allBlocks.addAll(parsed.blocks)
            allParagraphs.addAll(parsed.paragraphs)
            allMedia.addAll(parsed.media)
        }

        return ParsedDocument(paragraphs = allParagraphs, media = allMedia, blocks = allBlocks)
    }

    /** FictionBook 2.0 (.fb2) 解析：正文段落、章节标题与 <binary> 内嵌图。 */
    private fun parseFb2(bytes: ByteArray): ParsedDocument {
        val xml = decodeText(bytes)
        val doc = Jsoup.parse(xml, "", Parser.xmlParser())
        val binaries = HashMap<String, ByteArray>()
        for (bin in doc.getElementsByTag("binary")) {
            val id = bin.attr("id").trim()
            if (id.isNotEmpty()) {
                runCatching { decodeBase64Flexible(bin.text()) }.getOrNull()?.let { decoded ->
                    if (decoded.isNotEmpty()) binaries[id] = decoded
                }
            }
        }
        val blocks = ArrayList<DocumentBlock>()
        val paragraphs = ArrayList<String>()
        val media = ArrayList<ByteArray>()
        val body = doc.getElementsByTag("body").firstOrNull() ?: doc
        for (el in body.allElements) {
            when (el.tagName().lowercase(Locale.ROOT)) {
                "title" -> {
                    val t = el.text().trim()
                    if (t.isNotEmpty()) {
                        blocks.add(DocumentBlock.Heading(t, 1))
                        paragraphs.add(t)
                    }
                }
                "p" -> {
                    if (el.parent()?.tagName()?.equals("title", ignoreCase = true) == true) continue
                    val t = el.text().trim()
                    if (t.isNotEmpty()) {
                        blocks.add(DocumentBlock.Paragraph(t))
                        paragraphs.add(t)
                    }
                }
                "image" -> {
                    val ref = el.attr("l:href").ifBlank { el.attr("xlink:href") }.trimStart('#')
                    binaries[ref]?.let { img ->
                        blocks.add(DocumentBlock.Image(img))
                        media.add(img)
                    }
                }
            }
        }
        return ParsedDocument(paragraphs = paragraphs, media = media, blocks = blocks)
    }

    private fun resolveRelativePath(baseDir: String, rel: String): String {
        val combined = if (baseDir.isEmpty()) rel else "$baseDir/$rel"
        val parts = ArrayList<String>()
        for (seg in combined.replace('\\', '/').split('/')) {
            when {
                seg.isEmpty() || seg == "." -> Unit
                seg == ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts.add(seg)
            }
        }
        return parts.joinToString("/")
    }

    /**
     * RTF 解析：剥控制词/目标组（fonttbl/colortbl/stylesheet 等），支持 `\uN` Unicode、
     * `\'hh` 十六进制字符转义，以及 `\pict` 内嵌 PNG/JPEG 十六进制图片抽取。
     */
    private fun parseRtf(bytes: ByteArray): ParsedDocument {
        val raw = decodeText(bytes)
        val text = StringBuilder()
        val blocks = ArrayList<DocumentBlock>()
        val paragraphs = ArrayList<String>()
        val media = ArrayList<ByteArray>()

        fun flushTextBuffer() {
            val built = text.toString()
            text.setLength(0)
            built.split('\n').map { it.trim() }.filter { it.isNotBlank() }.forEach { para ->
                paragraphs.add(para)
                blocks.add(DocumentBlock.Paragraph(para))
            }
        }

        var i = 0
        var groupDepth = 0
        var skipUntilDepth = -1
        var pictDepth = -1
        val pictHex = StringBuilder()
        var pictIsRaster = false

        while (i < raw.length) {
            val c = raw[i]
            when {
                c == '{' -> groupDepth++
                c == '}' -> {
                    if (pictDepth >= 0 && groupDepth == pictDepth) {
                        if (pictIsRaster && pictHex.length >= 64) {
                            decodeHexBytes(pictHex.toString())?.let { imgBytes ->
                                flushTextBuffer()
                                media.add(imgBytes)
                                blocks.add(DocumentBlock.Image(imgBytes))
                            }
                        }
                        pictDepth = -1
                        pictIsRaster = false
                        pictHex.setLength(0)
                    }
                    groupDepth--
                    if (skipUntilDepth >= 0 && groupDepth < skipUntilDepth) skipUntilDepth = -1
                }
                c == '\\' && i + 1 < raw.length -> {
                    val next = raw[i + 1]
                    when {
                        next == '\\' || next == '{' || next == '}' -> {
                            if (skipUntilDepth < 0 && pictDepth < 0) text.append(next)
                            i += 2
                            continue
                        }
                        next == '\'' -> {
                            val hex = raw.substring(i + 2, (i + 4).coerceAtMost(raw.length))
                            val code = hex.toIntOrNull(16)
                            if (code != null) {
                                if (skipUntilDepth < 0 && pictDepth < 0) text.append(code.toChar())
                                i += 4
                            } else {
                                i += 2
                            }
                            continue
                        }
                        next == '~' -> {
                            if (skipUntilDepth < 0 && pictDepth < 0) text.append(' ')
                            i += 2
                            continue
                        }
                        else -> {
                            var j = i + 1
                            while (j < raw.length && raw[j].isLetter()) j++
                            val word = raw.substring(i + 1, j)
                            var k = j
                            val numStart = k
                            if (k < raw.length && raw[k] == '-') k++
                            while (k < raw.length && raw[k].isDigit()) k++
                            val numStr = raw.substring(numStart, k)
                            if (k < raw.length && raw[k] == ' ') k++
                            when (word) {
                                "par", "line", "sect", "page" -> if (pictDepth < 0) text.append('\n')
                                "tab" -> if (skipUntilDepth < 0 && pictDepth < 0) text.append('\t')
                                "u" -> {
                                    val code = numStr.toIntOrNull()
                                    if (code != null && skipUntilDepth < 0 && pictDepth < 0) {
                                        val unsigned = if (code < 0) code + 65536 else code
                                        text.append(unsigned.toChar())
                                        // 跳过紧随 \uN 后的替代字符（如 '?'）
                                        if (k < raw.length && raw[k] != '\\' && raw[k] != '{' && raw[k] != '}') k++
                                    }
                                }
                                "pict" -> {
                                    pictDepth = groupDepth
                                    pictIsRaster = false
                                    pictHex.setLength(0)
                                }
                                "pngblip", "jpegblip" -> if (pictDepth >= 0) pictIsRaster = true
                                "fonttbl", "colortbl", "stylesheet", "info",
                                "object", "header", "footer" -> if (pictDepth < 0) skipUntilDepth = groupDepth
                            }
                            i = k
                            continue
                        }
                    }
                }
                c == '\n' || c == '\r' -> Unit
                pictDepth >= 0 -> {
                    if (pictIsRaster && ((c in '0'..'9') || (c in 'a'..'f') || (c in 'A'..'F'))) {
                        pictHex.append(c)
                    }
                }
                skipUntilDepth < 0 -> text.append(c)
            }
            i++
        }
        flushTextBuffer()
        return ParsedDocument(paragraphs = paragraphs, media = media, blocks = blocks)
    }

    private fun decodeHexBytes(hex: String): ByteArray? {
        val len = hex.length and 1.inv()
        if (len < 16) return null
        val out = ByteArray(len / 2)
        var idx = 0
        var i = 0
        while (i < len) {
            val hi = Character.digit(hex[i], 16)
            val lo = Character.digit(hex[i + 1], 16)
            if (hi < 0 || lo < 0) return null
            out[idx++] = ((hi shl 4) or lo).toByte()
            i += 2
        }
        return out
    }

    /**
     * Legacy `.doc` 智能解析：
     * - 许多 FA 作者上传的 `.doc` 实为 RTF (`{\rtf`)、DOCX (`PK\x03\x04`) 或 HTML 改后缀，先按魔数直转无损解析；
     * - 纯正 OLE2 Word 97-2003 二进制文档则提取连续可读正文流（优先 UTF-16LE，回落 CP1252），
     *   剥离文件头、样式表与二进制尾部元数据。
     */
    private fun parseLegacyDoc(bytes: ByteArray): ParsedDocument {
        if (bytes.size < 8) return ParsedDocument(emptyList())
        // 1. ZIP magic -> actually .docx
        if (bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() &&
            bytes[2] == 0x03.toByte() && bytes[3] == 0x04.toByte()
        ) {
            return parseDocx(bytes)
        }
        // 2. RTF magic -> actually .rtf
        val headAscii = String(bytes, 0, minOf(bytes.size, 64), Charsets.ISO_8859_1).trimStart()
        if (headAscii.startsWith("{\\rtf", ignoreCase = true)) {
            return parseRtf(bytes)
        }
        // 3. HTML magic -> actually .html
        if (headAscii.startsWith("<html", ignoreCase = true) ||
            headAscii.startsWith("<!doctype", ignoreCase = true) ||
            headAscii.startsWith("<?xml", ignoreCase = true)
        ) {
            return parseHtmlDocument(decodeText(bytes))
        }
        // 4. OLE2 binary (.doc): extract readable runs (prefer UTF-16LE segments, fallback CP1252)
        val ole2 = bytes[0] == 0xD0.toByte() && bytes[1] == 0xCF.toByte() &&
            bytes[2] == 0x11.toByte() && bytes[3] == 0xE0.toByte()
        if (!ole2) {
            val paras = textToParagraphs(decodeText(bytes))
            return ParsedDocument(paras, blocks = paras.map { DocumentBlock.Paragraph(it) })
        }

        val utf16Runs = extractReadableUtf16Runs(bytes)
        val asciiRuns = extractReadableAsciiRuns(bytes)
        val chosen = if (utf16Runs.sumOf { it.length } >= asciiRuns.sumOf { it.length } / 2 && utf16Runs.isNotEmpty()) {
            utf16Runs
        } else {
            asciiRuns
        }
        return ParsedDocument(
            paragraphs = chosen,
            blocks = chosen.map { DocumentBlock.Paragraph(it) }
        )
    }

    private fun extractReadableUtf16Runs(bytes: ByteArray): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var i = 512 // skip OLE2 header
        while (i + 1 < bytes.size) {
            val lo = bytes[i].toInt() and 0xFF
            val hi = bytes[i + 1].toInt() and 0xFF
            val ch = ((hi shl 8) or lo).toChar()
            if (isDocReadableChar(ch)) {
                sb.append(if (ch == '\r') '\n' else ch)
            } else {
                flushDocRun(sb, out)
            }
            i += 2
        }
        flushDocRun(sb, out)
        return out
    }

    private fun extractReadableAsciiRuns(bytes: ByteArray): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var i = 512
        while (i < bytes.size) {
            val b = bytes[i].toInt() and 0xFF
            val ch = b.toChar()
            if (b in 0x20..0x7E || b == 0x0D || b == 0x0A || b == 0x09) {
                sb.append(if (ch == '\r') '\n' else ch)
            } else {
                flushDocRun(sb, out)
            }
            i++
        }
        flushDocRun(sb, out)
        return out
    }

    private fun isDocReadableChar(ch: Char): Boolean {
        val code = ch.code
        return code in 0x20..0x7E ||
            code == 0x0A || code == 0x0D || code == 0x09 ||
            code in 0x2010..0x2027 || // smart quotes / dashes / ellipsis
            code in 0x4E00..0x9FFF || // CJK
            code in 0x3000..0x303F || // CJK punctuation
            code in 0x0400..0x04FF    // Cyrillic
    }

    private fun flushDocRun(sb: StringBuilder, out: MutableList<String>) {
        if (sb.length >= 24) {
            val raw = sb.toString()
            for (line in raw.split('\n')) {
                val clean = line.trim()
                if (clean.length >= 16 &&
                    !clean.startsWith("Root Entry") &&
                    !clean.startsWith("WordDocument") &&
                    !clean.startsWith("Normal") &&
                    !clean.startsWith("Times New Roman") &&
                    !clean.startsWith("Calibri") &&
                    !clean.startsWith("Cambria") &&
                    clean.count { it.isLetterOrDigit() } * 2 >= clean.length
                ) {
                    out.add(clean)
                }
            }
        }
        sb.setLength(0)
    }

    /** 按扩展名分发；不支持的类型返回空文档（调用方呈现不支持态）。 */
    fun parse(ext: String, bytes: ByteArray): ParsedDocument = when (ext.lowercase(Locale.ROOT)) {
        "txt" -> {
            val paras = textToParagraphs(decodeText(bytes))
            ParsedDocument(paras, blocks = paras.map { DocumentBlock.Paragraph(it) })
        }
        "md", "markdown" -> parseMarkdown(decodeText(bytes))
        "html", "htm" -> parseHtmlDocument(decodeText(bytes))
        "rtf" -> parseRtf(bytes)
        "doc" -> parseLegacyDoc(bytes)
        "docx" -> parseDocx(bytes)
        "odt" -> parseOdt(bytes)
        "epub" -> parseEpub(bytes)
        "fb2" -> parseFb2(bytes)
        else -> ParsedDocument(emptyList())
    }
}

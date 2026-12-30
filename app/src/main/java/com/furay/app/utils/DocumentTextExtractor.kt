package com.furay.app.utils

import android.util.Base64
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * 文档类作品（FA 文档/story 类型：txt/md/html/docx/odt/rtf/epub/fb2）的纯 JVM/轻量解析器，
 * 供自研文档查看器取严格保序的图文块（标题、段落、内嵌/远程图片）与纯文本段落。
 * 零外部重型依赖：docx/odt/epub 走 zip+xml（jsoup），fb2/html 走 jsoup，rtf 走控制词状态机，
 * txt/md 直解码。
 */
object DocumentTextExtractor {

    /** 文档内保序内容块：支持标题、正文段落与内嵌/远程图片混排。 */
    sealed class DocumentBlock {
        data class Heading(val text: String, val level: Int = 1) : DocumentBlock()
        data class Paragraph(val text: String) : DocumentBlock()
        data class Image(
            val bytes: ByteArray = ByteArray(0),
            val caption: String = "",
            val url: String = ""
        ) : DocumentBlock() {
            val hasContent: Boolean get() = bytes.isNotEmpty() || url.isNotBlank()
        }
    }

    /** 解析产物：段落列表（兼容旧调用方/翻译链路）+ 内嵌媒体图 + 严格保序图文块。 */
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
    private val MD_IMAGE_RE = Regex("""!\[([^\]]*)]\(([^)\s]+)(?:\s+"[^"]*")?\)""")
    private val HTML_BLOCK_TAGS = setOf(
        "p", "div", "section", "article", "main", "aside", "header", "footer", "nav",
        "h1", "h2", "h3", "h4", "h5", "h6", "blockquote", "pre", "ul", "ol", "li",
        "figure", "figcaption", "table", "thead", "tbody", "tfoot", "tr", "td", "th", "hr"
    )

    fun isSupported(ext: String): Boolean = ext.lowercase(Locale.ROOT) in SUPPORTED_EXTS

    /** FA 文本多为 UTF-8；本地中文小说常见 GB18030/GBK/UTF-16，老上传可能是 cp1252。 */
    fun decodeText(bytes: ByteArray): String {
        if (bytes.size >= 2) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            if (b0 == 0xFF && b1 == 0xFE) {
                return String(bytes, Charsets.UTF_16LE).removePrefix("\uFEFF")
            }
            if (b0 == 0xFE && b1 == 0xFF) {
                return String(bytes, Charsets.UTF_16BE).removePrefix("\uFEFF")
            }
        }
        try {
            return Charsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(bytes)).toString()
                .removePrefix("\uFEFF")
        } catch (_: Exception) {
            // Try GB18030 for local Chinese TXT books before falling back to windows-1252
            val gbDecoded = runCatching {
                java.nio.charset.Charset.forName("GB18030").newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                    .decode(java.nio.ByteBuffer.wrap(bytes)).toString()
                    .removePrefix("\uFEFF")
            }.getOrNull()
            if (gbDecoded != null && gbDecoded.any { it.code in 0x4E00..0x9FFF }) {
                return gbDecoded
            }
            return String(bytes, java.nio.charset.Charset.forName("windows-1252")).removePrefix("\uFEFF")
        }
    }

    /** 纯文本 → 段落（优先空行分隔；无空行的单换行长文按行切分段落；归一化 CRLF）。 */
    fun textToParagraphs(text: String): List<String> {
        val normalized = text.replace("\r\n", "\n").replace("\r", "\n")
        val byBlankLine = normalized
            .split(Regex("\n{2,}"))
            .map { it.trim('\n', ' ') }
            .filter { it.isNotBlank() }
        if (byBlankLine.size > 1) return byBlankLine
        val single = byBlankLine.firstOrNull() ?: return emptyList()
        if (!single.contains('\n')) return byBlankLine
        val lines = single.split('\n').map { it.trim('\n', ' ') }.filter { it.isNotBlank() }
        // Only auto-split single-newline text into paragraphs when it looks like a single-spaced
        // book/novel (e.g. >= 3 lines with CJK/indented paragraphs or long multi-sentence lines),
        // keeping short markdown snippets intact.
        val looksLikeSingleNewlineProse = lines.size >= 3 && (
            lines.any { it.startsWith('\u3000') } ||
                lines.count { it.length >= 24 } >= 2 ||
                lines.size >= 6
            ) && !single.contains("![")
        return if (looksLikeSingleNewlineProse) lines else byBlankLine
    }

    /**
     * Markdown 轻量解析：识别标题行（#..####）、内嵌/远程图片（`![alt](url)` 或 `data:image/...;base64,...`）
     * 与正文段落，保证图片落在原文准确位置。
     */
    private fun parseMarkdown(text: String): ParsedDocument {
        val blocks = ArrayList<DocumentBlock>()
        val paragraphs = ArrayList<String>()
        val media = ArrayList<ByteArray>()
        val rawBlocks = textToParagraphs(text)
        val headingRe = Regex("^(#{1,4})\\s+(.+)$")

        fun emitInlineMarkdown(chunk: String) {
            val matches = MD_IMAGE_RE.findAll(chunk).toList()
            if (matches.isEmpty()) {
                val clean = chunk.trim()
                if (clean.isNotEmpty()) {
                    blocks.add(DocumentBlock.Paragraph(clean))
                    paragraphs.add(clean)
                }
                return
            }
            var cursor = 0
            for (m in matches) {
                if (m.range.first > cursor) {
                    val before = chunk.substring(cursor, m.range.first).trim()
                    if (before.isNotEmpty()) {
                        blocks.add(DocumentBlock.Paragraph(before))
                        paragraphs.add(before)
                    }
                }
                val alt = m.groupValues[1].trim()
                val rawUrl = m.groupValues[2].trim().trim('<', '>')
                emitResolvedImage(rawUrl, alt, null, blocks, media)
                cursor = m.range.last + 1
            }
            if (cursor < chunk.length) {
                val after = chunk.substring(cursor).trim()
                if (after.isNotEmpty()) {
                    blocks.add(DocumentBlock.Paragraph(after))
                    paragraphs.add(after)
                }
            }
        }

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
            emitInlineMarkdown(chunk)
        }
        return ParsedDocument(paragraphs = paragraphs, media = media, blocks = blocks)
    }

    /**
     * 作品描述（FA 详情页的 HTML）→ 段落列表（保持旧 API 兼容）。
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

    /** 公开 HTML 富文本解析入口（例如作品描述故事模式，保留内嵌远程图与图文顺序）。 */
    fun parseHtml(html: String): ParsedDocument = parseHtmlDocument(html)

    private fun normalizeRemoteImageUrl(src: String): String? {
        val trimmed = src.trim()
        return when {
            trimmed.startsWith("https://", ignoreCase = true) ||
                trimmed.startsWith("http://", ignoreCase = true) -> trimmed
            trimmed.startsWith("//") -> "https:$trimmed"
            else -> null
        }
    }

    private fun emitResolvedImage(
        src: String,
        alt: String,
        imageResolver: ((String) -> ByteArray?)?,
        blocks: MutableList<DocumentBlock>,
        media: MutableList<ByteArray>
    ) {
        val trimmed = src.trim()
        if (trimmed.isBlank()) return
        if (trimmed.startsWith("data:image/", ignoreCase = true) && trimmed.contains("base64,", ignoreCase = true)) {
            val b64 = trimmed.substringAfter("base64,").trim()
            val bytes = runCatching { decodeBase64Flexible(b64) }.getOrNull()
            if (bytes != null && bytes.isNotEmpty()) {
                blocks.add(DocumentBlock.Image(bytes = bytes, caption = alt.trim()))
                media.add(bytes)
            }
            return
        }
        val localBytes = imageResolver?.invoke(trimmed)
        if (localBytes != null && localBytes.isNotEmpty()) {
            blocks.add(DocumentBlock.Image(bytes = localBytes, caption = alt.trim()))
            media.add(localBytes)
            return
        }
        val remoteUrl = normalizeRemoteImageUrl(trimmed)
        if (remoteUrl != null) {
            blocks.add(DocumentBlock.Image(caption = alt.trim(), url = remoteUrl))
        }
    }

    /**
     * HTML/XHTML 文档严格保序解析：
     * - 逐节点遍历 [Node]（混排 [TextNode] 与子 [Element]），遇到 `<img>` / `<svg><image>` 时先刷出前置文本，
     *   再输出图片，再继续收集后置文本，彻底消除图片跑到段落上方或混排文字丢失的问题；
     * - 识别 `<figure><figcaption>` 将图注绑定为图片 caption 而不重复出段；
     * - 同时支持 base64 data URI、EPUB 相对路径资源与远程 `http(s)://` / `//` 图片链接。
     */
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
            emitResolvedImage(src, alt, imageResolver, blocks, media)
        }

        fun normalizeInlineText(raw: String): String {
            val unescaped = Parser.unescapeEntities(raw, false)
            return unescaped.lines()
                .joinToString("\n") { line -> line.replace(Regex("[ \\t\\u00A0]+"), " ").trim() }
                .replace(Regex("\n{3,}"), "\n\n")
                .trim()
        }

        fun flushInlineBuffer(buf: StringBuilder) {
            val txt = normalizeInlineText(buf.toString())
            buf.setLength(0)
            if (txt.isNotEmpty()) {
                blocks.add(DocumentBlock.Paragraph(txt))
                paragraphs.add(txt)
            }
        }

        fun emitFigure(figEl: Element) {
            val captionText = figEl.select("figcaption").joinToString(" ") {
                Parser.unescapeEntities(it.text(), false).trim()
            }.trim()
            val imgs = figEl.select("img")
            val svgImgs = figEl.select("image")
            if (imgs.isEmpty() && svgImgs.isEmpty()) {
                // Non-image figure: walk children normally
                for (child in figEl.childNodes()) {
                    if (child is Element && child.normalName() != "figcaption") {
                        val txt = normalizeInlineText(child.wholeText())
                        if (txt.isNotEmpty()) {
                            blocks.add(DocumentBlock.Paragraph(txt))
                            paragraphs.add(txt)
                        }
                    }
                }
                if (captionText.isNotEmpty()) {
                    blocks.add(DocumentBlock.Paragraph(captionText))
                    paragraphs.add(captionText)
                }
                return
            }
            imgs.forEachIndexed { idx, img ->
                val alt = if (idx == imgs.lastIndex && captionText.isNotEmpty()) {
                    captionText
                } else {
                    img.attr("alt").trim()
                }
                emitImage(img.attr("src").trim(), alt)
            }
            svgImgs.forEachIndexed { idx, svgImg ->
                val href = svgImg.attr("xlink:href").ifBlank { svgImg.attr("href") }.trim()
                val alt = if (imgs.isEmpty() && idx == svgImgs.lastIndex) captionText else ""
                emitImage(href, alt)
            }
        }

        fun walkInlineNodes(nodes: List<Node>, inlineBuf: StringBuilder) {
            for (node in nodes) {
                when (node) {
                    is TextNode -> inlineBuf.append(node.wholeText)
                    is Element -> {
                        val tag = node.normalName()
                        when (tag) {
                            "br" -> inlineBuf.append('\n')
                            "img" -> {
                                flushInlineBuffer(inlineBuf)
                                emitImage(node.attr("src").trim(), node.attr("alt"))
                            }
                            "image" -> {
                                flushInlineBuffer(inlineBuf)
                                val href = node.attr("xlink:href").ifBlank { node.attr("href") }.trim()
                                emitImage(href, "")
                            }
                            "svg" -> {
                                val svgImgs = node.select("image")
                                if (svgImgs.isNotEmpty()) {
                                    flushInlineBuffer(inlineBuf)
                                    svgImgs.forEach { svgImg ->
                                        val href = svgImg.attr("xlink:href").ifBlank { svgImg.attr("href") }.trim()
                                        emitImage(href, "")
                                    }
                                }
                            }
                            "figure" -> {
                                flushInlineBuffer(inlineBuf)
                                emitFigure(node)
                            }
                            "h1", "h2", "h3", "h4", "h5", "h6" -> {
                                flushInlineBuffer(inlineBuf)
                                val txt = normalizeInlineText(node.wholeText())
                                if (txt.isNotEmpty()) {
                                    blocks.add(DocumentBlock.Heading(txt, tag.drop(1).toIntOrNull() ?: 2))
                                    paragraphs.add(txt)
                                }
                                node.select("img").forEach { img -> emitImage(img.attr("src").trim(), img.attr("alt")) }
                            }
                            "pre" -> {
                                flushInlineBuffer(inlineBuf)
                                val txt = Parser.unescapeEntities(node.wholeText(), false).trim('\n', '\r')
                                if (txt.isNotBlank()) {
                                    blocks.add(DocumentBlock.Paragraph(txt))
                                    paragraphs.add(txt)
                                }
                            }
                            "hr" -> flushInlineBuffer(inlineBuf)
                            else -> {
                                if (tag in HTML_BLOCK_TAGS) {
                                    flushInlineBuffer(inlineBuf)
                                    val childBuf = StringBuilder()
                                    walkInlineNodes(node.childNodes(), childBuf)
                                    flushInlineBuffer(childBuf)
                                } else {
                                    walkInlineNodes(node.childNodes(), inlineBuf)
                                }
                            }
                        }
                    }
                }
            }
        }

        val rootBuf = StringBuilder()
        walkInlineNodes(doc.body().childNodes(), rootBuf)
        flushInlineBuffer(rootBuf)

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

    /**
     * docx：按文档流 `w:r` / 子节点严格保序解析 `word/document.xml` 中的标题、段落与内嵌图片：
     * - 遇到 `<mc:AlternateContent>` 只走 `<mc:Choice>`（无 Choice 才回落 `<mc:Fallback>`），
     *   彻底避免 DrawingML `a:blip` 与旧版 VML `v:imagedata` 把同一张图输出两次；
     * - 同一段落内文字与图片严格按出现顺序切分，不再把段落后的插图提前到文字上方。
     */
    private fun parseDocx(bytes: ByteArray): ParsedDocument {
        val entries = readZipEntries(bytes)
        val relsMap = HashMap<String, String>()
        entries["word/_rels/document.xml.rels"]?.let { relBytes ->
            val relDoc = Jsoup.parse(String(relBytes, Charsets.UTF_8), "", Parser.xmlParser())
            for (rel in relDoc.getElementsByTag("Relationship")) {
                val id = rel.attr("Id")
                val target = rel.attr("Target").trim()
                if (id.isNotEmpty() && target.isNotEmpty()) {
                    val normalized = if (target.startsWith("/")) {
                        target.trimStart('/')
                    } else if (target.startsWith("word/")) {
                        target
                    } else {
                        resolveRelativePath("word", target)
                    }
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
            val body = doc.getElementsByTag("w:body").firstOrNull() ?: doc

            fun emitDocxImage(rId: String, caption: String) {
                val path = relsMap[rId] ?: return
                val ext = path.substringAfterLast('.', "").lowercase(Locale.ROOT)
                if (ext !in IMAGE_EXTS) return
                val imgBytes = entries[path] ?: return
                if (imgBytes.isEmpty()) return
                usedMediaPaths.add(path)
                orderedMedia.add(imgBytes)
                blocks.add(DocumentBlock.Image(bytes = imgBytes, caption = caption))
            }

            fun extractDocxCaption(drawingContainer: Element): String {
                val docPr = drawingContainer.getElementsByTag("wp:docPr").firstOrNull()
                    ?: drawingContainer.getElementsByTag("pic:cNvPr").firstOrNull()
                    ?: return ""
                val descr = docPr.attr("descr").trim()
                if (descr.isNotEmpty()) return descr
                val title = docPr.attr("title").trim()
                if (title.isNotEmpty()) return title
                return ""
            }

            fun processParagraph(p: Element) {
                val styleVal = p.children()
                    .firstOrNull { it.tagName() == "w:pPr" }
                    ?.getElementsByTag("w:pStyle")
                    ?.firstOrNull()
                    ?.attr("w:val")
                    .orEmpty()
                val isHeading = styleVal.startsWith("Heading", ignoreCase = true) ||
                    styleVal.equals("Title", ignoreCase = true)
                val headingLevel = (styleVal.filter { it.isDigit() }.toIntOrNull() ?: 1).coerceIn(1, 4)

                val textBuf = StringBuilder()
                var emittedHeading = false

                fun flushText() {
                    val text = textBuf.toString().trim()
                    textBuf.setLength(0)
                    if (text.isNotEmpty()) {
                        if (isHeading && !emittedHeading) {
                            blocks.add(DocumentBlock.Heading(text, headingLevel))
                            emittedHeading = true
                        } else {
                            blocks.add(DocumentBlock.Paragraph(text))
                        }
                        paragraphs.add(text)
                    }
                }

                fun walkNode(el: Element) {
                    when (el.tagName()) {
                        "w:pPr", "w:rPr", "w:bookmarkStart", "w:bookmarkEnd" -> return
                        "mc:AlternateContent" -> {
                            val choice = el.children().firstOrNull { it.tagName() == "mc:Choice" }
                            val fallback = el.children().firstOrNull { it.tagName() == "mc:Fallback" }
                            (choice ?: fallback)?.let { branch ->
                                branch.children().forEach { walkNode(it) }
                            }
                            return
                        }
                        "w:t" -> {
                            el.textNodes().forEach { n -> textBuf.append(n.wholeText) }
                            return
                        }
                        "w:br", "w:cr" -> {
                            textBuf.append('\n')
                            return
                        }
                        "w:tab" -> {
                            textBuf.append('\t')
                            return
                        }
                        "w:drawing" -> {
                            val blips = el.getElementsByTag("a:blip")
                                .mapNotNull { it.attr("r:embed").takeIf { id -> id.isNotEmpty() } }
                                .distinct()
                            if (blips.isNotEmpty()) {
                                flushText()
                                val cap = extractDocxCaption(el)
                                blips.forEachIndexed { idx, rId ->
                                    emitDocxImage(rId, if (idx == 0) cap else "")
                                }
                            }
                            // Preserve any nested textbox paragraphs after the drawing
                            el.getElementsByTag("w:txbxContent").forEach { txbx ->
                                txbx.children().filter { it.tagName() == "w:p" }.forEach { processParagraph(it) }
                            }
                            return
                        }
                        "w:pict" -> {
                            val vmlIds = el.getElementsByTag("v:imagedata")
                                .mapNotNull { it.attr("r:id").takeIf { id -> id.isNotEmpty() } }
                                .distinct()
                            if (vmlIds.isNotEmpty()) {
                                flushText()
                                vmlIds.forEach { emitDocxImage(it, "") }
                            }
                            return
                        }
                        "a:blip" -> {
                            val rId = el.attr("r:embed")
                            if (rId.isNotEmpty()) {
                                flushText()
                                emitDocxImage(rId, "")
                            }
                            return
                        }
                        "v:imagedata" -> {
                            val rId = el.attr("r:id")
                            if (rId.isNotEmpty()) {
                                flushText()
                                emitDocxImage(rId, "")
                            }
                            return
                        }
                    }
                    for (child in el.children()) {
                        walkNode(child)
                    }
                }

                for (child in p.children()) {
                    walkNode(child)
                }
                flushText()
            }

            fun walkBody(container: Element) {
                for (child in container.children()) {
                    when (child.tagName()) {
                        "w:p" -> processParagraph(child)
                        "w:tbl" -> {
                            for (row in child.children().filter { it.tagName() == "w:tr" }) {
                                for (cell in row.children().filter { it.tagName() == "w:tc" }) {
                                    walkBody(cell)
                                }
                            }
                        }
                        "w:sdt" -> {
                            child.children()
                                .firstOrNull { it.tagName() == "w:sdtContent" }
                                ?.let { walkBody(it) }
                        }
                    }
                }
            }

            walkBody(body)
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

    /**
     * odt：按节点流严格保序解析 `content.xml` 中的 `text:h` / `text:p` 与内嵌 `draw:frame`/`draw:image`，
     * 避免段落内插图跑到段落之后或图框内标题重复。
     */
    private fun parseOdt(bytes: ByteArray): ParsedDocument {
        val entries = readZipEntries(bytes)
        val xml = entries["content.xml"]?.let { String(it, Charsets.UTF_8) }
        val blocks = ArrayList<DocumentBlock>()
        val paragraphs = ArrayList<String>()
        val orderedMedia = ArrayList<ByteArray>()
        val usedPaths = HashSet<String>()

        if (xml != null) {
            val doc = Jsoup.parse(xml, "", Parser.xmlParser())
            val body = doc.getElementsByTag("office:text").firstOrNull()
                ?: doc.getElementsByTag("office:body").firstOrNull()
                ?: doc

            fun emitOdtImage(el: Element, caption: String) {
                val href = el.attr("xlink:href").trimStart('/')
                val ext = href.substringAfterLast('.', "").lowercase(Locale.ROOT)
                val imgBytes = entries[href]
                if (ext in IMAGE_EXTS && imgBytes != null && imgBytes.isNotEmpty() && usedPaths.add(href)) {
                    orderedMedia.add(imgBytes)
                    blocks.add(DocumentBlock.Image(bytes = imgBytes, caption = caption))
                }
            }

            fun processOdtTextBlock(el: Element, isHeading: Boolean, level: Int) {
                val buf = StringBuilder()
                var headingEmitted = false

                fun flushText() {
                    val txt = buf.toString().trim()
                    buf.setLength(0)
                    if (txt.isNotEmpty()) {
                        if (isHeading && !headingEmitted) {
                            blocks.add(DocumentBlock.Heading(txt, level))
                            headingEmitted = true
                        } else {
                            blocks.add(DocumentBlock.Paragraph(txt))
                        }
                        paragraphs.add(txt)
                    }
                }

                fun walkInline(nodes: List<Node>) {
                    for (node in nodes) {
                        when (node) {
                            is TextNode -> buf.append(node.wholeText)
                            is Element -> when (node.tagName()) {
                                "text:s" -> {
                                    val count = node.attr("text:c").toIntOrNull()?.coerceIn(1, 32) ?: 1
                                    repeat(count) { buf.append(' ') }
                                }
                                "text:tab" -> buf.append('\t')
                                "text:line-break" -> buf.append('\n')
                                "draw:frame" -> {
                                    val imgs = node.getElementsByTag("draw:image")
                                    if (imgs.isNotEmpty()) {
                                        flushText()
                                        val cap = node.getElementsByTag("svg:title").firstOrNull()?.text()?.trim()
                                            ?.ifEmpty { null }
                                            ?: node.getElementsByTag("svg:desc").firstOrNull()?.text()?.trim().orEmpty()
                                        imgs.forEachIndexed { idx, img ->
                                            emitOdtImage(img, if (idx == 0) cap else "")
                                        }
                                    }
                                }
                                "draw:image" -> {
                                    flushText()
                                    emitOdtImage(node, "")
                                }
                                else -> walkInline(node.childNodes())
                            }
                        }
                    }
                }

                walkInline(el.childNodes())
                flushText()
            }

            fun walkOdtContainer(container: Element) {
                for (child in container.children()) {
                    when (child.tagName()) {
                        "text:h" -> {
                            val lvl = child.attr("text:outline-level").toIntOrNull()?.coerceIn(1, 4) ?: 1
                            processOdtTextBlock(child, isHeading = true, level = lvl)
                        }
                        "text:p" -> processOdtTextBlock(child, isHeading = false, level = 0)
                        "draw:frame" -> {
                            val imgs = child.getElementsByTag("draw:image")
                            val cap = child.getElementsByTag("svg:title").firstOrNull()?.text()?.trim()
                                ?.ifEmpty { null }
                                ?: child.getElementsByTag("svg:desc").firstOrNull()?.text()?.trim().orEmpty()
                            imgs.forEachIndexed { idx, img -> emitOdtImage(img, if (idx == 0) cap else "") }
                        }
                        "draw:image" -> emitOdtImage(child, "")
                        else -> walkOdtContainer(child)
                    }
                }
            }

            walkOdtContainer(body)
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
                val cleanRel = relSrc.substringBefore('#').substringBefore('?')
                val resolved = resolveRelativePath(chDir, cleanRel)
                entries[resolved] ?: entries.entries.firstOrNull {
                    it.key.endsWith("/${cleanRel.substringAfterLast('/')}", ignoreCase = true)
                }?.value
            }
            allBlocks.addAll(parsed.blocks)
            allParagraphs.addAll(parsed.paragraphs)
            allMedia.addAll(parsed.media)
        }

        return ParsedDocument(paragraphs = allParagraphs, media = allMedia, blocks = allBlocks)
    }

    /** FictionBook 2.0 (.fb2) 严格保序解析：封面、正文段落、章节标题与 `<binary>` 内嵌图。 */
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

        fun emitFb2Image(el: Element) {
            val ref = el.attr("l:href").ifBlank { el.attr("xlink:href") }.trimStart('#')
            binaries[ref]?.let { img ->
                blocks.add(DocumentBlock.Image(bytes = img, caption = el.attr("title").trim()))
                media.add(img)
            }
        }

        // Coverpage image (if declared in <description>)
        doc.getElementsByTag("coverpage").firstOrNull()
            ?.getElementsByTag("image")
            ?.forEach { emitFb2Image(it) }

        fun processFb2Paragraph(pEl: Element) {
            val buf = StringBuilder()
            fun flush() {
                val t = buf.toString().trim()
                buf.setLength(0)
                if (t.isNotEmpty()) {
                    blocks.add(DocumentBlock.Paragraph(t))
                    paragraphs.add(t)
                }
            }
            fun walk(nodes: List<Node>) {
                for (n in nodes) {
                    when (n) {
                        is TextNode -> buf.append(n.wholeText)
                        is Element -> if (n.tagName().equals("image", ignoreCase = true)) {
                            flush()
                            emitFb2Image(n)
                        } else {
                            walk(n.childNodes())
                        }
                    }
                }
            }
            walk(pEl.childNodes())
            flush()
        }

        fun walkFb2(el: Element) {
            for (child in el.children()) {
                when (child.tagName().lowercase(Locale.ROOT)) {
                    "title" -> {
                        val t = child.text().trim()
                        if (t.isNotEmpty()) {
                            blocks.add(DocumentBlock.Heading(t, 1))
                            paragraphs.add(t)
                        }
                    }
                    "subtitle" -> {
                        val t = child.text().trim()
                        if (t.isNotEmpty()) {
                            blocks.add(DocumentBlock.Heading(t, 2))
                            paragraphs.add(t)
                        }
                    }
                    "p", "v" -> processFb2Paragraph(child)
                    "image" -> emitFb2Image(child)
                    else -> walkFb2(child)
                }
            }
        }

        val body = doc.getElementsByTag("body").firstOrNull() ?: doc
        walkFb2(body)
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

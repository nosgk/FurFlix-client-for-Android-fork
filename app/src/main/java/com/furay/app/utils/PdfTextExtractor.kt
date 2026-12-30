package com.furay.app.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.PointF
import androidx.core.graphics.scale
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.contentstream.PDFGraphicsStreamEngine
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImage
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Arrays

/**
 * PDF 文本层与内嵌插图抽取（文档查看器"复制/翻译/图文混排翻页阅读 PDF"的底座）。
 *
 * 走 PdfBox-Android（Apache PDFBox 的 Android 移植）：
 * - 通过 [PDFGraphicsStreamEngine] 追踪每张插图在页面上的真实绘制 CTM 纵向坐标（Y 轴），
 *   与 [PDFTextStripper] 捕获的每行文字 `yDirAdj` 纵向坐标在统一顶向下坐标系下精确交错排序，
 *   让插图严格出现在原 PDF 中应有的图文位置（不再统一堆在页首）；
 * - 按图像指纹去重，防止重复页眉/页脚装饰图在每页反复出现；
 * - 若特殊 PDF 未通过图形流命中插图，自动兜底遍历 [PDResources] XObject；
 * - 扫描件/纯图 PDF：文本为空但图片非空时同样能直接展示图片。
 */
object PdfTextExtractor {

    /** 单页内按真实版面顺序定位好的元素（文本行或图片）。 */
    internal data class PositionedLine(
        val text: String,
        val topY: Float,
        val bottomY: Float,
        val lineHeight: Float
    )

    internal data class PositionedImage(
        val bytes: ByteArray,
        val topY: Float,
        val bottomY: Float
    )

    /** 单页抽取结果：文本 + 内嵌图片字节列表 + 按页面纵向坐标保序混排好的图文块。 */
    data class PdfPageData(
        val pageIndex: Int,
        val text: String,
        val images: List<ByteArray> = emptyList(),
        val blocks: List<DocumentTextExtractor.DocumentBlock> = emptyList()
    )

    /** 逐页抽取结果：页序号（0 基）→ 该页文本与图片；[pages] 供旧调用方兼容。 */
    data class PdfText(
        val pages: List<String>,
        val pageCount: Int,
        val richPages: List<PdfPageData> = emptyList()
    ) {
        val isEmpty: Boolean get() = pages.all { it.isBlank() } && richPages.all { it.images.isEmpty() }
        val hasText: Boolean get() = pages.any { it.isNotBlank() }
        val hasImages: Boolean get() = richPages.any { it.images.isNotEmpty() }
    }

    private const val MAX_IMAGES_TOTAL = 60
    private const val MAX_IMAGE_DIM = 1440
    private const val MIN_IMAGE_DIM = 48
    private const val MAX_FORM_DEPTH = 4

    private val mutex = Mutex()
    private var initialized = false

    /** 幂等初始化；应在首次解析前调用（Application 或查看器进入时均可）。 */
    fun init(context: Context) {
        if (initialized) return
        try {
            PDFBoxResourceLoader.init(context.applicationContext)
            initialized = true
        } catch (e: Exception) {
            android.util.Log.w("PdfTextExtractor", "PDFBox init failed: ${e.message}")
        }
    }

    /**
     * 抽取全文与内嵌图片，按页及页内真实版面位置切分。返回 null = 打不开（加密/损坏/非 PDF）。
     * 解析在 IO 线程且串行——PdfBox 的文档对象不可并发共享。
     */
    suspend fun extract(context: Context, file: File): PdfText? = withContext(Dispatchers.IO) {
        init(context)
        mutex.withLock {
            extractWithLoader { PDDocument.load(file) }
        }
    }

    /** 从 SAF `content://` URI 抽取 PDF 文本与插图（供本地链接文件夹中的 PDF 直接阅读）。 */
    suspend fun extractFromUri(context: Context, uri: android.net.Uri): PdfText? = withContext(Dispatchers.IO) {
        init(context)
        mutex.withLock {
            val stream = runCatching {
                context.applicationContext.contentResolver.openInputStream(uri)
            }.getOrNull() ?: return@withLock null
            stream.use { input ->
                extractWithLoader { PDDocument.load(input) }
            }
        }
    }

    private fun extractWithLoader(loadDoc: () -> PDDocument): PdfText? {
            var doc: PDDocument? = null
            return try {
                doc = loadDoc()
                val pageCount = doc.numberOfPages
                val pages = ArrayList<String>(pageCount)
                val richPages = ArrayList<PdfPageData>(pageCount)
                val seenImageFingerprints = HashSet<Long>()
                var totalImages = 0

                fun encodeUniqueImage(pdImage: PDImage): ByteArray? {
                    if (totalImages >= MAX_IMAGES_TOTAL) return null
                    if (pdImage.width < MIN_IMAGE_DIM || pdImage.height < MIN_IMAGE_DIM) return null
                    val bmp = runCatching { pdImage.image }.getOrNull() ?: return null
                    val scaled = downscaleIfNeeded(bmp)
                    val baos = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, 86, baos)
                    if (scaled !== bmp) scaled.recycle()
                    bmp.recycle()
                    val bytes = baos.toByteArray()
                    if (bytes.isEmpty()) return null
                    val fp = (bytes.size.toLong() shl 32) xor
                        (Arrays.hashCode(bytes).toLong() and 0xFFFFFFFFL)
                    if (!seenImageFingerprints.add(fp)) return null
                    totalImages++
                    return bytes
                }

                fun collectFallbackResourceImages(
                    resources: PDResources?,
                    depth: Int,
                    out: MutableList<ByteArray>
                ) {
                    if (resources == null || depth > MAX_FORM_DEPTH || totalImages >= MAX_IMAGES_TOTAL) return
                    for (name in resources.xObjectNames) {
                        if (totalImages >= MAX_IMAGES_TOTAL) break
                        try {
                            when (val xobj = resources.getXObject(name)) {
                                is PDImageXObject -> encodeUniqueImage(xobj)?.let(out::add)
                                is PDFormXObject -> collectFallbackResourceImages(xobj.resources, depth + 1, out)
                            }
                        } catch (e: Exception) {
                            android.util.Log.w("PdfTextExtractor", "Skip XObject $name: ${e.message}")
                        }
                    }
                }

                for (i in 0 until pageCount) {
                    val page = doc.getPage(i)

                    // 1. 逐行抽取该页文字及其顶部/底部 Y 坐标（top-down，与 PDFBox yDirAdj 一致）
                    val positionedLines = ArrayList<PositionedLine>()
                    val pageText = runCatching {
                        val lineStripper = PositionedLineStripper(positionedLines).apply {
                            sortByPosition = true
                            startPage = i + 1
                            endPage = i + 1
                        }
                        lineStripper.getText(doc).trim()
                    }.getOrDefault("")
                    pages.add(pageText)

                    // 2. 通过内容流引擎抽取该页插图及其真实绘制 Y 坐标
                    val positionedImages = ArrayList<PositionedImage>()
                    try {
                        val imgEngine = PositionedImageStreamEngine(
                            page = page,
                            onImageLocated = { pdImg, topY, bottomY ->
                                encodeUniqueImage(pdImg)?.let { bytes ->
                                    positionedImages.add(PositionedImage(bytes, topY, bottomY))
                                }
                            }
                        )
                        imgEngine.processPage(page)
                    } catch (e: Exception) {
                        android.util.Log.w("PdfTextExtractor", "Page $i stream image extraction fallback: ${e.message}")
                    }

                    // 3. 兜底：若页面资源中仍有未被内容流命中的独立 XObject 插图，补入该页末尾
                    val fallbackImages = ArrayList<ByteArray>()
                    collectFallbackResourceImages(page.resources, 0, fallbackImages)
                    val pageHeight = (page.cropBox ?: page.mediaBox)?.height ?: 800f
                    fallbackImages.forEach { fbBytes ->
                        positionedImages.add(
                            PositionedImage(
                                bytes = fbBytes,
                                topY = pageHeight + 1f,
                                bottomY = pageHeight + 2f
                            )
                        )
                    }

                    val orderedBlocks = mergePageLinesAndImages(
                        lines = positionedLines,
                        fallbackPageText = pageText,
                        images = positionedImages
                    )
                    val allPageImages = positionedImages.map { it.bytes }
                    richPages.add(
                        PdfPageData(
                            pageIndex = i,
                            text = pageText,
                            images = allPageImages,
                            blocks = orderedBlocks
                        )
                    )
                }
                PdfText(pages = pages, pageCount = pageCount, richPages = richPages)
            } catch (e: Exception) {
                android.util.Log.w("PdfTextExtractor", "PDF parse failed: ${e.message}")
                null
            } finally {
                try {
                    doc?.close()
                } catch (e: Exception) {
                    android.util.Log.w("PdfTextExtractor", "PDF close warning: ${e.message}")
                }
            }
    }

    /**
     * 将单页的定位文本行与定位插图在统一顶向下 Y 坐标系中合并为严格保序的 [DocumentTextExtractor.DocumentBlock]：
     * - 相邻文本行按纵向行距自动聚合成段落；
     * - 当某张插图的垂直位置落在两行文字之间时，强制切段并将插图精准插入到两段之间；
     * - 若某页无定位文本行（如纯图页或 stripper 未产出位置），安全回落到文本/图片列表。
     */
    internal fun mergePageLinesAndImages(
        lines: List<PositionedLine>,
        fallbackPageText: String,
        images: List<PositionedImage>
    ): List<DocumentTextExtractor.DocumentBlock> {
        val sortedImages = images.sortedBy { it.topY }
        if (lines.isEmpty()) {
            val out = ArrayList<DocumentTextExtractor.DocumentBlock>()
            if (fallbackPageText.isNotBlank()) {
                splitFallbackParagraphs(fallbackPageText).forEach {
                    out.add(DocumentTextExtractor.DocumentBlock.Paragraph(it))
                }
            }
            sortedImages.forEach { out.add(DocumentTextExtractor.DocumentBlock.Image(it.bytes)) }
            return out
        }

        // 先按垂直位置把相邻文本行切分为定位段落（若中间夹有图片或大行距则分段）
        val out = ArrayList<DocumentTextExtractor.DocumentBlock>()
        val paraBuf = StringBuilder()
        var imgCursor = 0
        var prevLine: PositionedLine? = null

        fun flushParagraph() {
            val txt = paraBuf.toString().trim()
            paraBuf.setLength(0)
            if (txt.isNotEmpty()) {
                out.add(DocumentTextExtractor.DocumentBlock.Paragraph(txt))
            }
        }

        for (line in lines) {
            // 先输出位于当前行上方（或中点在当前行顶部之上）的所有图片
            while (imgCursor < sortedImages.size) {
                val img = sortedImages[imgCursor]
                val imgMidY = (img.topY + img.bottomY) * 0.5f
                if (img.topY <= line.topY + 2f && imgMidY <= line.bottomY) {
                    flushParagraph()
                    out.add(DocumentTextExtractor.DocumentBlock.Image(img.bytes))
                    imgCursor++
                    prevLine = null
                } else {
                    break
                }
            }

            val prev = prevLine
            if (prev != null) {
                val refHeight = maxOf(prev.lineHeight, line.lineHeight, 8f)
                val verticalGap = line.topY - prev.bottomY
                val baselineStep = line.bottomY - prev.bottomY
                val isNewParagraph = verticalGap > refHeight * 0.65f ||
                    baselineStep > refHeight * 1.85f ||
                    (prev.text.endsWith(".") || prev.text.endsWith("。") ||
                        prev.text.endsWith("!") || prev.text.endsWith("！") ||
                        prev.text.endsWith("?") || prev.text.endsWith("？") ||
                        prev.text.endsWith("\"") || prev.text.endsWith("”")) &&
                    verticalGap > refHeight * 0.35f
                if (isNewParagraph) {
                    flushParagraph()
                } else if (paraBuf.isNotEmpty()) {
                    val lastChar = paraBuf[paraBuf.lastIndex]
                    val nextChar = line.text.firstOrNull()
                    if (lastChar == '-' && nextChar != null && nextChar.isLetter()) {
                        paraBuf.deleteCharAt(paraBuf.lastIndex)
                    } else if (!lastChar.isWhitespace() && !isCjkChar(lastChar) && nextChar != null && !isCjkChar(nextChar)) {
                        paraBuf.append(' ')
                    }
                }
            }
            paraBuf.append(line.text)
            prevLine = line
        }
        flushParagraph()

        while (imgCursor < sortedImages.size) {
            out.add(DocumentTextExtractor.DocumentBlock.Image(sortedImages[imgCursor].bytes))
            imgCursor++
        }
        return out
    }

    private fun isCjkChar(c: Char): Boolean {
        val code = c.code
        return code in 0x4E00..0x9FFF || code in 0x3000..0x303F || code in 0xFF00..0xFFEF
    }

    private fun splitFallbackParagraphs(text: String): List<String> {
        val paras = text.split(Regex("\n{2,}"))
            .map { it.trim() }
            .filter { it.isNotBlank() }
        return if (paras.isEmpty()) listOf(text.trim()).filter { it.isNotBlank() } else paras
    }

    private class PositionedLineStripper(
        private val outLines: MutableList<PositionedLine>
    ) : PDFTextStripper() {
        override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {
            super.writeString(text, textPositions)
            val clean = text?.trim().orEmpty()
            if (clean.isEmpty() || textPositions.isNullOrEmpty()) return
            var minTop = Float.MAX_VALUE
            var maxBottom = Float.MIN_VALUE
            var maxH = 0f
            for (tp in textPositions) {
                val h = tp.heightDir.coerceAtLeast(tp.fontSizeInPt).coerceAtLeast(6f)
                val bottom = tp.yDirAdj
                val top = bottom - h
                if (top < minTop) minTop = top
                if (bottom > maxBottom) maxBottom = bottom
                if (h > maxH) maxH = h
            }
            if (minTop == Float.MAX_VALUE) return
            // Merge fragments that belong to the same visual horizontal line
            val last = outLines.lastOrNull()
            if (last != null && kotlin.math.abs(last.bottomY - maxBottom) <= maxOf(last.lineHeight, maxH) * 0.45f) {
                val sep = if (last.text.isNotEmpty() && !last.text.last().isWhitespace() &&
                    !isCjkChar(last.text.last()) && !isCjkChar(clean.first())
                ) " " else ""
                outLines[outLines.lastIndex] = last.copy(
                    text = last.text + sep + clean,
                    topY = minOf(last.topY, minTop),
                    bottomY = maxOf(last.bottomY, maxBottom),
                    lineHeight = maxOf(last.lineHeight, maxH)
                )
            } else {
                outLines.add(PositionedLine(clean, minTop, maxBottom, maxH))
            }
        }
    }

    private class PositionedImageStreamEngine(
        page: PDPage,
        private val onImageLocated: (PDImage, Float, Float) -> Unit
    ) : PDFGraphicsStreamEngine(page) {

        private val mediaBox = page.cropBox ?: page.mediaBox

        override fun drawImage(pdImage: PDImage) {
            val ctm = graphicsState.currentTransformationMatrix
            val p0 = ctm.transformPoint(0f, 0f)
            val p1 = ctm.transformPoint(1f, 0f)
            val p2 = ctm.transformPoint(0f, 1f)
            val p3 = ctm.transformPoint(1f, 1f)
            val maxPdfY = maxOf(p0.y, p1.y, p2.y, p3.y)
            val minPdfY = minOf(p0.y, p1.y, p2.y, p3.y)
            val upperY = mediaBox?.upperRightY ?: 800f
            val topY = (upperY - maxPdfY).coerceAtLeast(0f)
            val bottomY = (upperY - minPdfY).coerceAtLeast(topY + 1f)
            onImageLocated(pdImage, topY, bottomY)
        }

        override fun appendRectangle(p0: PointF?, p1: PointF?, p2: PointF?, p3: PointF?) = Unit
        override fun clip(windingRule: Path.FillType?) = Unit
        override fun moveTo(x: Float, y: Float) = Unit
        override fun lineTo(x: Float, y: Float) = Unit
        override fun curveTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) = Unit
        override fun getCurrentPoint(): PointF = PointF(0f, 0f)
        override fun closePath() = Unit
        override fun endPath() = Unit
        override fun strokePath() = Unit
        override fun fillPath(windingRule: Path.FillType?) = Unit
        override fun fillAndStrokePath(windingRule: Path.FillType?) = Unit
        override fun shadingFill(shadingName: COSName?) = Unit
    }

    private fun downscaleIfNeeded(src: Bitmap): Bitmap {
        val maxSide = maxOf(src.width, src.height)
        if (maxSide <= MAX_IMAGE_DIM) return src
        val ratio = MAX_IMAGE_DIM.toFloat() / maxSide.toFloat()
        val w = (src.width * ratio).toInt().coerceAtLeast(1)
        val h = (src.height * ratio).toInt().coerceAtLeast(1)
        return src.scale(w, h)
    }

    /** 把按页文本拼成可复制/可翻译的连续正文（页间空行分隔）。 */
    fun toPlainText(pages: List<String>): String =
        pages.filter { it.isNotBlank() }.joinToString("\n\n")

    /** 页文本 → 段落（长页内按空行再切一段，避免整页糊成一坨）。 */
    fun toParagraphs(pages: List<String>): List<String> =
        pages.flatMap { page -> splitFallbackParagraphs(page) }

    /** 将 PDF 富页面转换为严格按版面纵向坐标排布的有序图文块，供自研文档查看器翻页/滚动混排渲染。 */
    fun toDocumentBlocks(pdfText: PdfText): List<DocumentTextExtractor.DocumentBlock> {
        val blocks = ArrayList<DocumentTextExtractor.DocumentBlock>()
        for (page in pdfText.richPages) {
            if (page.blocks.isNotEmpty()) {
                blocks.addAll(page.blocks)
            } else {
                if (page.text.isNotBlank()) {
                    splitFallbackParagraphs(page.text).forEach {
                        blocks.add(DocumentTextExtractor.DocumentBlock.Paragraph(it))
                    }
                }
                for (img in page.images) {
                    blocks.add(DocumentTextExtractor.DocumentBlock.Image(img))
                }
            }
        }
        return blocks
    }
}

package com.furflix.app.utils

import android.content.Context
import android.graphics.Bitmap
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.text.PDFTextStripper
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
 * - 逐页抽取文字并递归遍历 [PDImageXObject] 与嵌套 [PDFormXObject] 插图（兼容 Word / InDesign /
 *   Google Docs 导出的带插图故事 PDF，如 FA #62808216）；
 * - 按图像指纹去重，防止重复页眉/页脚装饰图在每页反复出现；
 * - 扫描件/纯图 PDF：文本为空但图片非空时同样能直接展示图片。
 */
object PdfTextExtractor {

    /** 单页抽取结果：文本 + 内嵌图片字节列表。 */
    data class PdfPageData(
        val pageIndex: Int,
        val text: String,
        val images: List<ByteArray> = emptyList()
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
        runCatching {
            PDFBoxResourceLoader.init(context.applicationContext)
            initialized = true
        }
    }

    /**
     * 抽取全文与内嵌图片，按页切分。返回 null = 打不开（加密/损坏/非 PDF）。
     * 解析在 IO 线程且串行——PdfBox 的文档对象不可并发共享。
     */
    suspend fun extract(context: Context, file: File): PdfText? = withContext(Dispatchers.IO) {
        init(context)
        mutex.withLock {
            var doc: PDDocument? = null
            try {
                doc = PDDocument.load(file)
                val stripper = PDFTextStripper()
                val pageCount = doc.numberOfPages
                val pages = ArrayList<String>(pageCount)
                val richPages = ArrayList<PdfPageData>(pageCount)
                val seenImageFingerprints = HashSet<Long>()
                var totalImages = 0

                fun collectImages(resources: PDResources?, depth: Int, out: MutableList<ByteArray>) {
                    if (resources == null || depth > MAX_FORM_DEPTH || totalImages >= MAX_IMAGES_TOTAL) return
                    for (name in resources.xObjectNames) {
                        if (totalImages >= MAX_IMAGES_TOTAL) break
                        runCatching {
                            val xobj = resources.getXObject(name)
                            when (xobj) {
                                is PDImageXObject -> {
                                    if (xobj.width >= MIN_IMAGE_DIM && xobj.height >= MIN_IMAGE_DIM) {
                                        val bmp = xobj.image ?: return@runCatching
                                        val scaled = downscaleIfNeeded(bmp)
                                        val baos = ByteArrayOutputStream()
                                        scaled.compress(Bitmap.CompressFormat.JPEG, 86, baos)
                                        if (scaled !== bmp) scaled.recycle()
                                        bmp.recycle()
                                        val bytes = baos.toByteArray()
                                        if (bytes.isNotEmpty()) {
                                            val fp = (bytes.size.toLong() shl 32) xor
                                                (Arrays.hashCode(bytes).toLong() and 0xFFFFFFFFL)
                                            if (seenImageFingerprints.add(fp)) {
                                                out.add(bytes)
                                                totalImages++
                                            }
                                        }
                                    }
                                }
                                is PDFormXObject -> {
                                    collectImages(xobj.resources, depth + 1, out)
                                }
                            }
                        }
                    }
                }

                for (i in 0 until pageCount) {
                    stripper.startPage = i + 1
                    stripper.endPage = i + 1
                    val pageText = runCatching { stripper.getText(doc).trim() }.getOrDefault("")
                    pages.add(pageText)

                    val pageImages = ArrayList<ByteArray>()
                    collectImages(doc.getPage(i).resources, 0, pageImages)
                    richPages.add(PdfPageData(pageIndex = i, text = pageText, images = pageImages))
                }
                PdfText(pages = pages, pageCount = pageCount, richPages = richPages)
            } catch (e: Exception) {
                android.util.Log.w("PdfTextExtractor", "PDF parse failed: ${e.message}")
                null
            } finally {
                runCatching { doc?.close() }
            }
        }
    }

    private fun downscaleIfNeeded(src: Bitmap): Bitmap {
        val maxSide = maxOf(src.width, src.height)
        if (maxSide <= MAX_IMAGE_DIM) return src
        val ratio = MAX_IMAGE_DIM.toFloat() / maxSide.toFloat()
        val w = (src.width * ratio).toInt().coerceAtLeast(1)
        val h = (src.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, w, h, true)
    }

    /** 把按页文本拼成可复制/可翻译的连续正文（页间空行分隔）。 */
    fun toPlainText(pages: List<String>): String =
        pages.filter { it.isNotBlank() }.joinToString("\n\n")

    /** 页文本 → 段落（长页内按空行再切一段，避免整页糊成一坨）。 */
    fun toParagraphs(pages: List<String>): List<String> =
        pages.flatMap { page ->
            val parts = page.split(Regex("\n{2,}")).map { it.trim() }.filter { it.isNotBlank() }
            if (parts.isEmpty()) listOf(page.trim()).filter { it.isNotBlank() } else parts
        }

    /** 将 PDF 富页面转换为有序图文块，供自研文档查看器翻页/滚动混排渲染。 */
    fun toDocumentBlocks(pdfText: PdfText): List<DocumentTextExtractor.DocumentBlock> {
        val blocks = ArrayList<DocumentTextExtractor.DocumentBlock>()
        for (page in pdfText.richPages) {
            for (img in page.images) {
                blocks.add(DocumentTextExtractor.DocumentBlock.Image(img))
            }
            if (page.text.isNotBlank()) {
                val paras = page.text.split(Regex("\n{2,}"))
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                if (paras.isEmpty()) {
                    blocks.add(DocumentTextExtractor.DocumentBlock.Paragraph(page.text.trim()))
                } else {
                    paras.forEach { blocks.add(DocumentTextExtractor.DocumentBlock.Paragraph(it)) }
                }
            }
        }
        return blocks
    }
}

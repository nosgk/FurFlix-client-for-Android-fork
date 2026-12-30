package com.furay.app.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 文档解析器回归：docx/odt 用测试内构造的最小 zip 包（与 FA 存储的同构），
 * rtf 用典型控制词样本逐字节校验。
 */
class DocumentTextExtractorTest {

    private fun zipOf(entries: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun `docx paragraphs and media are extracted`() {
        val docXml = """
            <?xml version="1.0"?>
            <w:document xmlns:w="urn:x">
              <w:body>
                <w:p><w:r><w:t>First paragraph</w:t></w:r></w:p>
                <w:p><w:r><w:t>Second </w:t><w:t>line</w:t></w:r></w:p>
              </w:body>
            </w:document>
        """.trimIndent().toByteArray()
        val bytes = zipOf(
            mapOf(
                "word/document.xml" to docXml,
                "word/media/image1.png" to byteArrayOf(1, 2, 3),
                "word/media/image2.jpg" to byteArrayOf(4),
                "word/notes.txt" to "skip".toByteArray()
            )
        )
        val parsed = DocumentTextExtractor.parse("docx", bytes)
        assertEquals(listOf("First paragraph", "Second line"), parsed.paragraphs)
        assertEquals(2, parsed.media.size)
    }

    @Test
    fun `odt paragraphs are extracted`() {
        val contentXml = """
            <?xml version="1.0"?>
            <office:document-content xmlns:text="urn:x">
              <office:body><text:p>Hello</text:p><text:p>World</text:p></office:body>
            </office:document-content>
        """.trimIndent().toByteArray()
        val bytes = zipOf(
            mapOf(
                "content.xml" to contentXml,
                "Pictures/100000000000.png" to byteArrayOf(9)
            )
        )
        val parsed = DocumentTextExtractor.parse("odt", bytes)
        assertEquals(listOf("Hello", "World"), parsed.paragraphs)
        assertEquals(1, parsed.media.size)
    }

    @Test
    fun `rtf control words are stripped and paragraphs split`() {
        val rtf = "{\\rtf1\\ansi{\\fonttbl{\\f0 Times;}}\\fs24 Hello, world!\\par Second \\'b6 paragraph\\par bold{\\b text} end}".toByteArray()
        val paragraphs = DocumentTextExtractor.parse("rtf", rtf).paragraphs
        assertEquals(listOf("Hello, world!", "Second ¶ paragraph", "boldtext end"), paragraphs)
    }

    @Test
    fun `txt decodes utf-8 with paragraph split`() {
        val text = "One\r\n\r\nTwo".toByteArray(Charsets.UTF_8)
        val parsed = DocumentTextExtractor.parse("txt", text)
        assertEquals(listOf("One", "Two"), parsed.paragraphs)
    }

    @Test
    fun `expanded formats including doc, md, html, epub, fb2 are supported and unknown types degrade safely`() {
        assertTrue(DocumentTextExtractor.isSupported("doc"))
        assertTrue(DocumentTextExtractor.isSupported("txt"))
        assertTrue(DocumentTextExtractor.isSupported("md"))
        assertTrue(DocumentTextExtractor.isSupported("html"))
        assertTrue(DocumentTextExtractor.isSupported("docx"))
        assertTrue(DocumentTextExtractor.isSupported("odt"))
        assertTrue(DocumentTextExtractor.isSupported("rtf"))
        assertTrue(DocumentTextExtractor.isSupported("epub"))
        assertTrue(DocumentTextExtractor.isSupported("fb2"))
        assertTrue(!DocumentTextExtractor.isSupported("bin"))

        // Markdown heading + paragraph
        val md = DocumentTextExtractor.parse("md", "# Chapter 1\n\nOnce upon a time.".toByteArray())
        assertEquals(2, md.effectiveBlocks.size)
        assertTrue(md.effectiveBlocks[0] is DocumentTextExtractor.DocumentBlock.Heading)

        // Disguised RTF inside .doc extension (very common on FA)
        val rtfInDoc = "{\\rtf1\\ansi Hello from disguised doc!\\par Second line.}".toByteArray()
        assertEquals(
            listOf("Hello from disguised doc!", "Second line."),
            DocumentTextExtractor.parse("doc", rtfInDoc).paragraphs
        )

        // EPUB zip container with chapter XHTML + embedded image
        val epubBytes = zipOf(
            mapOf(
                "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>""".toByteArray(),
                "OEBPS/content.opf" to """<package><manifest><item id="c1" href="ch1.xhtml"/></manifest><spine><itemref idref="c1"/></spine></package>""".toByteArray(),
                "OEBPS/ch1.xhtml" to """<html><body><h1>Prologue</h1><img src="images/pic.png" alt="Cover"/><p>Story body.</p></body></html>""".toByteArray(),
                "OEBPS/images/pic.png" to byteArrayOf(7, 8, 9)
            )
        )
        val epub = DocumentTextExtractor.parse("epub", epubBytes)
        assertEquals(listOf("Prologue", "Story body."), epub.paragraphs)
        assertEquals(1, epub.media.size)

        // Unknown extension returns empty document cleanly without crashing
        assertEquals(0, DocumentTextExtractor.parse("bin", "x".toByteArray()).paragraphs.size)
    }

    @Test
    fun `docx preserves exact text-image-text order and deduplicates AlternateContent Choice vs Fallback`() {
        val relsXml = """
            <?xml version="1.0"?>
            <Relationships>
              <Relationship Id="rId1" Target="media/inline.png"/>
            </Relationships>
        """.trimIndent().toByteArray()
        val docXml = """
            <?xml version="1.0"?>
            <w:document xmlns:w="urn:w" xmlns:a="urn:a" xmlns:r="urn:r" xmlns:mc="urn:mc" xmlns:v="urn:v" xmlns:wp="urn:wp">
              <w:body>
                <w:p>
                  <w:r><w:t>Before image</w:t></w:r>
                  <w:r>
                    <mc:AlternateContent>
                      <mc:Choice>
                        <w:drawing>
                          <wp:docPr descr="Scene art"/>
                          <a:blip r:embed="rId1"/>
                        </w:drawing>
                      </mc:Choice>
                      <mc:Fallback>
                        <w:pict><v:imagedata r:id="rId1"/></w:pict>
                      </mc:Fallback>
                    </mc:AlternateContent>
                  </w:r>
                  <w:r><w:t>After image</w:t></w:r>
                </w:p>
              </w:body>
            </w:document>
        """.trimIndent().toByteArray()
        val bytes = zipOf(
            mapOf(
                "word/_rels/document.xml.rels" to relsXml,
                "word/document.xml" to docXml,
                "word/media/inline.png" to byteArrayOf(11, 22, 33)
            )
        )
        val parsed = DocumentTextExtractor.parse("docx", bytes)
        assertEquals(3, parsed.blocks.size)
        assertEquals("Before image", (parsed.blocks[0] as DocumentTextExtractor.DocumentBlock.Paragraph).text)
        val img = parsed.blocks[1] as DocumentTextExtractor.DocumentBlock.Image
        assertEquals("Scene art", img.caption)
        assertEquals(3, img.bytes.size)
        assertEquals("After image", (parsed.blocks[2] as DocumentTextExtractor.DocumentBlock.Paragraph).text)
        assertEquals(1, parsed.media.size)
    }

    @Test
    fun `html and markdown preserve inline media order, figure captions, and remote image urls`() {
        val html = """
            <html><body>
              <p>Intro text<br/><img src="https://d.furaffinity.net/art/sample.png" alt="Mid art"/>Outro text</p>
              <figure><img src="//d.furaffinity.net/art/fig.jpg"/><figcaption>Figure caption</figcaption></figure>
            </body></html>
        """.trimIndent()
        val parsedHtml = DocumentTextExtractor.parseHtml(html)
        assertEquals(4, parsedHtml.blocks.size)
        assertEquals("Intro text", (parsedHtml.blocks[0] as DocumentTextExtractor.DocumentBlock.Paragraph).text)
        val img1 = parsedHtml.blocks[1] as DocumentTextExtractor.DocumentBlock.Image
        assertEquals("https://d.furaffinity.net/art/sample.png", img1.url)
        assertEquals("Mid art", img1.caption)
        assertEquals("Outro text", (parsedHtml.blocks[2] as DocumentTextExtractor.DocumentBlock.Paragraph).text)
        val img2 = parsedHtml.blocks[3] as DocumentTextExtractor.DocumentBlock.Image
        assertEquals("https://d.furaffinity.net/art/fig.jpg", img2.url)
        assertEquals("Figure caption", img2.caption)

        val md = "Top text\n![Cover](https://example.com/a.png)\nBottom text"
        val parsedMd = DocumentTextExtractor.parse("md", md.toByteArray())
        assertEquals(3, parsedMd.blocks.size)
        assertEquals("Top text", (parsedMd.blocks[0] as DocumentTextExtractor.DocumentBlock.Paragraph).text)
        assertEquals("https://example.com/a.png", (parsedMd.blocks[1] as DocumentTextExtractor.DocumentBlock.Image).url)
        assertEquals("Bottom text", (parsedMd.blocks[2] as DocumentTextExtractor.DocumentBlock.Paragraph).text)
    }

    @Test
    fun `odt preserves inline draw frame image order inside text paragraph`() {
        val contentXml = """
            <?xml version="1.0"?>
            <office:document-content xmlns:office="urn:o" xmlns:text="urn:t" xmlns:draw="urn:d" xmlns:xlink="urn:x" xmlns:svg="urn:s">
              <office:body>
                <office:text>
                  <text:p>Before ODT image<draw:frame><svg:title>Wolf sketch</svg:title><draw:image xlink:href="Pictures/wolf.png"/></draw:frame>After ODT image</text:p>
                </office:text>
              </office:body>
            </office:document-content>
        """.trimIndent().toByteArray()
        val bytes = zipOf(
            mapOf(
                "content.xml" to contentXml,
                "Pictures/wolf.png" to byteArrayOf(5, 6, 7, 8)
            )
        )
        val parsed = DocumentTextExtractor.parse("odt", bytes)
        assertEquals(3, parsed.blocks.size)
        assertEquals("Before ODT image", (parsed.blocks[0] as DocumentTextExtractor.DocumentBlock.Paragraph).text)
        val img = parsed.blocks[1] as DocumentTextExtractor.DocumentBlock.Image
        assertEquals("Wolf sketch", img.caption)
        assertEquals("After ODT image", (parsed.blocks[2] as DocumentTextExtractor.DocumentBlock.Paragraph).text)
    }

    @Test
    fun `pdf page merger places embedded image accurately between text above and below it`() {
        val lines = listOf(
            PdfTextExtractor.PositionedLine("Paragraph one line one.", topY = 50f, bottomY = 64f, lineHeight = 14f),
            PdfTextExtractor.PositionedLine("Paragraph one line two.", topY = 66f, bottomY = 80f, lineHeight = 14f),
            PdfTextExtractor.PositionedLine("Paragraph two after image.", topY = 340f, bottomY = 354f, lineHeight = 14f)
        )
        val images = listOf(
            PdfTextExtractor.PositionedImage(bytes = byteArrayOf(1, 2, 3), topY = 110f, bottomY = 310f)
        )
        val blocks = PdfTextExtractor.mergePageLinesAndImages(
            lines = lines,
            fallbackPageText = "",
            images = images
        )
        assertEquals(3, blocks.size)
        assertTrue(blocks[0] is DocumentTextExtractor.DocumentBlock.Paragraph)
        assertTrue(blocks[1] is DocumentTextExtractor.DocumentBlock.Image)
        assertTrue(blocks[2] is DocumentTextExtractor.DocumentBlock.Paragraph)
        assertEquals(
            "Paragraph one line one. Paragraph one line two.",
            (blocks[0] as DocumentTextExtractor.DocumentBlock.Paragraph).text
        )
        assertEquals(
            "Paragraph two after image.",
            (blocks[2] as DocumentTextExtractor.DocumentBlock.Paragraph).text
        )
    }
}

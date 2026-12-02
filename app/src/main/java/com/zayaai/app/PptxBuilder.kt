package com.zayaai.app

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class PresentationTheme(
    val displayName: String,
    val description: String,
    val bgHex: String,
    val surfaceHex: String,
    val primaryHex: String,
    val accentHex: String,
    val titleTextHex: String,
    val bodyTextHex: String,
    val mutedTextHex: String,
    val fontFamily: String
) {
    MODERN_CORPORATE(
        displayName = "Modern Corporate",
        description = "Professional business presentations",
        bgHex = "F8FAFC",
        surfaceHex = "FFFFFF",
        primaryHex = "1E3A8A",
        accentHex = "3B82F6",
        titleTextHex = "0F172A",
        bodyTextHex = "334155",
        mutedTextHex = "64748B",
        fontFamily = "Arial"
    ),
    APPLE_MINIMAL(
        displayName = "Apple Minimal",
        description = "Clean layouts, elegant typography & whitespace",
        bgHex = "FFFFFF",
        surfaceHex = "F5F5F7",
        primaryHex = "1D1D1F",
        accentHex = "0071E3",
        titleTextHex = "1D1D1F",
        bodyTextHex = "424245",
        mutedTextHex = "86868B",
        fontFamily = "Arial"
    ),
    TECHNOLOGY_AI(
        displayName = "Technology & AI",
        description = "Futuristic dark-tech with cyan & purple accents",
        bgHex = "0B1120",
        surfaceHex = "162032",
        primaryHex = "06B6D4",
        accentHex = "8B5CF6",
        titleTextHex = "F8FAFC",
        bodyTextHex = "CBD5E1",
        mutedTextHex = "94A3B8",
        fontFamily = "Arial"
    ),
    ACADEMIC_RESEARCH(
        displayName = "Academic & Research",
        description = "Formal, structured & readable academic slides",
        bgHex = "FDFBF7",
        surfaceHex = "F4EFE6",
        primaryHex = "7C2D12",
        accentHex = "B45309",
        titleTextHex = "1C1917",
        bodyTextHex = "44403C",
        mutedTextHex = "78716C",
        fontFamily = "Georgia"
    ),
    STARTUP_PITCH(
        displayName = "Startup Pitch Deck",
        description = "Modern investor-style presentations",
        bgHex = "0F172A",
        surfaceHex = "1E293B",
        primaryHex = "6366F1",
        accentHex = "EC4899",
        titleTextHex = "FFFFFF",
        bodyTextHex = "E2E8F0",
        mutedTextHex = "94A3B8",
        fontFamily = "Arial"
    ),
    CREATIVE_COLORFUL(
        displayName = "Creative & Colorful",
        description = "Attractive visual storytelling",
        bgHex = "FFFBEB",
        surfaceHex = "FFFFFF",
        primaryHex = "DB2777",
        accentHex = "F59E0B",
        titleTextHex = "1F2937",
        bodyTextHex = "374151",
        mutedTextHex = "6B7280",
        fontFamily = "Arial"
    ),
    DARK_PREMIUM(
        displayName = "Dark Premium",
        description = "Sophisticated dark backgrounds & gold accents",
        bgHex = "121212",
        surfaceHex = "1E1E1E",
        primaryHex = "D4AF37",
        accentHex = "F59E0B",
        titleTextHex = "FAFAFA",
        bodyTextHex = "D4D4D8",
        mutedTextHex = "A1A1AA",
        fontFamily = "Arial"
    ),
    EDUCATION(
        displayName = "Education",
        description = "Student-friendly educational slides",
        bgHex = "F0FDF4",
        surfaceHex = "FFFFFF",
        primaryHex = "15803D",
        accentHex = "0EA5E9",
        titleTextHex = "14532D",
        bodyTextHex = "334155",
        mutedTextHex = "64748B",
        fontFamily = "Arial"
    ),
    MEDICAL_HEALTHCARE(
        displayName = "Medical & Healthcare",
        description = "Clean healthcare-oriented designs",
        bgHex = "F0F9FF",
        surfaceHex = "FFFFFF",
        primaryHex = "0369A1",
        accentHex = "14B8A6",
        titleTextHex = "0C4A6E",
        bodyTextHex = "334155",
        mutedTextHex = "64748B",
        fontFamily = "Arial"
    ),
    FINANCE_BUSINESS(
        displayName = "Finance & Business",
        description = "Professional charts, tables & financial visuals",
        bgHex = "F8FAFC",
        surfaceHex = "FFFFFF",
        primaryHex = "065F46",
        accentHex = "10B981",
        titleTextHex = "0F172A",
        bodyTextHex = "334155",
        mutedTextHex = "64748B",
        fontFamily = "Arial"
    )
}

enum class SlideLayoutType(val displayName: String) {
    HERO_TITLE("Hero Title"),
    TABLE_OF_CONTENTS("Table of Contents"),
    SPLIT_CONTENT("Split Content"),
    TWO_COLUMN("Two-Column"),
    THREE_COLUMN_CARDS("Three-Column Cards"),
    TIMELINE("Timeline"),
    COMPARISON("Comparison"),
    KPI_STATS("KPI & Stats"),
    QUOTE_HIGHLIGHT("Quote Highlight"),
    CONCLUSION("Conclusion")
}

data class RichSlide(
    val title: String,
    val subtitle: String = "",
    val bullets: List<String>,
    val layout: SlideLayoutType = SlideLayoutType.SPLIT_CONTENT,
    val speakerNotes: String = "",
    val kpiValue: String = "",
    val kpiLabel: String = ""
)

object PptxBuilder {

    private const val SLIDE_W = 12192000L // 13.333 in (16:9)
    private const val SLIDE_H = 6858000L  // 7.5 in

    fun buildPptx(
        outputStream: OutputStream,
        topic: String,
        slides: List<RichSlide>,
        theme: PresentationTheme
    ) {
        ZipOutputStream(outputStream).use { zip ->
            writeEntry(zip, "[Content_Types].xml", contentTypesXml(slides.size))
            writeEntry(zip, "_rels/.rels", rootRelsXml())
            writeEntry(zip, "ppt/presentation.xml", presentationXml(slides.size))
            writeEntry(zip, "ppt/_rels/presentation.xml.rels", presentationRelsXml(slides.size))
            writeEntry(zip, "ppt/theme/theme1.xml", themeXml(theme))
            writeEntry(zip, "ppt/slideMasters/slideMaster1.xml", slideMasterXml(theme))
            writeEntry(zip, "ppt/slideMasters/_rels/slideMaster1.xml.rels", slideMasterRelsXml())
            writeEntry(zip, "ppt/slideLayouts/slideLayout1.xml", slideLayoutXml())
            writeEntry(zip, "ppt/slideLayouts/_rels/slideLayout1.xml.rels", slideLayoutRelsXml())

            slides.forEachIndexed { index, slide ->
                val num = index + 1
                writeEntry(zip, "ppt/slides/slide$num.xml", buildSlideXml(slide, num, slides.size, topic, theme))
                writeEntry(zip, "ppt/slides/_rels/slide$num.xml.rels", slideRelsXml())
            }
        }
    }

    private fun writeEntry(zip: ZipOutputStream, name: String, content: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private fun esc(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    private fun contentTypesXml(slideCount: Int): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
        append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
        append("""<Default Extension="xml" ContentType="application/xml"/>""")
        append("""<Override PartName="/ppt/presentation.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml"/>""")
        append("""<Override PartName="/ppt/slideMasters/slideMaster1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideMaster+xml"/>""")
        append("""<Override PartName="/ppt/slideLayouts/slideLayout1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideLayout+xml"/>""")
        append("""<Override PartName="/ppt/theme/theme1.xml" ContentType="application/vnd.openxmlformats-officedocument.theme+xml"/>""")
        for (i in 1..slideCount) {
            append("""<Override PartName="/ppt/slides/slide$i.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slide+xml"/>""")
        }
        append("""</Types>""")
    }

    private fun rootRelsXml(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="ppt/presentation.xml"/>
</Relationships>"""

    private fun presentationXml(slideCount: Int): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<p:presentation xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">""")
        append("""<p:sldMasterIdLst><p:sldMasterId id="2147483648" r:id="rId1"/></p:sldMasterIdLst>""")
        append("""<p:sldIdLst>""")
        for (i in 1..slideCount) {
            append("""<p:sldId id="${255 + i}" r:id="rId${i + 1}"/>""")
        }
        append("""</p:sldIdLst>""")
        append("""<p:sldSz cx="$SLIDE_W" cy="$SLIDE_H"/>""")
        append("""<p:notesSz cx="6858000" cy="9144000"/>""")
        append("""</p:presentation>""")
    }

    private fun presentationRelsXml(slideCount: Int): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
        append("""<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="slideMasters/slideMaster1.xml"/>""")
        for (i in 1..slideCount) {
            append("""<Relationship Id="rId${i + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide$i.xml"/>""")
        }
        append("""<Relationship Id="rId${slideCount + 2}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/theme" Target="theme/theme1.xml"/>""")
        append("""</Relationships>""")
    }

    private fun themeXml(theme: PresentationTheme): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<a:theme xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" name="${esc(theme.displayName)}">
  <a:themeElements>
    <a:clrScheme name="${esc(theme.displayName)}">
      <a:dk1><a:srgbClr val="${theme.titleTextHex}"/></a:dk1>
      <a:lt1><a:srgbClr val="${theme.bgHex}"/></a:lt1>
      <a:dk2><a:srgbClr val="${theme.bodyTextHex}"/></a:dk2>
      <a:lt2><a:srgbClr val="${theme.surfaceHex}"/></a:lt2>
      <a:accent1><a:srgbClr val="${theme.primaryHex}"/></a:accent1>
      <a:accent2><a:srgbClr val="${theme.accentHex}"/></a:accent2>
      <a:accent3><a:srgbClr val="10B981"/></a:accent3>
      <a:accent4><a:srgbClr val="F59E0B"/></a:accent4>
      <a:accent5><a:srgbClr val="EC4899"/></a:accent5>
      <a:accent6><a:srgbClr val="6366F1"/></a:accent6>
      <a:hlink><a:srgbClr val="${theme.accentHex}"/></a:hlink>
      <a:folHlink><a:srgbClr val="${theme.primaryHex}"/></a:folHlink>
    </a:clrScheme>
    <a:fontScheme name="ZayaFonts">
      <a:majorFont><a:latin typeface="${theme.fontFamily}"/><a:ea typeface=""/><a:cs typeface=""/></a:majorFont>
      <a:minorFont><a:latin typeface="${theme.fontFamily}"/><a:ea typeface=""/><a:cs typeface=""/></a:minorFont>
    </a:fontScheme>
    <a:fmtScheme name="ZayaFormat">
      <a:fillStyleLst><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:fillStyleLst>
      <a:lnStyleLst><a:ln w="9525"><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:ln></a:lnStyleLst>
      <a:effectStyleLst><a:effectStyle><a:effectLst/></a:effectStyle></a:effectStyleLst>
      <a:bgFillStyleLst><a:solidFill><a:schemeClr val="phClr"/></a:solidFill></a:bgFillStyleLst>
    </a:fmtScheme>
  </a:themeElements>
</a:theme>"""

    private fun slideMasterXml(theme: PresentationTheme): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sldMaster xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:cSld>
    <p:bg><p:bgPr><a:solidFill><a:srgbClr val="${theme.bgHex}"/></a:solidFill><a:effectLst/></p:bgPr></p:bg>
    <p:spTree>
      <p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>
      <p:grpSpPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="0" cy="0"/><a:chOff x="0" y="0"/><a:chExt cx="0" cy="0"/></a:xfrm></p:grpSpPr>
    </p:spTree>
  </p:cSld>
  <p:clrMap bg1="lt1" tx1="dk1" bg2="lt2" tx2="dk2" accent1="accent1" accent2="accent2" accent3="accent3" accent4="accent4" accent5="accent5" accent6="accent6"/>
  <p:sldLayoutIdLst><p:sldLayoutId id="2147483649" r:id="rId1"/></p:sldLayoutIdLst>
</p:sldMaster>"""

    private fun slideMasterRelsXml(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/>
  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/theme" Target="../theme/theme1.xml"/>
</Relationships>"""

    private fun slideLayoutXml(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sldLayout xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" type="blank" preserve="1">
  <p:cSld name="Blank">
    <p:spTree>
      <p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>
      <p:grpSpPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="0" cy="0"/><a:chOff x="0" y="0"/><a:chExt cx="0" cy="0"/></a:xfrm></p:grpSpPr>
    </p:spTree>
  </p:cSld>
</p:sldLayout>"""

    private fun slideLayoutRelsXml(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="../slideMasters/slideMaster1.xml"/>
</Relationships>"""

    private fun slideRelsXml(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/>
</Relationships>"""

    private fun buildSlideXml(
        slide: RichSlide,
        slideNum: Int,
        totalSlides: Int,
        topic: String,
        theme: PresentationTheme
    ): String = buildString {
        append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        append("""<p:sld xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">""")
        append("""<p:cSld>""")
        append("""<p:bg><p:bgPr><a:solidFill><a:srgbClr val="${theme.bgHex}"/></a:solidFill><a:effectLst/></p:bgPr></p:bg>""")
        append("""<p:spTree>""")
        append("""<p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>""")
        append("""<p:grpSpPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="0" cy="0"/><a:chOff x="0" y="0"/><a:chExt cx="0" cy="0"/></a:xfrm></p:grpSpPr>""")

        var idCounter = 2
        fun nextId() = idCounter++

        when (slide.layout) {
            SlideLayoutType.HERO_TITLE, SlideLayoutType.CONCLUSION -> {
                // Full-width decorative accent bar on left
                append(rectShape(nextId(), 0, 0, 320000, SLIDE_H, theme.primaryHex))
                // Accent pill top-left
                append(roundRectShape(nextId(), 900000, 1500000, 1800000, 120000, theme.accentHex))
                // Main Hero Title
                append(textBox(nextId(), 900000, 1850000, 10200000, 1800000, slide.title, 4400, true, theme.titleTextHex, theme.fontFamily))
                // Subtitle / bullets
                val sub = slide.subtitle.ifBlank { slide.bullets.joinToString("  •  ") }
                append(textBox(nextId(), 900000, 3800000, 10000000, 1400000, sub, 2000, false, theme.mutedTextHex, theme.fontFamily))
                // Footer badge
                append(textBox(nextId(), 900000, 6100000, 6000000, 400000, "AI ZAYA Presentation  •  ${theme.displayName}", 1200, false, theme.mutedTextHex, theme.fontFamily))
            }

            SlideLayoutType.TWO_COLUMN, SlideLayoutType.COMPARISON -> {
                append(headerChrome(nextId(), nextId(), slide.title, theme))
                val mid = (slide.bullets.size + 1) / 2
                val leftBullets = slide.bullets.take(mid)
                val rightBullets = slide.bullets.drop(mid)

                // Left Card
                append(roundRectShape(nextId(), 650000, 1650000, 5200000, 4300000, theme.surfaceHex, theme.primaryHex))
                append(bulletBox(nextId(), 900000, 1900000, 4700000, 3800000, leftBullets, 1700, theme.bodyTextHex, theme.fontFamily))

                // Right Card
                append(roundRectShape(nextId(), 6300000, 1650000, 5200000, 4300000, theme.surfaceHex, theme.accentHex))
                append(bulletBox(nextId(), 6550000, 1900000, 4700000, 3800000, rightBullets.ifEmpty { listOf("Key supporting insights") }, 1700, theme.bodyTextHex, theme.fontFamily))

                append(footerChrome(nextId(), topic, slideNum, totalSlides, theme))
            }

            SlideLayoutType.THREE_COLUMN_CARDS, SlideLayoutType.TIMELINE -> {
                append(headerChrome(nextId(), nextId(), slide.title, theme))
                val cards = slide.bullets.take(3)
                val cardW = 3400000L
                val gap = 350000L
                val startX = 650000L
                cards.forEachIndexed { idx, text ->
                    val x = startX + idx * (cardW + gap)
                    val accent = if (idx % 2 == 0) theme.primaryHex else theme.accentHex
                    append(roundRectShape(nextId(), x, 1750000, cardW, 4100000, theme.surfaceHex, accent))
                    append(roundRectShape(nextId(), x + 220000, 2000000, 600000, 420000, accent))
                    append(textBox(nextId(), x + 220000, 2030000, 600000, 380000, "0${idx + 1}", 1600, true, "FFFFFF", theme.fontFamily))
                    append(textBox(nextId(), x + 220000, 2650000, cardW - 440000, 2900000, text, 1700, false, theme.bodyTextHex, theme.fontFamily))
                }
                append(footerChrome(nextId(), topic, slideNum, totalSlides, theme))
            }

            SlideLayoutType.KPI_STATS -> {
                append(headerChrome(nextId(), nextId(), slide.title, theme))
                // Left KPI Highlight Card
                append(roundRectShape(nextId(), 650000, 1650000, 3800000, 4300000, theme.primaryHex))
                val kpiVal = slide.kpiValue.ifBlank { "${slideNum * 12}%" }
                val kpiLbl = slide.kpiLabel.ifBlank { "Key Impact Metric" }
                append(textBox(nextId(), 900000, 2500000, 3300000, 1100000, kpiVal, 4800, true, "FFFFFF", theme.fontFamily))
                append(textBox(nextId(), 900000, 3700000, 3300000, 900000, kpiLbl, 1800, false, "E2E8F0", theme.fontFamily))

                // Right Bullet Card
                append(roundRectShape(nextId(), 4800000, 1650000, 6700000, 4300000, theme.surfaceHex, theme.accentHex))
                append(bulletBox(nextId(), 5100000, 1950000, 6100000, 3700000, slide.bullets, 1800, theme.bodyTextHex, theme.fontFamily))
                append(footerChrome(nextId(), topic, slideNum, totalSlides, theme))
            }

            else -> {
                // SPLIT_CONTENT / TABLE_OF_CONTENTS / QUOTE_HIGHLIGHT
                append(headerChrome(nextId(), nextId(), slide.title, theme))
                // Main content card
                append(roundRectShape(nextId(), 650000, 1650000, 10850000, 4300000, theme.surfaceHex, theme.primaryHex))
                append(bulletBox(nextId(), 1000000, 1950000, 10150000, 3700000, slide.bullets, 1800, theme.bodyTextHex, theme.fontFamily))
                append(footerChrome(nextId(), topic, slideNum, totalSlides, theme))
            }
        }

        append("""</p:spTree></p:cSld>""")
        append("""<p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr>""")
        append("""</p:sld>""")
    }

    private fun headerChrome(id1: Int, id2: Int, title: String, theme: PresentationTheme): String {
        val topBar = rectShape(id1, 0, 0, SLIDE_W, 120000, theme.primaryHex)
        val titleBox = textBox(id2, 650000, 420000, 10850000, 950000, title, 2800, true, theme.titleTextHex, theme.fontFamily)
        return topBar + titleBox
    }

    private fun footerChrome(id: Int, topic: String, slideNum: Int, totalSlides: Int, theme: PresentationTheme): String {
        return textBox(id, 650000, 6250000, 10850000, 400000, "$topic   •   Slide $slideNum of $totalSlides", 1100, false, theme.mutedTextHex, theme.fontFamily)
    }

    private fun rectShape(id: Int, x: Long, y: Long, cx: Long, cy: Long, fillHex: String): String = """
<p:sp>
  <p:nvSpPr><p:cNvPr id="$id" name="Rect$id"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr>
  <p:spPr>
    <a:xfrm><a:off x="$x" y="$y"/><a:ext cx="$cx" cy="$cy"/></a:xfrm>
    <a:prstGeom prst="rect"><a:avLst/></a:prstGeom>
    <a:solidFill><a:srgbClr val="$fillHex"/></a:solidFill>
    <a:ln><a:noFill/></a:ln>
  </p:spPr>
</p:sp>"""

    private fun roundRectShape(id: Int, x: Long, y: Long, cx: Long, cy: Long, fillHex: String, borderHex: String? = null): String = """
<p:sp>
  <p:nvSpPr><p:cNvPr id="$id" name="Card$id"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr>
  <p:spPr>
    <a:xfrm><a:off x="$x" y="$y"/><a:ext cx="$cx" cy="$cy"/></a:xfrm>
    <a:prstGeom prst="roundRect"><a:avLst><a:gd name="adj" fmla="val 4000"/></a:avLst></a:prstGeom>
    <a:solidFill><a:srgbClr val="$fillHex"/></a:solidFill>
    ${if (borderHex != null) """<a:ln w="19050"><a:solidFill><a:srgbClr val="$borderHex"/></a:solidFill></a:ln>""" else """<a:ln><a:noFill/></a:ln>"""}
  </p:spPr>
</p:sp>"""

    private fun textBox(
        id: Int,
        x: Long,
        y: Long,
        cx: Long,
        cy: Long,
        text: String,
        fontSizePt100: Int,
        bold: Boolean,
        colorHex: String,
        fontFamily: String
    ): String = """
<p:sp>
  <p:nvSpPr><p:cNvPr id="$id" name="Text$id"/><p:cNvSpPr txBox="1"/><p:nvPr/></p:nvSpPr>
  <p:spPr>
    <a:xfrm><a:off x="$x" y="$y"/><a:ext cx="$cx" cy="$cy"/></a:xfrm>
    <a:prstGeom prst="rect"><a:avLst/></a:prstGeom>
    <a:noFill/>
  </p:spPr>
  <p:txBody>
    <a:bodyPr wrap="square" rtlCol="0"/>
    <a:lstStyle/>
    <a:p>
      <a:r>
        <a:rPr lang="en-US" sz="$fontSizePt100" b="${if (bold) "1" else "0"}">
          <a:solidFill><a:srgbClr val="$colorHex"/></a:solidFill>
          <a:latin typeface="$fontFamily"/>
        </a:rPr>
        <a:t>${esc(text)}</a:t>
      </a:r>
    </a:p>
  </p:txBody>
</p:sp>"""

    private fun bulletBox(
        id: Int,
        x: Long,
        y: Long,
        cx: Long,
        cy: Long,
        bullets: List<String>,
        fontSizePt100: Int,
        colorHex: String,
        fontFamily: String
    ): String = buildString {
        append("""
<p:sp>
  <p:nvSpPr><p:cNvPr id="$id" name="Bullets$id"/><p:cNvSpPr txBox="1"/><p:nvPr/></p:nvSpPr>
  <p:spPr>
    <a:xfrm><a:off x="$x" y="$y"/><a:ext cx="$cx" cy="$cy"/></a:xfrm>
    <a:prstGeom prst="rect"><a:avLst/></a:prstGeom>
    <a:noFill/>
  </p:spPr>
  <p:txBody>
    <a:bodyPr wrap="square" rtlCol="0"/>
    <a:lstStyle/>""")
        bullets.forEach { bullet ->
            append("""
    <a:p>
      <a:pPr marL="228600" indent="-228600"><a:spcAft><a:spcPts val="1000"/></a:spcAft></a:pPr>
      <a:r>
        <a:rPr lang="en-US" sz="$fontSizePt100">
          <a:solidFill><a:srgbClr val="$colorHex"/></a:solidFill>
          <a:latin typeface="$fontFamily"/>
        </a:rPr>
        <a:t>•  ${esc(bullet)}</a:t>
      </a:r>
    </a:p>""")
        }
        append("""</p:txBody></p:sp>""")
    }
}

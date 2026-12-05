package ar.com.mt0.midoc

import android.content.ContentValues
import android.content.Context
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.format.DateFormat
import java.io.OutputStream
import java.text.Bidi
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Exporta una conversación a PDF (PdfDocument nativo, con las imágenes) o Word .docx (OOXML mínimo, solo texto), en
 * Descargas. El razonamiento no se exporta: es interno y viene en inglés.
 */
object ChatExporter {

    data class ExportResult(val uri: Uri, val mime: String, val fileName: String)

    fun export(context: Context, title: String, messages: List<ChatHistoryStore.MessageRow>, docx: Boolean): ExportResult {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
        val safe = title.replace(Regex("[^\\p{L}\\p{Nd} _-]"), "").take(40).trim()
            .ifEmpty { context.getString(R.string.rol_consulta) }
        val (name, mime) = if (docx) {
            "MiDoc $safe $stamp.docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        } else {
            "MiDoc $safe $stamp.pdf" to "application/pdf"
        }
        val uri = writeToDownloads(context, name, mime) { os ->
            if (docx) writeDocx(context, os, title, messages) else writePdf(context, os, title, messages)
        }
        return ExportResult(uri, mime, name)
    }

    private fun writeToDownloads(context: Context, name: String, mime: String, write: (OutputStream) -> Unit): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("No se pudo crear el archivo en Descargas")
        resolver.openOutputStream(uri)!!.use(write)
        values.clear()
        values.put(MediaStore.Downloads.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        return uri
    }

    /** Markdown → texto plano legible (negritas, títulos y código sin marcas; LaTeX simple limpio). */
    private fun plano(md: String): String = limpiarLatex(md)
        .replace("**", "")
        .replace("`", "")
        .lines().joinToString("\n") { l ->
            val t = l.trimStart()
            when {
                t.startsWith("#") -> t.trimStart('#').trim()
                t.startsWith("* ") || t.startsWith("- ") -> " • " + t.substring(2).trim()
                t.matches(Regex("^\\|?\\s*:?-{3,}.*")) -> ""          // separador de tabla
                else -> l
            }
        }

    // ---------- PDF ----------

    private fun writePdf(context: Context, os: OutputStream, title: String, messages: List<ChatHistoryStore.MessageRow>) {
        val doc = PdfDocument()
        val body = TextPaint().apply { textSize = 11f; isAntiAlias = true }
        val small = TextPaint().apply { textSize = 9f; isAntiAlias = true; color = 0xFF555555.toInt() }
        val role = TextPaint().apply { textSize = 11f; typeface = Typeface.DEFAULT_BOLD; isAntiAlias = true }
        val header = TextPaint().apply { textSize = 16f; typeface = Typeface.DEFAULT_BOLD; isAntiAlias = true }
        val pageW = 595
        val pageH = 842
        val margin = 48
        val contentW = pageW - margin * 2
        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
        var y = margin

        fun newPage() {
            doc.finishPage(page)
            pageNum++
            page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
            y = margin
        }

        fun draw(text: String, paint: TextPaint, spacingAfter: Int) {
            if (text.isBlank()) {
                y += spacingAfter
                return
            }
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, contentW)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .build()
            var line = 0
            while (line < layout.lineCount) {
                val spaceLeft = pageH - margin - y
                var end = line
                while (end < layout.lineCount && layout.getLineBottom(end) - layout.getLineTop(line) <= spaceLeft) end++
                if (end == line) {
                    newPage()
                    continue
                }
                val top = layout.getLineTop(line)
                val bottom = layout.getLineBottom(end - 1)
                val c = page.canvas
                c.save()
                c.clipRect(margin.toFloat(), y.toFloat(), (margin + contentW).toFloat(), (y + (bottom - top)).toFloat())
                c.translate(margin.toFloat(), (y - top).toFloat())
                layout.draw(c)
                c.restore()
                y += bottom - top
                line = end
            }
            y += spacingAfter
        }

        fun image(name: String) {
            val bmp = ImagePrep.miniatura(ImagePrep.file(context, name), 1400) ?: return
            val maxH = 300
            val s = minOf(contentW.toFloat() / bmp.width, maxH.toFloat() / bmp.height)
            val w = (bmp.width * s).toInt()
            val h = (bmp.height * s).toInt()
            if (y + h > pageH - margin) newPage()
            page.canvas.drawBitmap(bmp, null, Rect(margin, y, margin + w, y + h), null)
            bmp.recycle()
            y += h + 8
        }

        draw(title, header, 4)
        // La fecha con el formato del idioma: "5 de diciembre de 2026, 17:30", "December 5, 2026, 5:30 PM"...
        val loc = context.resources.configuration.locales[0]
        draw(SimpleDateFormat(DateFormat.getBestDateTimePattern(loc, "dMMMMyyyyjmm"), loc).format(Date()), small, 6)
        draw(context.getString(R.string.export_aviso), small, 16)
        val consulta = context.getString(R.string.rol_consulta)
        for (m in messages) {
            draw(if (m.fromUser) consulta else "MiDoc", role, 2)
            m.images.forEach { image(it) }
            draw(plano(m.text), body, 12)
        }
        doc.finishPage(page)
        doc.writeTo(os)
        doc.close()
    }

    // ---------- DOCX (OOXML mínimo: lo abren Word, Google Docs y LibreOffice) ----------

    private fun writeDocx(context: Context, os: OutputStream, title: String, messages: List<ChatHistoryStore.MessageRow>) {
        val zip = ZipOutputStream(os)
        fun entry(name: String, content: String) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(content.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        entry(
            "[Content_Types].xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
                "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
                "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
                "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
                "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>" +
                "</Types>"
        )
        entry(
            "_rels/.rels",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
                "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>" +
                "</Relationships>"
        )
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
        sb.append("<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>")
        sb.append(para(title, bold = true, halfPoints = 32))
        sb.append(para(context.getString(R.string.export_aviso), bold = false, halfPoints = 18))
        val consulta = context.getString(R.string.rol_consulta)
        for (m in messages) {
            sb.append(para(if (m.fromUser) consulta else "MiDoc", bold = true, halfPoints = 24))
            if (m.images.isNotEmpty()) {
                val n = m.images.size
                sb.append(para(context.resources.getQuantityString(R.plurals.imagenes_ver_pdf, n, n), false, 20))
            }
            plano(m.text).split('\n').forEach { sb.append(para(it, bold = false, halfPoints = 22)) }
            sb.append(para("", bold = false, halfPoints = 22))
        }
        sb.append("<w:sectPr/></w:body></w:document>")
        entry("word/document.xml", sb.toString())
        zip.finish()
    }

    /**
     * Un párrafo de Word. Si su texto arranca en una escritura de derecha a izquierda (árabe) va como párrafo RTL.
     * bCs/szCs: Word toma la negrita y el tamaño de esas para el árabe y el hindi (escrituras "complejas").
     * El orden de los elementos de w:rPr es el del esquema (b, bCs, sz, szCs, rtl): Word es estricto.
     */
    private fun para(text: String, bold: Boolean, halfPoints: Int): String {
        val esc = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        val rtl = !Bidi(text, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT).baseIsLeftToRight()
        val ppr = if (rtl) "<w:pPr><w:bidi/></w:pPr>" else ""
        val negrita = if (bold) "<w:b/><w:bCs/>" else ""
        val rpr = "<w:rPr>$negrita<w:sz w:val=\"$halfPoints\"/><w:szCs w:val=\"$halfPoints\"/>" +
            "${if (rtl) "<w:rtl/>" else ""}</w:rPr>"
        return "<w:p>$ppr<w:r>$rpr<w:t xml:space=\"preserve\">$esc</w:t></w:r></w:p>"
    }
}

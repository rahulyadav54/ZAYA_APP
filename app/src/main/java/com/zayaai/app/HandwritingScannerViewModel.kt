package com.zayaai.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.FirebaseAuth
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class HandwritingMode(val label: String) {
    TEXT("Handwriting Text"),
    MATH("Math & Equations")
}

enum class HandwritingLanguage(val label: String, val supported: Boolean) {
    ENGLISH("English", true),
    HINDI("Hindi (Devanagari)", false),
    NEPALI("Nepali (Devanagari)", false),
    TAMIL("Tamil", false),
    BENGALI("Bengali", false),
    TELUGU("Telugu", false),
    MARATHI("Marathi", false)
}

data class HandwritingScanRecord(
    val id: String = UUID.randomUUID().toString(),
    val userId: String = "",
    val title: String,
    val extractedText: String,
    val language: String = "English",
    val mode: String = "TEXT",
    val pageCount: Int = 1,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

class HandwritingScannerViewModel : ViewModel() {

    var selectedLanguage by mutableStateOf(HandwritingLanguage.ENGLISH)
    var selectedMode by mutableStateOf(HandwritingMode.TEXT)
    var enhanceImage by mutableStateOf(true)

    var isProcessing by mutableStateOf(false)
        private set
    var processingStage by mutableStateOf("")
        private set
    var processingProgress by mutableFloatStateOf(0f)
        private set

    var previewBitmap by mutableStateOf<Bitmap?>(null)
        private set
    var enhancedBitmap by mutableStateOf<Bitmap?>(null)
        private set
    var extractedText by mutableStateOf("")
    var currentScanTitle by mutableStateOf("Handwritten Note")
    var pageCount by mutableStateOf(1)
        private set
    var errorMessage by mutableStateOf("")
        private set

    var history by mutableStateOf<List<HandwritingScanRecord>>(emptyList())
        private set

    private val gson = Gson()
    private val historyType = TypeToken.getParameterized(List::class.java, HandwritingScanRecord::class.java).type

    private fun uid(): String = FirebaseAuth.getInstance().currentUser?.uid ?: "guest_local"

    fun loadHistory(context: Context) {
        val userId = uid()
        val raw = context.getSharedPreferences("zaya_handwriting_v1", Context.MODE_PRIVATE)
            .getString("scans_$userId", null)
        history = if (raw == null) {
            emptyList()
        } else {
            try {
                val list: List<HandwritingScanRecord>? = gson.fromJson(raw, historyType)
                (list ?: emptyList()).filter { it.userId == userId }.sortedByDescending { it.updatedAt }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    private fun saveCurrentToHistory(context: Context) {
        if (extractedText.isBlank()) return
        val userId = uid()
        val record = HandwritingScanRecord(
            userId = userId,
            title = currentScanTitle.ifBlank { "Handwritten Note" },
            extractedText = extractedText,
            language = selectedLanguage.label,
            mode = selectedMode.name,
            pageCount = pageCount
        )
        val updated = listOf(record) + history
        history = updated.take(50)
        context.getSharedPreferences("zaya_handwriting_v1", Context.MODE_PRIVATE)
            .edit().putString("scans_$userId", gson.toJson(history, historyType)).apply()
    }

    fun deleteHistoryItem(context: Context, id: String) {
        val userId = uid()
        history = history.filterNot { it.id == id }
        context.getSharedPreferences("zaya_handwriting_v1", Context.MODE_PRIVATE)
            .edit().putString("scans_$userId", gson.toJson(history, historyType)).apply()
    }

    fun openHistoryItem(record: HandwritingScanRecord) {
        currentScanTitle = record.title
        extractedText = record.extractedText
        pageCount = record.pageCount
        errorMessage = ""
    }

    fun processImages(context: Context, uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (!selectedLanguage.supported) {
            errorMessage = "${selectedLanguage.label} handwriting recognition is not yet supported by the on-device model. Please select English."
            return
        }

        isProcessing = true
        errorMessage = ""
        extractedText = ""
        pageCount = uris.size

        viewModelScope.launch {
            try {
                val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                val allPagesText = mutableListOf<String>()

                uris.forEachIndexed { index, uri ->
                    processingStage = "Preparing document (Page ${index + 1}/${uris.size})..."
                    processingProgress = (index.toFloat() / uris.size) * 0.8f + 0.1f

                    val bmp = withContext(Dispatchers.IO) { decodeScaledBitmap(context, uri) }
                        ?: throw IllegalStateException("Unable to read image ${index + 1}")

                    if (index == 0) previewBitmap = bmp

                    processingStage = "Enhancing image..."
                    val processed = withContext(Dispatchers.Default) {
                        if (enhanceImage) applyContrastGrayscale(bmp) else bmp
                    }
                    if (index == 0) enhancedBitmap = processed

                    processingStage = "Recognizing handwriting (Page ${index + 1}/${uris.size})..."
                    val inputImage = InputImage.fromBitmap(processed, 0)
                    val visionText = recognizer.process(inputImage).await()
                    val rawText = visionText.text.trim()

                    if (rawText.isNotBlank()) {
                        val pageHeader = if (uris.size > 1) "--- Page ${index + 1} ---\n" else ""
                        allPagesText.add(pageHeader + rawText)
                    }
                }

                processingStage = "Formatting output..."
                processingProgress = 0.95f

                val combined = allPagesText.joinToString("\n\n").trim()
                if (combined.isBlank()) {
                    errorMessage = "No handwriting detected. Try better lighting or a clearer photo."
                } else {
                    extractedText = if (selectedMode == HandwritingMode.MATH) {
                        try {
                            AIService.generate(
                                prompt = "Convert this recognized handwritten math into clean readable math and LaTeX:\n\n$combined",
                                systemPrompt = "You are a mathematical handwriting formatter. Output clean readable equations and LaTeX.",
                                feature = AIUsageFeature.HANDWRITING_MATH
                            )
                        } catch (_: UpgradeRequiredException) {
                            combined
                        } catch (_: Exception) {
                            combined
                        }
                    } else {
                        combined
                    }
                    currentScanTitle = "Scan ${java.text.SimpleDateFormat("dd MMM HH:mm", java.util.Locale.getDefault()).format(java.util.Date())}"
                    saveCurrentToHistory(context)
                }
                processingProgress = 1f
            } catch (e: Exception) {
                errorMessage = "Unable to process handwriting: ${e.localizedMessage ?: "Please try again."}"
            } finally {
                isProcessing = false
                processingStage = ""
            }
        }
    }

    fun processPdf(context: Context, uri: Uri) {
        if (!selectedLanguage.supported) {
            errorMessage = "${selectedLanguage.label} handwriting recognition is not yet supported. Please select English."
            return
        }

        isProcessing = true
        errorMessage = ""
        extractedText = ""

        viewModelScope.launch {
            var tempPdf: File? = null
            try {
                processingStage = "Validating PDF document..."
                val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                val pagesText = mutableListOf<String>()

                withContext(Dispatchers.IO) {
                    val file = File(context.cacheDir, "hw_scan_${System.currentTimeMillis()}.pdf")
                    tempPdf = file
                    val copied = context.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(file).use { output -> input.copyTo(output) }
                    } ?: 0L
                    if (copied <= 0L || !file.exists() || file.length() == 0L) {
                        throw IllegalStateException("Selected PDF file is empty or unreadable.")
                    }

                    val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                    pfd.use {
                        PdfRenderer(it).use { renderer ->
                            val total = renderer.pageCount.coerceAtMost(15)
                            if (total <= 0) {
                                throw IllegalStateException("This PDF has no pages.")
                            }
                            pageCount = total
                            for (i in 0 until total) {
                                processingStage = "Recognizing PDF page ${i + 1} of $total..."
                                processingProgress = (i.toFloat() / total).coerceIn(0.05f, 0.95f)
                                renderer.openPage(i).use { page ->
                                    val w = (page.width * 2).coerceIn(400, 2400)
                                    val h = (page.height * 2).coerceIn(400, 3200)
                                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                    bmp.eraseColor(android.graphics.Color.WHITE)
                                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                    if (i == 0) {
                                        previewBitmap = bmp
                                        enhancedBitmap = bmp
                                    }
                                    val processed = if (enhanceImage) applyContrastGrayscale(bmp) else bmp
                                    val visionText = recognizer.process(InputImage.fromBitmap(processed, 0)).await()
                                    if (visionText.text.isNotBlank()) {
                                        pagesText.add("--- Page ${i + 1} ---\n${visionText.text.trim()}")
                                    }
                                }
                            }
                        }
                    }
                }

                val combined = pagesText.joinToString("\n\n").trim()
                if (combined.isBlank()) {
                    errorMessage = "No handwriting detected in this PDF."
                } else {
                    extractedText = combined
                    currentScanTitle = "PDF Scan ${java.text.SimpleDateFormat("dd MMM HH:mm", java.util.Locale.getDefault()).format(java.util.Date())}"
                    saveCurrentToHistory(context)
                }
                processingProgress = 1f
            } catch (e: SecurityException) {
                errorMessage = "This PDF is password-protected or encrypted. Please unlock it first."
            } catch (e: Exception) {
                errorMessage = "Unable to process PDF: ${e.localizedMessage ?: "Invalid or corrupted PDF."}"
            } finally {
                try { tempPdf?.delete() } catch (_: Exception) {}
                isProcessing = false
                processingStage = ""
            }
        }
    }

    fun exportAs(context: Context, format: String) {
        if (extractedText.isBlank()) {
            Toast.makeText(context, "No text to export", Toast.LENGTH_SHORT).show()
            return
        }
        viewModelScope.launch {
            try {
                val safeName = currentScanTitle.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(25).ifBlank { "handwriting" }
                val fileName = "${safeName}_${System.currentTimeMillis()}.$format"
                val (mime, bytes) = withContext(Dispatchers.Default) {
                    when (format.lowercase()) {
                        "txt" -> "text/plain" to extractedText.toByteArray(Charsets.UTF_8)
                        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to buildDocxBytes(extractedText)
                        "pdf" -> "application/pdf" to buildPdfBytes(extractedText)
                        else -> "text/plain" to extractedText.toByteArray(Charsets.UTF_8)
                    }
                }
                withContext(Dispatchers.IO) {
                    saveToDownloads(context, fileName, mime, bytes)
                }
                Toast.makeText(context, "Saved to Downloads/AI_ZAYA/$fileName", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(context, "Export failed: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun decodeScaledBitmap(context: Context, uri: Uri): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        val maxDim = 2048
        var sample = 1
        while (opts.outWidth / sample > maxDim || opts.outHeight / sample > maxDim) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
    }

    private fun applyContrastGrayscale(src: Bitmap): Bitmap {
        val dest = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(dest)
        val cm = ColorMatrix().apply { setSaturation(0f) }
        val contrast = 1.35f
        val translate = (-0.5f * contrast + 0.5f) * 255f
        cm.postConcat(ColorMatrix(floatArrayOf(
            contrast, 0f, 0f, 0f, translate,
            0f, contrast, 0f, 0f, translate,
            0f, 0f, contrast, 0f, translate,
            0f, 0f, 0f, 1f, 0f
        )))
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(cm) }
        canvas.drawBitmap(src, 0f, 0f, paint)
        return dest
    }

    private fun buildPdfBytes(text: String): ByteArray {
        val doc = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
        val page = doc.startPage(pageInfo)
        val paint = Paint().apply {
            color = android.graphics.Color.BLACK
            textSize = 12f
        }
        var y = 50f
        text.lines().forEach { line ->
            if (y < 800f) {
                page.canvas.drawText(line.take(85), 40f, y, paint)
                y += 18f
            }
        }
        doc.finishPage(page)
        val baos = ByteArrayOutputStream()
        doc.writeTo(baos)
        doc.close()
        return baos.toByteArray()
    }

    private fun buildDocxBytes(text: String): ByteArray {
        val esc = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        val paragraphs = esc.lines().joinToString("") { "<w:p><w:r><w:t>$it</w:t></w:r></w:p>" }
        val docXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>$paragraphs</w:body></w:document>"""
        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>"""
        val rels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>"""
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            listOf(
                "[Content_Types].xml" to contentTypes,
                "_rels/.rels" to rels,
                "word/document.xml" to docXml
            ).forEach { (name, xml) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(xml.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    private fun saveToDownloads(context: Context, fileName: String, mimeType: String, bytes: ByteArray): Uri {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/AI_ZAYA")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("MediaStore insert failed")
            resolver.openOutputStream(uri)?.use { it.write(bytes) }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return uri
        } else {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "AI_ZAYA")
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, fileName)
            FileOutputStream(file).use { it.write(bytes) }
            return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }
    }
}

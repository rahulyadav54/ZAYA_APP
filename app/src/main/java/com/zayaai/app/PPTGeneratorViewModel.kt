package com.zayaai.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

class PPTGeneratorViewModel : ViewModel() {

    // ─── Settings State ───
    var selectedTheme by mutableStateOf(PresentationTheme.MODERN_CORPORATE)
    var selectedAudience by mutableStateOf("Professionals")
    var selectedDepth by mutableStateOf("Detailed")
    var selectedLanguage by mutableStateOf("English")
    var includeSpeakerNotes by mutableStateOf(true)

    // ─── Generation State ───
    var isGenerating by mutableStateOf(false)
        private set

    var statusMessage by mutableStateOf("")
        private set

    var slides by mutableStateOf<List<RichSlide>>(emptyList())
        private set

    var currentTopic by mutableStateOf("")
        private set

    var selectedPreviewIndex by mutableIntStateOf(0)

    var errorMessage by mutableStateOf("")
        private set

    // ─── Export / Download State ───
    var isDownloading by mutableStateOf(false)
        private set

    var downloadComplete by mutableStateOf(false)
        private set

    var downloadedFileName by mutableStateOf("")
        private set

    var exportedFileUri by mutableStateOf<Uri?>(null)
        private set

    var downloadProgress by mutableFloatStateOf(0f)
        private set

    /**
     * STEP 1 — Generate presentation outline & detailed slide content via AI,
     * then validate and prepare for preview & PPTX export.
     */
    fun generatePresentation(topic: String, slideCount: Int = 10) {
        if (topic.isBlank()) return

        isGenerating = true
        statusMessage = "Generating your presentation..."
        slides = emptyList()
        currentTopic = topic.trim()
        selectedPreviewIndex = 0
        errorMessage = ""
        downloadComplete = false
        downloadedFileName = ""
        exportedFileUri = null

        viewModelScope.launch {
            val jobId = java.util.UUID.randomUUID().toString()
            var reserved = false
            try {
                val clampedCount = slideCount.coerceIn(4, 20)

                val systemPrompt = buildString {
                    append("You are a JSON API that outputs ONLY raw JSON — no markdown, no backticks, no explanation.\n")
                    append("Create exactly $clampedCount slide objects for a PowerPoint about the user's topic.\n")
                    append("Target Audience: $selectedAudience. Content Depth: $selectedDepth. Language: $selectedLanguage.\n")
                    append("Rules:\n")
                    append("- Output must be a JSON array: [{...},{...},...]\n")
                    append("- Each object has keys: \"title\" (string) and \"bullets\" (array of 3-5 concise, informative strings).\n")
                    append("- Slide 1 is the TITLE slide: title = presentation title, bullets = [\"concise subtitle\"].\n")
                    append("- Slide 2 is TABLE OF CONTENTS listing the upcoming slide titles as bullets.\n")
                    append("- Slides 3 to ${clampedCount - 1} are CONTENT slides with specific, meaningful points.\n")
                    append("- The last slide is CONCLUSION / THANK YOU: title = \"Conclusion & Key Takeaways\", bullets = [3 key takeaways].\n")
                    append("- Keep each bullet under 90 characters. Never invent fake statistics.\n")
                    append("- Start your response with [ and end with ]. Nothing else.")
                }

                statusMessage = "Preparing your slides..."
                reserved = true
                val aiResponse = AIService.generate(
                    prompt = "Presentation topic: $topic",
                    systemPrompt = systemPrompt,
                    feature = AIUsageFeature.PPT_GENERATOR,
                    requestId = jobId,
                    deferCommit = true
                )

                Log.d("PPTGenerator", "AI raw response (first 500): ${aiResponse.take(500)}")

                val parsed = parseSlides(aiResponse, topic, clampedCount)
                val richSlides = enrichAndValidateSlides(parsed, topic, clampedCount)

                slides = richSlides
                AIService.completeDeferredJob(jobId, AIUsageFeature.PPT_GENERATOR)
                statusMessage = "Your presentation is ready!"
                Log.d("PPTGenerator", "Prepared ${richSlides.size} validated slides")
            } catch (e: UpgradeRequiredException) {
                statusMessage = ""
                errorMessage = e.message
            } catch (e: Exception) {
                if (reserved) AIService.cancelDeferredJob(jobId, "FAILED")
                Log.e("PPTGenerator", "Error generating presentation", e)
                statusMessage = ""
                errorMessage = "Unable to generate presentation. Please try again."
            } finally {
                isGenerating = false
            }
        }
    }

    /**
     * Regenerates a single slide at [index] using AI.
     */
    fun regenerateSingleSlide(index: Int) {
        val current = slides.getOrNull(index) ?: return
        isGenerating = true
        statusMessage = "Regenerating slide ${index + 1}..."
        errorMessage = ""

        viewModelScope.launch {
            try {
                val prompt = "Regenerate slide ${index + 1} for presentation '$currentTopic' (current title: '${current.title}'). " +
                    "Audience: $selectedAudience, Depth: $selectedDepth, Language: $selectedLanguage. " +
                    "Return ONLY a JSON array with 1 object: [{\"title\":\"...\",\"bullets\":[\"...\",\"...\",\"...\"]}]"
                val aiResponse = AIService.generate(
                    prompt = prompt,
                    systemPrompt = "Output ONLY raw JSON array.",
                    feature = AIUsageFeature.PPT_GENERATOR
                )
                val parsed = parseSlides(aiResponse, current.title, 1)
                val replacement = parsed.firstOrNull() ?: PPTSlide(current.title, current.bullets)
                val updated = slides.toMutableList()
                updated[index] = current.copy(
                    title = replacement.title,
                    bullets = replacement.bullets
                )
                slides = updated
                statusMessage = "Slide ${index + 1} updated!"
            } catch (e: UpgradeRequiredException) {
                errorMessage = e.message
            } catch (e: Exception) {
                Log.e("PPTGenerator", "Error regenerating slide $index", e)
                errorMessage = "Unable to regenerate slide. Please try again."
            } finally {
                isGenerating = false
            }
        }
    }

    fun updateSlide(index: Int, newTitle: String, newBullets: List<String>) {
        if (index !in slides.indices) return
        val updated = slides.toMutableList()
        updated[index] = updated[index].copy(
            title = newTitle.ifBlank { updated[index].title },
            bullets = newBullets.filter { it.isNotBlank() }.ifEmpty { updated[index].bullets }
        )
        slides = updated
        downloadComplete = false
    }

    fun moveSlideUp(index: Int) {
        if (index <= 0 || index >= slides.size) return
        val updated = slides.toMutableList()
        val item = updated.removeAt(index)
        updated.add(index - 1, item)
        slides = updated
        selectedPreviewIndex = index - 1
        downloadComplete = false
    }

    fun moveSlideDown(index: Int) {
        if (index < 0 || index >= slides.size - 1) return
        val updated = slides.toMutableList()
        val item = updated.removeAt(index)
        updated.add(index + 1, item)
        slides = updated
        selectedPreviewIndex = index + 1
        downloadComplete = false
    }

    /**
     * Robust JSON parsing WITHOUT anonymous TypeToken<T> subclasses
     * (prevents R8 ClassCastException: Class cannot be cast to ParameterizedType).
     */
    private fun parseSlides(aiResponse: String, topic: String, targetCount: Int): List<PPTSlide> {
        val gson = Gson()
        val listType = TypeToken.getParameterized(List::class.java, PPTSlide::class.java).type

        val cleaned = aiResponse
            .replace(Regex("```json\\s*", RegexOption.IGNORE_CASE), "")
            .replace(Regex("```\\s*"), "")
            .trim()

        // Strategy 1: Direct parse
        try {
            val parsed: List<PPTSlide>? = gson.fromJson(cleaned, listType)
            if (!parsed.isNullOrEmpty() && parsed.all { !it.title.isNullOrBlank() && !it.bullets.isNullOrEmpty() }) {
                return parsed
            }
        } catch (e: Exception) {
            Log.w("PPTGenerator", "Strategy 1 failed: ${e.message}")
        }

        // Strategy 2: Extract outermost [ ... ]
        try {
            val firstBracket = cleaned.indexOf('[')
            val lastBracket = cleaned.lastIndexOf(']')
            if (firstBracket >= 0 && lastBracket > firstBracket) {
                val jsonSubstring = cleaned.substring(firstBracket, lastBracket + 1)
                val parsed: List<PPTSlide>? = gson.fromJson(jsonSubstring, listType)
                if (!parsed.isNullOrEmpty() && parsed.all { !it.title.isNullOrBlank() }) {
                    return parsed
                }
            }
        } catch (e: Exception) {
            Log.w("PPTGenerator", "Strategy 2 failed: ${e.message}")
        }

        // Strategy 3: Element-by-element JsonArray
        try {
            val firstBracket = cleaned.indexOf('[')
            val lastBracket = cleaned.lastIndexOf(']')
            if (firstBracket >= 0 && lastBracket > firstBracket) {
                val jsonSubstring = cleaned.substring(firstBracket, lastBracket + 1)
                val jsonArray = gson.fromJson(jsonSubstring, JsonArray::class.java)
                val result = mutableListOf<PPTSlide>()
                for (i in 0 until jsonArray.size()) {
                    val obj = jsonArray.get(i).asJsonObject
                    val title = obj.get("title")?.asString?.trim() ?: continue
                    val bulletsArr = obj.getAsJsonArray("bullets") ?: continue
                    val bullets = mutableListOf<String>()
                    for (j in 0 until bulletsArr.size()) {
                        val text = bulletsArr.get(j).asString?.trim()
                        if (!text.isNullOrBlank()) bullets.add(text)
                    }
                    if (title.isNotBlank() && bullets.isNotEmpty()) {
                        result.add(PPTSlide(title, bullets))
                    }
                }
                if (result.isNotEmpty()) return result
            }
        } catch (e: Exception) {
            Log.w("PPTGenerator", "Strategy 3 failed: ${e.message}")
        }

        // Strategy 4: Text fallback
        return buildSlidesFromText(aiResponse, topic, targetCount)
    }

    private fun buildSlidesFromText(text: String, topic: String, targetCount: Int): List<PPTSlide> {
        val result = mutableListOf<PPTSlide>()
        result.add(PPTSlide(topic, listOf("AI-Generated Presentation by AI ZAYA")))

        val sections = text.split(Regex("(?m)^(?:#{1,3}\\s+|Slide\\s*\\d+[:\\-]?\\s*|\\d+\\.\\s+)"))
            .map { it.trim() }
            .filter { it.isNotBlank() }

        for (section in sections) {
            val lines = section.lines().map { it.trim() }.filter { it.isNotBlank() }
            if (lines.isEmpty()) continue
            val title = lines.first().replace(Regex("^[\\-\\*•]+\\s*"), "").replace(Regex("^\\*\\*(.+?)\\*\\*$"), "$1").trim()
            val bullets = lines.drop(1).map { it.replace(Regex("^[\\-\\*•\\d.]+\\s*"), "").trim() }.filter { it.length > 2 }.take(5)
            if (title.isNotBlank() && title.length < 200) {
                result.add(PPTSlide(title, if (bullets.isEmpty()) listOf("Key insights on $title") else bullets))
            }
            if (result.size >= targetCount - 1) break
        }

        while (result.size < targetCount - 1) {
            val idx = result.size
            result.add(PPTSlide("$topic — Part $idx", listOf("Core concepts and principles", "Practical applications", "Key considerations")))
        }
        result.add(PPTSlide("Conclusion & Thank You", listOf("Summary of key insights", "Questions & Discussion")))
        return result
    }

    /**
     * Mandatory Quality Assurance & Intelligent Layout Assignment.
     */
    private fun enrichAndValidateSlides(
        raw: List<PPTSlide>,
        topic: String,
        targetCount: Int
    ): List<RichSlide> {
        val contentLayouts = listOf(
            SlideLayoutType.SPLIT_CONTENT,
            SlideLayoutType.TWO_COLUMN,
            SlideLayoutType.THREE_COLUMN_CARDS,
            SlideLayoutType.KPI_STATS,
            SlideLayoutType.TIMELINE,
            SlideLayoutType.COMPARISON
        )

        val seenTitles = mutableSetOf<String>()
        val result = raw.mapIndexed { index, slide ->
            var cleanTitle = slide.title.trim().ifBlank { "Slide ${index + 1}: $topic" }
            if (!seenTitles.add(cleanTitle.lowercase())) {
                cleanTitle = "$cleanTitle (${index + 1})"
                seenTitles.add(cleanTitle.lowercase())
            }
            val cleanBullets = slide.bullets.map { it.trim() }.filter { it.isNotBlank() }
                .ifEmpty { listOf("Key insights regarding $cleanTitle") }

            val layout = when (index) {
                0 -> SlideLayoutType.HERO_TITLE
                1 -> SlideLayoutType.TABLE_OF_CONTENTS
                raw.lastIndex -> SlideLayoutType.CONCLUSION
                else -> contentLayouts[(index - 2) % contentLayouts.size]
            }

            RichSlide(
                title = cleanTitle,
                subtitle = if (index == 0) cleanBullets.firstOrNull() ?: "" else "",
                bullets = cleanBullets,
                layout = layout,
                speakerNotes = if (includeSpeakerNotes) "Discuss: ${cleanBullets.joinToString("; ")}" else ""
            )
        }.toMutableList()

        while (result.size < targetCount) {
            val insertIdx = (result.size - 1).coerceAtLeast(1)
            result.add(
                insertIdx,
                RichSlide(
                    title = "$topic — Key Perspective ${result.size}",
                    bullets = listOf("Core concept overview", "Real-world impact", "Strategic takeaway"),
                    layout = contentLayouts[insertIdx % contentLayouts.size]
                )
            )
        }
        return result.take(targetCount)
    }

    /**
     * STEP 2 — Export validated slides to a real, editable .pptx file in Downloads/AI_ZAYA/
     */
    fun exportAndDownloadPPTX(context: Context) {
        if (slides.isEmpty()) {
            errorMessage = "Generate a presentation first."
            return
        }

        isDownloading = true
        downloadProgress = 0.2f
        downloadComplete = false
        errorMessage = ""

        viewModelScope.launch {
            try {
                val safeTopic = currentTopic.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(30).ifBlank { "presentation" }
                val fileName = "${safeTopic}_${System.currentTimeMillis()}.pptx"

                val pptxBytes = withContext(Dispatchers.Default) {
                    ByteArrayOutputStream().use { baos ->
                        PptxBuilder.buildPptx(baos, currentTopic, slides, selectedTheme)
                        baos.toByteArray()
                    }
                }

                downloadProgress = 0.7f

                val savedUri = withContext(Dispatchers.IO) {
                    savePptxToDownloads(context, fileName, pptxBytes)
                }

                downloadedFileName = fileName
                exportedFileUri = savedUri
                downloadProgress = 1f
                downloadComplete = true
                statusMessage = "Saved to Downloads/AI_ZAYA/$fileName"
                Toast.makeText(context, "Presentation saved: $fileName", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Log.e("PPTGenerator", "Error exporting PPTX", e)
                downloadProgress = 0f
                downloadComplete = false
                errorMessage = "Unable to save presentation. Please try again."
            } finally {
                isDownloading = false
            }
        }
    }

    private fun savePptxToDownloads(context: Context, fileName: String, bytes: ByteArray): Uri {
        val mimeType = "application/vnd.openxmlformats-officedocument.presentationml.presentation"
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
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "AI_ZAYA"
            )
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, fileName)
            FileOutputStream(file).use { it.write(bytes) }
            return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }
    }

    fun openDownloadedFile(context: Context) {
        val uri = exportedFileUri
        if (uri == null) {
            errorMessage = "Please save the presentation first."
            return
        }
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.openxmlformats-officedocument.presentationml.presentation")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, "Open Presentation"))
        } catch (e: Exception) {
            Log.e("PPTGenerator", "No app found to open PPTX", e)
            Toast.makeText(context, "Install Microsoft PowerPoint or Google Slides to open .pptx files.", Toast.LENGTH_LONG).show()
        }
    }

    fun shareDownloadedFile(context: Context) {
        val uri = exportedFileUri
        if (uri == null) {
            errorMessage = "Please save the presentation first."
            return
        }
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/vnd.openxmlformats-officedocument.presentationml.presentation"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share Presentation"))
        } catch (e: Exception) {
            Log.e("PPTGenerator", "Error sharing PPTX", e)
            Toast.makeText(context, "Unable to share presentation.", Toast.LENGTH_SHORT).show()
        }
    }

    fun clear() {
        slides = emptyList()
        currentTopic = ""
        statusMessage = ""
        errorMessage = ""
        isDownloading = false
        downloadComplete = false
        downloadedFileName = ""
        exportedFileUri = null
        downloadProgress = 0f
    }
}

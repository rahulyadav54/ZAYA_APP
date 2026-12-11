package com.zayaai.app

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.IntentSenderRequest
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import com.google.firebase.auth.FirebaseAuth
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.zayaai.app.ui.theme.ZayaTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

private data class ZayaMathRecord(
    val id: String = UUID.randomUUID().toString(),
    val problem: String,
    val solution: String,
    val mode: String,
    val createdAt: Long = System.currentTimeMillis(),
    val favorite: Boolean = false,
    val imagePath: String? = null
)

private enum class MathMode(val title: String, val guidance: String) {
    QUICK("Quick Answer", "Give the result and a brief explanation."),
    STEPS("Step-by-Step", "Show numbered, detailed steps and explain each one."),
    LEARN("Learn Mode", "Teach a beginner: explain the idea and why each step works."),
    EXAM("Exam Mode", "Write a concise, clean exam-ready solution with working."),
    ALTERNATIVE("Alternative Method", "Solve using a different valid method and explain it.")
}

private enum class MathOperation(val wireId: String, val title: String) {
    AUTO("auto", "Auto detect"),
    SOLVE("solve", "Solve equation"),
    SIMPLIFY("simplify", "Simplify"),
    FACTOR("factor", "Factor"),
    EXPAND("expand", "Expand"),
    DIFFERENTIATE("differentiate", "Differentiate"),
    INTEGRATE("integrate", "Integrate"),
    LIMIT("limit", "Evaluate limit"),
    DETERMINANT("determinant", "Matrix determinant"),
    EVALUATE("evaluate", "Evaluate numeric expression"),
    LAPLACE("laplace", "Laplace transform"),
    SUM("sum", "Summation"),
    PRODUCT("product", "Product"),
    DEFINITE_INTEGRAL("definite_integral", "Definite integral"),
    SOLVE_SYSTEM("solve_system", "Solve equation system"),
    MATRIX_INVERSE("matrix_inverse", "Matrix inverse"),
    EIGENVALUES("eigenvalues", "Eigenvalues (2×2)"),
    EIGENVECTORS("eigenvectors", "Eigenvectors (2×2)"),
    INVERSE_LAPLACE("inverse_laplace", "Inverse Laplace"),
    TUTOR("explain", "Tutor / word problem")
}

@Composable
fun ZayaMathScreen(paddingValues: PaddingValues) {
    val context = LocalContext.current
    val palette = ZayaTheme.colors
    val scope = rememberCoroutineScope()
    var problem by remember { mutableStateOf("") }
    var solution by remember { mutableStateOf("") }
    var solutionVerified by remember { mutableStateOf(false) }
    var selectedMode by remember { mutableStateOf(MathMode.STEPS) }
    var selectedOperation by remember { mutableStateOf(MathOperation.AUTO) }
    var variable by remember { mutableStateOf("x") }
    var targetVariable by remember { mutableStateOf("s") }
    var limitPoint by remember { mutableStateOf("0") }
    var bounds by remember { mutableStateOf("1, 10") }
    var operationMenu by remember { mutableStateOf(false) }
    var answerToCheck by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var ocrReviewRequired by remember { mutableStateOf(false) }
    var saveScanImages by remember { mutableStateOf(false) }
    var stepToExplain by remember { mutableStateOf("") }
    var recent by remember { mutableStateOf(loadMathHistory(context)) }
    var showHistory by remember { mutableStateOf(false) }
    var confirmClearHistory by remember { mutableStateOf(false) }
    var showImage by remember { mutableStateOf<Uri?>(null) }
    var showGraph by remember { mutableStateOf(false) }
    var cameraUri by remember { mutableStateOf<Uri?>(null) }
    var followUp by remember { mutableStateOf("") }

    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
        val uri = cameraUri
        if (captured && uri != null) {
            showImage = uri
            recognizeMathImage(context, uri, { text -> problem = text; solution = ""; ocrReviewRequired = true; notice = "Review and confirm the recognized text before solving." }, { notice = it })
        }
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) cameraUri?.let(takePicture::launch)
        else notice = "Camera permission is needed to take a photo. You can still upload an image or type the problem."
    }
    fun launchCameraFallback() {
        try {
            val file = File(context.cacheDir, "math-${UUID.randomUUID()}.jpg")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            cameraUri = uri
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) takePicture.launch(uri)
            else cameraPermission.launch(Manifest.permission.CAMERA)
        } catch (_: Exception) { notice = "Unable to open the camera. You can upload an image or type the problem." }
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            showImage = uri
            recognizeMathImage(context, uri, { text -> problem = text; solution = ""; ocrReviewRequired = true; notice = "Review and confirm the recognized text before solving." }, { notice = it })
        }
    }
    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            showImage = null
            scope.launch {
                try {
                    val pages = recognizeMathPdf(context, uri)
                    problem = pages
                    solution = ""
                    ocrReviewRequired = true
                    notice = "PDF text is a draft. Review and confirm it before solving. Up to 20 pages are scanned."
                } catch (_: Exception) { notice = "Could not read this PDF. Try a scanned copy or enter the equation manually." }
                finally { busy = false }
            }
        }
    }
    val documentScanLauncher = rememberLauncherForActivityResult(StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val scan = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
            val pages = scan?.pages.orEmpty()
            if (pages.isNotEmpty()) {
                showImage = pages.first().imageUri
                busy = true
                scope.launch {
                    try {
                        problem = withContext(Dispatchers.IO) {
                            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                            try { pages.mapIndexed { index, page -> "Page ${index + 1}:\n${recognizer.process(InputImage.fromFilePath(context, page.imageUri)).await().text}" }.joinToString("\n\n") }
                            finally { recognizer.close() }
                        }
                        solution = ""
                        ocrReviewRequired = true
                        notice = "Review and confirm the scanned text before solving."
                    } catch (_: Exception) { notice = "The scan completed, but its text could not be recognized. You can still edit the equation." }
                    finally { busy = false }
                }
            }
        }
    }
    val documentScanner = remember {
        val options = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(10)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG, GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
        GmsDocumentScanning.getClient(options)
    }
    val previewBitmap = remember(showImage) {
        showImage?.let { uri -> runCatching { decodeMathPreview(context, uri) }.getOrNull() }
    }

    fun makeEngineRequest(question: String): MathEngineRequest? {
        val raw = question.trim()
        val command = when {
            raw.startsWith("solve ", true) -> MathOperation.SOLVE
            raw.startsWith("differentiate ", true) || raw.startsWith("derivative of ", true) -> MathOperation.DIFFERENTIATE
            raw.startsWith("integrate ", true) || raw.startsWith("integral of ", true) -> MathOperation.INTEGRATE
            raw.startsWith("limit ", true) || raw.startsWith("lim ", true) -> MathOperation.LIMIT
            raw.startsWith("factor ", true) -> MathOperation.FACTOR
            raw.startsWith("expand ", true) -> MathOperation.EXPAND
            raw.startsWith("simplify ", true) -> MathOperation.SIMPLIFY
            raw.startsWith("evaluate ", true) || raw.startsWith("calculate ", true) -> MathOperation.EVALUATE
            else -> null
        }
        val cleaned = if (command != null) raw.replace(Regex("(?i)^(solve|differentiate|derivative of|integrate|integral of|limit|lim|factor|expand|simplify|evaluate|calculate)\\s*:?\\s*"), "") else raw
        val simpleEquation = cleaned.matches(Regex("[\\p{L}0-9_+*/^().,=\\-\\[\\]{}×÷−√²³π ]+"))
        val operation = if (selectedOperation != MathOperation.AUTO) selectedOperation else command ?: when {
            !simpleEquation -> MathOperation.TUTOR
            '=' in cleaned -> MathOperation.SOLVE
            cleaned.contains(Regex("[a-zA-Z]")) -> MathOperation.SIMPLIFY
            else -> MathOperation.EVALUATE
        }
        if (operation == MathOperation.AUTO || operation == MathOperation.TUTOR) return null
        return MathEngineRequest(
            operation = operation.wireId,
            expression = if (operation == MathOperation.SOLVE_SYSTEM) "" else cleaned,
            variable = variable.trim().ifBlank { "x" },
            limitPoint = limitPoint.trim().ifBlank { "0" },
            targetVariable = targetVariable.trim().ifBlank { "s" },
            bounds = bounds.trim(),
            equations = if (operation == MathOperation.SOLVE_SYSTEM) question.lines().filter { it.isNotBlank() } else null,
            variables = if (operation == MathOperation.SOLVE_SYSTEM) listOf(variable.trim().ifBlank { "x" }, "y") else null
        )
    }

    fun solve(question: String = problem, instruction: String = selectedMode.guidance, useEngine: Boolean = true, engineOverride: MathEngineRequest? = null, allowRecognized: Boolean = false) {
        if (question.isBlank()) { notice = "Enter or scan a math problem first."; return }
        if (ocrReviewRequired && useEngine && !allowRecognized) { notice = "Review and confirm the recognized equation before solving."; return }
        busy = true
        notice = ""
        scope.launch {
            try {
                val engineRequest = if (useEngine) engineOverride ?: makeEngineRequest(question) else null
                val result = if (!useEngine) {
                    when {
                        instruction.startsWith("Generate a similar", true) -> LocalMathEngine.similar(question)
                        instruction.startsWith("Explain why", true) -> LocalMathEngine.explainStep(question, solution, instruction)
                        else -> LocalMathEngine.explainStep(question, solution, instruction)
                    }
                } else {
                    LocalMathEngine.solve(
                        raw = question,
                        operation = engineRequest?.operation ?: "explain",
                        variable = engineRequest?.variable ?: variable,
                        limitPoint = engineRequest?.limitPoint ?: limitPoint,
                        bounds = engineRequest?.bounds ?: bounds,
                        candidateAnswer = engineRequest?.candidateAnswer ?: answerToCheck,
                        equations = engineRequest?.equations ?: emptyList()
                    )
                }
                solution = result.solution
                solutionVerified = result.verified
                val recordId = UUID.randomUUID().toString()
                val imagePath = if (saveScanImages && showImage != null) saveMathImage(context, showImage!!, recordId) else null
                val record = ZayaMathRecord(id = recordId, problem = question, solution = result.solution, mode = selectedMode.title, imagePath = imagePath)
                recent = listOf(record) + recent.filterNot { it.problem == question }.take(49)
                persistMathHistory(context, recent)
            } catch (e: Exception) {
                solution = ""
                solutionVerified = false
                notice = e.message?.takeIf { it.isNotBlank() } ?: "Could not solve this problem. Check your connection and try again."
            } finally { busy = false }
        }
    }

    Column(
        Modifier.fillMaxSize().background(palette.background).padding(paddingValues)
            .verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("ZAYA Math", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                Text("Scan. Understand. Solve. Learn.", style = MaterialTheme.typography.bodyMedium, color = palette.textSecondary)
            }
            IconButton(onClick = { recent = loadMathHistory(context); showHistory = true }) {
                Icon(Icons.Rounded.History, contentDescription = "Solution history", tint = palette.primary)
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MathAction("Scan / crop", Icons.Rounded.CameraAlt, Modifier.weight(1f)) {
                try {
                    documentScanner.getStartScanIntent(context as Activity)
                        .addOnSuccessListener { intentSender -> documentScanLauncher.launch(IntentSenderRequest.Builder(intentSender).build()) }
                        .addOnFailureListener { launchCameraFallback() }
                } catch (_: Exception) { launchCameraFallback() }
            }
            MathAction("Upload image", Icons.Rounded.UploadFile, Modifier.weight(1f)) { pickImage.launch("image/*") }
        }
        OutlinedButton(onClick = { pdfPicker.launch(arrayOf("application/pdf")) }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.PictureAsPdf, null); Spacer(Modifier.width(7.dp)); Text("Import scanned PDF")
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Enter or review your problem", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
            OutlinedTextField(
                value = problem, onValueChange = { problem = it; solution = ""; solutionVerified = false; ocrReviewRequired = false },
                placeholder = { Text("Example: Solve x² - 5x + 6 = 0") },
                modifier = Modifier.fillMaxWidth().heightIn(min = 118.dp),
                shape = RoundedCornerShape(16.dp), colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.primary, unfocusedBorderColor = palette.border,
                    focusedTextColor = palette.textPrimary, unfocusedTextColor = palette.textPrimary,
                    cursorColor = palette.primary
                )
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf("√", "²", "^", "π", "÷", "×", "≤", "∫", "d/dx", "θ").forEach { symbol ->
                    Text(symbol, Modifier.clip(RoundedCornerShape(9.dp)).background(palette.surfaceVariant).clickable { problem += symbol }.padding(horizontal = 10.dp, vertical = 8.dp), color = palette.textPrimary)
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Problem type", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
            Box {
                OutlinedButton(onClick = { operationMenu = true }) { Text(selectedOperation.title); Icon(Icons.Rounded.ArrowDropDown, null) }
                DropdownMenu(expanded = operationMenu, onDismissRequest = { operationMenu = false }) {
                    MathOperation.entries.forEach { op -> DropdownMenuItem(text = { Text(op.title) }, onClick = { selectedOperation = op; operationMenu = false }) }
                }
            }
            if (selectedOperation in setOf(MathOperation.SOLVE, MathOperation.SOLVE_SYSTEM, MathOperation.SIMPLIFY, MathOperation.FACTOR, MathOperation.EXPAND, MathOperation.DIFFERENTIATE, MathOperation.INTEGRATE, MathOperation.DEFINITE_INTEGRAL, MathOperation.LIMIT, MathOperation.LAPLACE, MathOperation.INVERSE_LAPLACE, MathOperation.SUM, MathOperation.PRODUCT)) {
                OutlinedTextField(value = variable, onValueChange = { variable = it.take(1) }, label = { Text("Variable") }, singleLine = true, modifier = Modifier.width(150.dp))
            }
            if (selectedOperation in setOf(MathOperation.DEFINITE_INTEGRAL, MathOperation.SUM, MathOperation.PRODUCT)) {
                OutlinedTextField(value = bounds, onValueChange = { bounds = it }, label = { Text("Lower, upper bounds") }, singleLine = true, modifier = Modifier.width(230.dp))
            }
            if (selectedOperation == MathOperation.LIMIT) {
                OutlinedTextField(value = limitPoint, onValueChange = { limitPoint = it }, label = { Text("As variable approaches") }, singleLine = true, modifier = Modifier.width(230.dp))
            }
            if (selectedOperation in setOf(MathOperation.LAPLACE, MathOperation.INVERSE_LAPLACE)) {
                OutlinedTextField(value = targetVariable, onValueChange = { targetVariable = it.take(1) }, label = { Text("Transform variable") }, singleLine = true, modifier = Modifier.width(190.dp))
            }
            if (selectedOperation == MathOperation.SOLVE_SYSTEM) {
                Text("Enter one equation per line, such as x+y=3 and x-y=1.", color = palette.textSecondary, style = MaterialTheme.typography.bodySmall)
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Solution style", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MathMode.entries.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { mode ->
                            FilterChip(selected = selectedMode == mode, onClick = { selectedMode = mode }, label = { Text(mode.title, maxLines = 1) })
                        }
                    }
                }
            }
        }

        Button(onClick = { solve() }, enabled = !busy && problem.isNotBlank(), modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else Icon(Icons.Rounded.AutoAwesome, contentDescription = null)
            Spacer(Modifier.width(8.dp)); Text(if (busy) "Working through it…" else "Solve problem")
        }
        OutlinedButton(onClick = { showGraph = !showGraph }, enabled = problem.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.ShowChart, null); Spacer(Modifier.width(7.dp)); Text(if (showGraph) "Hide graph" else "Plot function")
        }
        if (showGraph) ZayaMathGraph(problem)
        if (notice.isNotBlank()) Text(notice, color = palette.warning, style = MaterialTheme.typography.bodySmall)

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Save scan images with history", color = palette.textSecondary, style = MaterialTheme.typography.bodySmall)
            Switch(checked = saveScanImages, onCheckedChange = { saveScanImages = it })
        }

        showImage?.let { uri ->
            previewBitmap?.let { androidx.compose.foundation.Image(it.asImageBitmap(), contentDescription = "Uploaded math problem", modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp).clip(RoundedCornerShape(14.dp)), contentScale = ContentScale.Fit) }
            if (ocrReviewRequired) {
                Text("OCR is a draft. Check signs, exponents, fractions, and every symbol.", color = palette.warning, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { ocrReviewRequired = false; notice = "Expression confirmed. Solving locally…"; solve(allowRecognized = true) }) { Text("Confirm and solve locally") }
            }
        }

        if (solution.isNotBlank()) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(palette.cardBackground).border(1.dp, palette.border, RoundedCornerShape(20.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Solution · ${selectedMode.title}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = palette.textPrimary)
                MarkdownText(solution, color = palette.textPrimary)
                Text(if (solutionVerified) "Local solution verified." else "Local explanation; this result was not marked verified.", style = MaterialTheme.typography.bodySmall, color = if (solutionVerified) palette.success else palette.textSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { copyMath(context, solution); notice = "Solution copied." }) { Icon(Icons.Rounded.ContentCopy, null); Spacer(Modifier.width(5.dp)); Text("Copy") }
                    OutlinedButton(onClick = { shareMath(context, problem, solution) }) { Icon(Icons.Rounded.Share, null); Spacer(Modifier.width(5.dp)); Text("Share") }
                    OutlinedButton(onClick = { solve(instruction = "Explain this step in more detail: $solution", useEngine = false) }) { Text("Explain this") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = stepToExplain, onValueChange = { stepToExplain = it }, label = { Text("Step to explain") }, modifier = Modifier.weight(1f), singleLine = true)
                    TextButton(onClick = { if (stepToExplain.isNotBlank()) solve("Problem: $problem\nSolution: $solution\nExplain only this step: $stepToExplain", "Explain this solution step for a beginner.", useEngine = false) }, enabled = stepToExplain.isNotBlank()) { Text("Explain") }
                }
                TextButton(onClick = { solve("Problem: $problem\nSolution: $solution", "Explain why the formula used here applies and describe its assumptions.", useEngine = false) }) { Text("Why this formula?") }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = answerToCheck, onValueChange = { answerToCheck = it }, label = { Text("Your answer") }, modifier = Modifier.weight(1f), singleLine = true)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { solve(instruction = "Show another valid method. ${selectedMode.guidance}", useEngine = false) }) { Text("Another method") }
                    OutlinedButton(onClick = {
                        val request = MathEngineRequest("check_answer", problem, variable = variable, candidateAnswer = answerToCheck)
                        solve(problem, "Check the student's answer using substitution, then explain any error.", engineOverride = request)
                    }, enabled = answerToCheck.isNotBlank()) { Text("Check answer") }
                }
                OutlinedButton(onClick = { solve("Create a similar practice problem to this: $problem", "Generate a similar practice question, let the student try first, then provide a separate answer key.", useEngine = false) }) { Text("Give me a similar problem") }
                OutlinedTextField(value = followUp, onValueChange = { followUp = it }, label = { Text("Ask a follow-up") }, modifier = Modifier.fillMaxWidth())
                TextButton(onClick = { val q = followUp.trim(); if (q.isNotEmpty()) { solve("Current problem: $problem\nCurrent solution: $solution\nStudent asks: $q", "Answer this follow-up in context.", useEngine = false); followUp = "" } }) { Text("Ask ZAYA Math") }
            }
        }

        Text("Popular topics", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Algebra", "Calculus", "Trigonometry").forEach { topic ->
                SuggestionChip(onClick = { problem = "Help me solve a $topic problem: " }, label = { Text(topic) })
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Matrices", "Statistics", "Engineering").forEach { topic ->
                SuggestionChip(onClick = { problem = "Help me solve a $topic problem: " }, label = { Text(topic) })
            }
        }
        if (recent.isNotEmpty()) {
            Text("Recent problems", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = palette.textPrimary)
            recent.take(3).forEach { record ->
                Text(record.problem, Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(palette.surface).clickable { problem = record.problem; solution = record.solution }.padding(12.dp), color = palette.textPrimary, maxLines = 2)
            }
        }
    }

    if (showHistory) {
        AlertDialog(
            onDismissRequest = { showHistory = false },
            title = {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Math history", Modifier.weight(1f))
                    IconButton(onClick = { confirmClearHistory = true }, enabled = recent.isNotEmpty()) {
                        Icon(Icons.Rounded.DeleteSweep, "Delete all history", tint = palette.error)
                    }
                }
            },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (recent.isEmpty()) Text("Your solved problems will appear here.")
                    recent.forEach { record ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).clickable { problem = record.problem; solution = record.solution; showImage = record.imagePath?.let { Uri.fromFile(File(it)) }; ocrReviewRequired = false; showHistory = false }) {
                                Text(record.problem, maxLines = 2, color = palette.textPrimary)
                                Text(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(record.createdAt)), style = MaterialTheme.typography.labelSmall, color = palette.textSecondary)
                            }
                            IconButton(onClick = { recent = recent.map { if (it.id == record.id) it.copy(favorite = !it.favorite) else it }; persistMathHistory(context, recent) }) { Icon(if (record.favorite) Icons.Rounded.Star else Icons.Rounded.StarOutline, "Favorite", tint = palette.primary) }
                            IconButton(onClick = { record.imagePath?.let { File(it).delete() }; recent = recent.filterNot { it.id == record.id }; persistMathHistory(context, recent) }) { Icon(Icons.Rounded.DeleteOutline, "Delete", tint = palette.error) }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showHistory = false }) { Text("Done") } },
            dismissButton = { TextButton(onClick = { recent = recent.filter { it.favorite }; persistMathHistory(context, recent) }) { Text("Keep favorites") } },
            containerColor = palette.dialogBackground
        )
    }
    if (confirmClearHistory) {
        AlertDialog(
            onDismissRequest = { confirmClearHistory = false },
            title = { Text("Delete all math history?") },
            text = { Text("This deletes saved solutions and any scan images you chose to keep.") },
            confirmButton = {
                TextButton(onClick = {
                    recent.forEach { record -> record.imagePath?.let { File(it).delete() } }
                    recent = emptyList()
                    persistMathHistory(context, recent)
                    confirmClearHistory = false
                }) { Text("Delete all", color = palette.error) }
            },
            dismissButton = { TextButton(onClick = { confirmClearHistory = false }) { Text("Cancel") } },
            containerColor = palette.dialogBackground
        )
    }
}

@Composable
private fun MathAction(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    val palette = ZayaTheme.colors
    OutlinedButton(onClick = onClick, modifier = modifier.height(54.dp), shape = RoundedCornerShape(14.dp)) {
        Icon(icon, contentDescription = null, tint = palette.primary); Spacer(Modifier.width(6.dp)); Text(title)
    }
}

private fun recognizeMathImage(context: Context, uri: Uri, onText: (String) -> Unit, onError: (String) -> Unit) {
    kotlinx.coroutines.MainScope().launch {
        try {
            val text = withContext(Dispatchers.IO) {
                val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                val scaledUri = resizeMathImage(context, uri)
                try { recognizer.process(InputImage.fromFilePath(context, scaledUri)).await().text }
                finally {
                    recognizer.close()
                    if (scaledUri != uri) File(context.cacheDir, scaledUri.lastPathSegment.orEmpty()).delete()
                }
            }
            if (text.isBlank()) onError("No text detected. Try a clearer, well-lit photo or type the equation.") else onText(text)
        } catch (_: Exception) { onError("Could not read this image. Try another photo or type the equation.") }
    }
}

private fun decodeMathPreview(context: Context, uri: Uri): android.graphics.Bitmap? {
    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (bounds.outWidth / sample > 1800 || bounds.outHeight / sample > 1800) sample *= 2
    val options = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
    return context.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, options) }
}

private suspend fun recognizeMathPdf(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
    val descriptor = context.contentResolver.openFileDescriptor(uri, "r")
        ?: throw IllegalArgumentException("This PDF could not be opened.")
    descriptor.use { pfd ->
        android.graphics.pdf.PdfRenderer(pfd).use { renderer ->
            if (renderer.pageCount == 0) throw IllegalArgumentException("The PDF has no pages.")
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            try {
                (0 until minOf(renderer.pageCount, 20)).map { index ->
                    renderer.openPage(index).use { page ->
                        val scale = minOf(1800f / page.width, 1800f / page.height, 1.5f)
                        val bitmap = android.graphics.Bitmap.createBitmap(
                            (page.width * scale).toInt().coerceAtLeast(1),
                            (page.height * scale).toInt().coerceAtLeast(1),
                            android.graphics.Bitmap.Config.ARGB_8888
                        )
                        val matrix = android.graphics.Matrix().apply { setScale(scale, scale) }
                        page.render(bitmap, null, matrix, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        try { "Page ${index + 1}:\n${recognizer.process(InputImage.fromBitmap(bitmap, 0)).await().text}" }
                        finally { bitmap.recycle() }
                    }
                }.joinToString("\n\n")
            } finally { recognizer.close() }
        }
    }
}

private fun resizeMathImage(context: Context, source: Uri): Uri {
    val bitmap = decodeMathPreview(context, source) ?: return source
    val target = File(context.cacheDir, "zaya-math-ocr-${UUID.randomUUID()}.jpg")
    target.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) }
    bitmap.recycle()
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", target)
}

private fun mathPrefs(context: Context) = context.getSharedPreferences("zaya_math_history_v1", Context.MODE_PRIVATE)
private fun mathUserKey(): String = FirebaseAuth.getInstance().currentUser?.uid?.let { "solved_$it" } ?: "solved_guest"
private fun loadMathHistory(context: Context): List<ZayaMathRecord> {
    val raw = mathPrefs(context).getString(mathUserKey(), null) ?: return emptyList()
    val type = TypeToken.getParameterized(List::class.java, ZayaMathRecord::class.java).type
    return runCatching { Gson().fromJson<List<ZayaMathRecord>>(raw, type) ?: emptyList() }.getOrDefault(emptyList())
}
private fun persistMathHistory(context: Context, records: List<ZayaMathRecord>) {
    mathPrefs(context).edit().putString(mathUserKey(), Gson().toJson(records.take(50))).apply()
}
private fun copyMath(context: Context, text: String) {
    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("ZAYA Math solution", text))
}

private fun shareMath(context: Context, problem: String, solution: String) {
    val share = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "ZAYA Math solution")
        putExtra(Intent.EXTRA_TEXT, "Problem:\n$problem\n\nSolution:\n$solution")
    }
    context.startActivity(Intent.createChooser(share, "Share math solution"))
}

private fun saveMathImage(context: Context, uri: Uri, id: String): String? = runCatching {
    val dir = File(context.filesDir, "math_history").apply { mkdirs() }
    val target = File(dir, "$id.jpg")
    val input = context.contentResolver.openInputStream(uri) ?: return null
    input.use { stream -> target.outputStream().use { stream.copyTo(it) } }
    target.absolutePath
}.getOrNull()

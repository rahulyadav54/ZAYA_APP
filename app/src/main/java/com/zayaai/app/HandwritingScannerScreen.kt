package com.zayaai.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import java.io.File

@Composable
fun HandwritingScannerScreen(
    viewModel: HandwritingScannerViewModel,
    paddingValues: PaddingValues
) {
    val context = LocalContext.current
    var activeResultTab by remember { mutableStateOf(0) } // 0 = Extracted Text, 1 = Original Image
    var cameraUri by remember { mutableStateOf<Uri?>(null) }

    LaunchedEffect(Unit) {
        viewModel.loadHistory(context)
    }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val uri = cameraUri
        if (success && uri != null) {
            viewModel.processImages(context, listOf(uri))
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            val file = File(context.cacheDir, "hw_cam_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            cameraUri = uri
            cameraLauncher.launch(uri)
        } else {
            Toast.makeText(context, "Camera permission is required to scan handwritten notes.", Toast.LENGTH_SHORT).show()
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.processImages(context, uris)
        }
    }

    val pdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            viewModel.processPdf(context, uri)
        }
    }

    val primaryPurple = Color(0xFFC65A32)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        // ─── Header ───
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(primaryPurple.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Draw, contentDescription = null, tint = primaryPurple)
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    "AI ZAYA Handwriting Scanner",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                )
                Text(
                    "Transform your handwritten notes into digital text.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // ─── Action Cards (2x2 Grid) ───
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HandwritingActionCard(
                title = "Scan with Camera",
                icon = Icons.Rounded.CameraAlt,
                accent = primaryPurple,
                modifier = Modifier.weight(1f),
                onClick = {
                    viewModel.selectedMode = HandwritingMode.TEXT
                    if (androidx.core.content.ContextCompat.checkSelfPermission(
                            context,
                            android.Manifest.permission.CAMERA
                        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                    ) {
                        val file = File(context.cacheDir, "hw_cam_${System.currentTimeMillis()}.jpg")
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                        cameraUri = uri
                        cameraLauncher.launch(uri)
                    } else {
                        cameraPermissionLauncher.launch(android.Manifest.permission.CAMERA)
                    }
                }
            )
            HandwritingActionCard(
                title = "Upload Image",
                icon = Icons.Rounded.Image,
                accent = primaryPurple,
                modifier = Modifier.weight(1f),
                onClick = {
                    viewModel.selectedMode = HandwritingMode.TEXT
                    galleryLauncher.launch("image/*")
                }
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            HandwritingActionCard(
                title = "Upload PDF",
                icon = Icons.Rounded.PictureAsPdf,
                accent = primaryPurple,
                modifier = Modifier.weight(1f),
                onClick = {
                    viewModel.selectedMode = HandwritingMode.TEXT
                    pdfLauncher.launch(arrayOf("application/pdf"))
                }
            )
            HandwritingActionCard(
                title = "Math Recognition",
                icon = Icons.Rounded.Functions,
                accent = Color(0xFFE88A63),
                modifier = Modifier.weight(1f),
                onClick = {
                    viewModel.selectedMode = HandwritingMode.MATH
                    galleryLauncher.launch("image/*")
                }
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        // ─── Language & Enhance Controls ───
        Text("Language", style = MaterialTheme.typography.labelLarge, color = primaryPurple)
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HandwritingLanguage.entries.forEach { lang ->
                FilterChip(
                    selected = viewModel.selectedLanguage == lang,
                    onClick = { viewModel.selectedLanguage = lang },
                    label = {
                        Text(if (lang.supported) lang.label else "${lang.label} (Soon)")
                    }
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Enhance Contrast & Grayscale", style = MaterialTheme.typography.bodyMedium)
            Switch(
                checked = viewModel.enhanceImage,
                onCheckedChange = { viewModel.enhanceImage = it }
            )
        }

        // ─── Processing Indicator ───
        if (viewModel.isProcessing) {
            Spacer(modifier = Modifier.height(12.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(viewModel.processingStage, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { viewModel.processingProgress },
                        modifier = Modifier.fillMaxWidth(),
                        color = primaryPurple
                    )
                }
            }
        }

        // ─── Error Banner ───
        if (viewModel.errorMessage.isNotBlank()) {
            Spacer(modifier = Modifier.height(12.dp))
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = viewModel.errorMessage,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        // ─── Recognition Results & Editor ───
        if (viewModel.extractedText.isNotBlank()) {
            Spacer(modifier = Modifier.height(16.dp))
            TabRow(selectedTabIndex = activeResultTab) {
                Tab(selected = activeResultTab == 0, onClick = { activeResultTab = 0 }, text = { Text("Extracted Text") })
                Tab(selected = activeResultTab == 1, onClick = { activeResultTab = 1 }, text = { Text("Original Image") })
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (activeResultTab == 0) {
                val words = viewModel.extractedText.trim().split(Regex("\\s+")).filter { it.isNotBlank() }.size
                val chars = viewModel.extractedText.length
                Text(
                    "$words words  •  $chars chars  •  ${viewModel.pageCount} page(s)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedTextField(
                    value = viewModel.extractedText,
                    onValueChange = { viewModel.extractedText = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp),
                    shape = RoundedCornerShape(14.dp)
                )
                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Handwriting", viewModel.extractedText))
                            Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Copy")
                    }
                    OutlinedButton(
                        onClick = {
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, viewModel.extractedText)
                            }
                            context.startActivity(Intent.createChooser(share, "Share Text"))
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Share")
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { viewModel.exportAs(context, "txt") },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = primaryPurple)
                    ) { Text("TXT", color = Color.White) }
                    Button(
                        onClick = { viewModel.exportAs(context, "docx") },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = primaryPurple)
                    ) { Text("DOCX", color = Color.White) }
                    Button(
                        onClick = { viewModel.exportAs(context, "pdf") },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = primaryPurple)
                    ) { Text("PDF", color = Color.White) }
                }
            } else {
                val bmp = viewModel.previewBitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Original Handwritten Page",
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp)
                            .clip(RoundedCornerShape(14.dp)),
                        contentScale = ContentScale.Fit
                    )
                } else {
                    Text("No image preview available.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // ─── Recent Scans ───
        if (viewModel.history.isNotEmpty()) {
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                "Recent Scans",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
            Spacer(modifier = Modifier.height(8.dp))
            viewModel.history.forEach { rec ->
                Card(
                    onClick = { viewModel.openHistoryItem(rec) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(rec.title, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${rec.language} • ${rec.pageCount} page(s)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { viewModel.deleteHistoryItem(context, rec.id) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HandwritingActionCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = modifier.border(1.dp, accent.copy(alpha = 0.25f), RoundedCornerShape(14.dp)),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = accent)
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

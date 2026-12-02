package com.zayaai.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zayaai.app.ui.theme.NeonCyan
import com.zayaai.app.ui.theme.NeonPurple

@Composable
fun PPTGeneratorScreen(viewModel: PPTGeneratorViewModel, paddingValues: PaddingValues) {
    val context = LocalContext.current
    var topic by remember { mutableStateOf("") }
    var slideCount by remember { mutableStateOf("10") }
    var showAdvanced by remember { mutableStateOf(false) }
    var editingSlideIndex by remember { mutableStateOf<Int?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
            .padding(16.dp)
            .verticalScroll(rememberScrollState())
    ) {
        // ─── Header ───
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Rounded.Slideshow,
                contentDescription = null,
                tint = NeonCyan,
                modifier = Modifier.size(28.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                "AI Presentation Generator",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            "Create designer-grade PowerPoint (.pptx) decks with AI",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(16.dp))

        // ─── Topic Input ───
        Text("Presentation Topic", style = MaterialTheme.typography.titleSmall, color = NeonCyan)
        Spacer(modifier = Modifier.height(6.dp))
        OutlinedTextField(
            value = topic,
            onValueChange = { topic = it },
            placeholder = { Text("e.g. Artificial Intelligence, Climate Solutions...") },
            modifier = Modifier
                .fillMaxWidth()
                .height(100.dp),
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = NeonCyan,
                unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
            )
        )

        Spacer(modifier = Modifier.height(12.dp))

        // ─── Slide Count & Advanced Toggle ───
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Slides:", style = MaterialTheme.typography.titleSmall, color = NeonCyan)
                Spacer(modifier = Modifier.width(8.dp))
                OutlinedTextField(
                    value = slideCount,
                    onValueChange = { if (it.all { c -> c.isDigit() } && it.length <= 2) slideCount = it },
                    modifier = Modifier.width(76.dp),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )
            }
            TextButton(onClick = { showAdvanced = !showAdvanced }) {
                Icon(
                    imageVector = if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.Tune,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(if (showAdvanced) "Hide Settings" else "Advanced Settings")
            }
        }

        // ─── Theme Selector (10 Themes) ───
        Spacer(modifier = Modifier.height(10.dp))
        Text("Presentation Theme", style = MaterialTheme.typography.titleSmall, color = NeonCyan)
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PresentationTheme.entries.forEach { theme ->
                val isSelected = viewModel.selectedTheme == theme
                val primaryColor = Color(android.graphics.Color.parseColor("#${theme.primaryHex}"))
                val bgColor = Color(android.graphics.Color.parseColor("#${theme.bgHex}"))
                FilterChip(
                    selected = isSelected,
                    onClick = { viewModel.selectedTheme = theme },
                    label = { Text(theme.displayName, maxLines = 1) },
                    leadingIcon = {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(primaryColor)
                                .border(1.dp, bgColor, CircleShape)
                        )
                    }
                )
            }
        }

        // ─── Advanced Settings ───
        AnimatedVisibility(visible = showAdvanced) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Audience", style = MaterialTheme.typography.labelLarge, color = NeonCyan)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("Students", "Professionals", "Business", "General").forEach { aud ->
                        FilterChip(
                            selected = viewModel.selectedAudience == aud,
                            onClick = { viewModel.selectedAudience = aud },
                            label = { Text(aud) }
                        )
                    }
                }

                Text("Content Depth", style = MaterialTheme.typography.labelLarge, color = NeonCyan)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Simple", "Detailed", "Advanced").forEach { depth ->
                        FilterChip(
                            selected = viewModel.selectedDepth == depth,
                            onClick = { viewModel.selectedDepth = depth },
                            label = { Text(depth) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Include Speaker Notes", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = viewModel.includeSpeakerNotes,
                        onCheckedChange = { viewModel.includeSpeakerNotes = it }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // ─── Generate Button ───
        Button(
            onClick = {
                val count = slideCount.toIntOrNull() ?: 10
                viewModel.generatePresentation(topic, count)
            },
            enabled = !viewModel.isGenerating && topic.isNotBlank(),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = NeonPurple)
        ) {
            if (viewModel.isGenerating) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = Color.White,
                    strokeWidth = 2.dp
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(viewModel.statusMessage.ifBlank { "Generating..." }, color = Color.White)
            } else {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = Color.White)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    if (viewModel.slides.isEmpty()) "Generate Presentation" else "Regenerate Presentation",
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // ─── Status / Error Banner ───
        if (viewModel.errorMessage.isNotBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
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
        } else if (viewModel.statusMessage.isNotBlank() && !viewModel.isGenerating) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = viewModel.statusMessage,
                color = NeonCyan,
                style = MaterialTheme.typography.bodySmall
            )
        }

        // ─── Slide Preview & Editing ───
        AnimatedVisibility(visible = viewModel.slides.isNotEmpty(), enter = fadeIn()) {
            val slides = viewModel.slides
            val idx = viewModel.selectedPreviewIndex.coerceIn(0, (slides.size - 1).coerceAtLeast(0))
            val currentSlide = slides.getOrNull(idx)

            if (currentSlide != null) {
                val theme = viewModel.selectedTheme
                val bgCol = Color(android.graphics.Color.parseColor("#${theme.bgHex}"))
                val surfaceCol = Color(android.graphics.Color.parseColor("#${theme.surfaceHex}"))
                val primaryCol = Color(android.graphics.Color.parseColor("#${theme.primaryHex}"))
                val titleCol = Color(android.graphics.Color.parseColor("#${theme.titleTextHex}"))
                val bodyCol = Color(android.graphics.Color.parseColor("#${theme.bodyTextHex}"))

                Column(modifier = Modifier.padding(top = 18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Slide Preview (${idx + 1} / ${slides.size})",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        AssistChip(
                            onClick = {},
                            label = { Text(currentSlide.layout.displayName, fontSize = 11.sp) }
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // 16:9 Themed Slide Card
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 210.dp)
                            .border(1.5.dp, primaryCol.copy(alpha = 0.6f), RoundedCornerShape(14.dp)),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = bgCol)
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .background(primaryCol)
                            )
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(
                                    text = currentSlide.title,
                                    color = titleCol,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 17.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(surfaceCol)
                                        .padding(12.dp)
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        currentSlide.bullets.forEach { bullet ->
                                            Text(
                                                text = "•  $bullet",
                                                color = bodyCol,
                                                fontSize = 13.sp,
                                                lineHeight = 18.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Slide Navigation & Edit Controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconButton(
                                onClick = { viewModel.selectedPreviewIndex = (idx - 1).coerceAtLeast(0) },
                                enabled = idx > 0
                            ) {
                                Icon(Icons.Rounded.ArrowBack, contentDescription = "Previous")
                            }
                            IconButton(
                                onClick = { viewModel.selectedPreviewIndex = (idx + 1).coerceAtMost(slides.lastIndex) },
                                enabled = idx < slides.lastIndex
                            ) {
                                Icon(Icons.Rounded.ArrowForward, contentDescription = "Next")
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            IconButton(onClick = { viewModel.moveSlideUp(idx) }, enabled = idx > 0) {
                                Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move Up")
                            }
                            IconButton(onClick = { viewModel.moveSlideDown(idx) }, enabled = idx < slides.lastIndex) {
                                Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move Down")
                            }
                            IconButton(onClick = { editingSlideIndex = idx }) {
                                Icon(Icons.Rounded.Edit, contentDescription = "Edit Slide", tint = NeonCyan)
                            }
                            IconButton(onClick = { viewModel.regenerateSingleSlide(idx) }) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Regenerate Slide", tint = NeonPurple)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // ─── Export / Download / Open / Share ───
                    Button(
                        onClick = { viewModel.exportAndDownloadPPTX(context) },
                        enabled = !viewModel.isDownloading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = NeonCyan)
                    ) {
                        if (viewModel.isDownloading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = Color.Black,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Creating PPTX...", color = Color.Black, fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.Rounded.Download, contentDescription = null, tint = Color.Black)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Download PowerPoint (.pptx)", color = Color.Black, fontWeight = FontWeight.Bold)
                        }
                    }

                    if (viewModel.downloadComplete) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = { viewModel.openDownloadedFile(context) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Open PPTX")
                            }
                            OutlinedButton(
                                onClick = { viewModel.shareDownloadedFile(context) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Share")
                            }
                        }
                    }
                }
            }
        }
    }

    // ─── Edit Slide Dialog ───
    val editIdx = editingSlideIndex
    if (editIdx != null && editIdx in viewModel.slides.indices) {
        val target = viewModel.slides[editIdx]
        var editTitle by remember(editIdx) { mutableStateOf(target.title) }
        var editBulletsText by remember(editIdx) { mutableStateOf(target.bullets.joinToString("\n")) }

        AlertDialog(
            onDismissRequest = { editingSlideIndex = null },
            title = { Text("Edit Slide ${editIdx + 1}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = editTitle,
                        onValueChange = { editTitle = it },
                        label = { Text("Slide Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editBulletsText,
                        onValueChange = { editBulletsText = it },
                        label = { Text("Bullets (one per line)") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(150.dp)
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val bullets = editBulletsText.lines().map { it.trim() }.filter { it.isNotBlank() }
                    viewModel.updateSlide(editIdx, editTitle, bullets)
                    editingSlideIndex = null
                }) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingSlideIndex = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

package com.zayaai.app

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun PredictiveAnalyticsScreen(
    viewModel: PredictiveAnalyticsViewModel,
    paddingValues: PaddingValues
) {
    val context = LocalContext.current
    val primaryPurple = Color(0xFFC65A32)

    LaunchedEffect(Unit) {
        viewModel.loadProjects(context)
    }

    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val name = FileProcessingUtils.getFileNameFromUri(context, uri) ?: "dataset.csv"
            viewModel.loadCsv(context, uri, name)
        }
    }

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
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(primaryPurple.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Analytics, contentDescription = null, tint = primaryPurple)
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    "Predictive Analytics Studio",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                )
                Text(
                    "Turn Your Data Into Intelligent Predictions.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // ─── Upload CSV Card ───
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, primaryPurple.copy(alpha = 0.25f), RoundedCornerShape(16.dp)),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.Rounded.CloudUpload, contentDescription = null, tint = primaryPurple, modifier = Modifier.size(32.dp))
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    if (viewModel.datasetName.isBlank()) "Upload CSV Dataset" else viewModel.datasetName,
                    fontWeight = FontWeight.Bold
                )
                if (viewModel.rows.isNotEmpty()) {
                    Text(
                        "${viewModel.rows.size} rows • ${viewModel.headers.size} columns • ${viewModel.duplicateCount} duplicates",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { csvLauncher.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "*/*")) },
                        colors = ButtonDefaults.buttonColors(containerColor = primaryPurple)
                    ) {
                        Text("Select CSV", color = Color.White)
                    }
                    if (viewModel.rows.isNotEmpty()) {
                        OutlinedButton(onClick = { viewModel.cleanDataset() }) {
                            Text("Clean Data")
                        }
                    }
                }
            }
        }

        if (viewModel.errorMessage.isNotBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    viewModel.errorMessage,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        // ─── ML Task & Training ───
        if (viewModel.rows.isNotEmpty()) {
            Spacer(modifier = Modifier.height(16.dp))
            Text("Select ML Task", style = MaterialTheme.typography.titleSmall, color = primaryPurple)
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MLTaskType.entries.forEach { task ->
                    FilterChip(
                        selected = viewModel.selectedTask == task,
                        onClick = { viewModel.selectedTask = task },
                        label = { Text(task.label) }
                    )
                }
            }

            if (viewModel.selectedTask != MLTaskType.CLUSTERING) {
                Spacer(modifier = Modifier.height(10.dp))
                Text("Target Column", style = MaterialTheme.typography.labelLarge)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    viewModel.headers.forEach { col ->
                        FilterChip(
                            selected = viewModel.selectedTarget == col,
                            onClick = {
                                viewModel.selectedTarget = col
                                viewModel.selectedFeatures = viewModel.selectedFeatures - col
                            },
                            label = { Text(col) }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = { viewModel.trainModel(context) },
                enabled = !viewModel.isTraining,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = primaryPurple)
            ) {
                if (viewModel.isTraining) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(viewModel.trainingStage.ifBlank { "Training..." }, color = Color.White)
                } else {
                    Text("Train ${viewModel.selectedTask.label} Model", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }

        // ─── Evaluation Metrics & Prediction ───
        if (viewModel.metricsSummary.isNotEmpty()) {
            Spacer(modifier = Modifier.height(16.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Model Evaluation", fontWeight = FontWeight.Bold, color = primaryPurple)
                    viewModel.metricsSummary.forEach { (k, v) ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(k, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(v, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(onClick = { viewModel.exportReportCsv(context) }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Export Report CSV")
                    }
                }
            }

            // Prediction Form
            val featList = viewModel.selectedFeatures.toList()
            if (featList.isNotEmpty() && viewModel.selectedTask != MLTaskType.FORECASTING) {
                Spacer(modifier = Modifier.height(12.dp))
                var inputs by remember(featList) { mutableStateOf(List(featList.size) { "" }) }
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Predict New Sample", fontWeight = FontWeight.Bold)
                        featList.forEachIndexed { idx, name ->
                            OutlinedTextField(
                                value = inputs.getOrElse(idx) { "" },
                                onValueChange = { v -> inputs = inputs.toMutableList().also { it[idx] = v } },
                                label = { Text(name) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        Button(
                            onClick = { viewModel.predictSingle(inputs) },
                            colors = ButtonDefaults.buttonColors(containerColor = primaryPurple),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Run Prediction", color = Color.White)
                        }
                        if (viewModel.predictionOutput.isNotBlank()) {
                            Text(viewModel.predictionOutput, fontWeight = FontWeight.Bold, color = primaryPurple)
                        }
                    }
                }
            }
        }

        // ─── Recent Projects ───
        if (viewModel.recentProjects.isNotEmpty()) {
            Spacer(modifier = Modifier.height(20.dp))
            Text("Recent ML Projects", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(8.dp))
            viewModel.recentProjects.forEach { proj ->
                Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), shape = RoundedCornerShape(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${proj.datasetName} (${proj.taskType})", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(
                                "${proj.primaryMetricLabel}: ${proj.primaryMetricValue}",
                                style = MaterialTheme.typography.bodySmall,
                                color = primaryPurple
                            )
                        }
                        IconButton(onClick = { viewModel.deleteProject(context, proj.id) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

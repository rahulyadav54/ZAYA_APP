package com.zayaai.app

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.FirebaseAuth
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.util.UUID
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt

enum class MLTaskType(val label: String, val description: String) {
    CLASSIFICATION("Classification", "Predict a category or class"),
    REGRESSION("Regression", "Predict a numerical value"),
    CLUSTERING("Clustering", "Discover natural groups in data"),
    FORECASTING("Forecasting", "Predict future time-based values")
}

data class ColumnProfile(
    val name: String,
    val isNumeric: Boolean,
    val missingCount: Int,
    val uniqueCount: Int,
    val mean: Double? = null,
    val min: Double? = null,
    val max: Double? = null
)

data class MLProjectRecord(
    val id: String = UUID.randomUUID().toString(),
    val userId: String = "",
    val datasetName: String,
    val taskType: String,
    val targetColumn: String,
    val primaryMetricLabel: String,
    val primaryMetricValue: String,
    val createdAt: Long = System.currentTimeMillis()
)

class PredictiveAnalyticsViewModel : ViewModel() {

    var datasetName by mutableStateOf("")
        private set
    var headers by mutableStateOf<List<String>>(emptyList())
        private set
    var rows by mutableStateOf<List<List<String>>>(emptyList())
        private set
    var columnProfiles by mutableStateOf<List<ColumnProfile>>(emptyList())
        private set
    var duplicateCount by mutableStateOf(0)
        private set

    var selectedTask by mutableStateOf(MLTaskType.REGRESSION)
    var selectedTarget by mutableStateOf("")
    var selectedFeatures by mutableStateOf<Set<String>>(emptySet())
    var clusterCount by mutableStateOf(3)
    var forecastHorizon by mutableStateOf(5)

    var isTraining by mutableStateOf(false)
        private set
    var trainingStage by mutableStateOf("")
        private set
    var metricsSummary by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var predictionOutput by mutableStateOf("")
        private set
    var errorMessage by mutableStateOf("")
        private set

    // Trained weights for real inference
    private var trainedWeights: DoubleArray = doubleArrayOf()
    private var trainedBias: Double = 0.0
    private var featureMeans: DoubleArray = doubleArrayOf()
    private var featureStds: DoubleArray = doubleArrayOf()
    private var classLabels: List<String> = emptyList()
    private var clusterCentroids: List<DoubleArray> = emptyList()

    var recentProjects by mutableStateOf<List<MLProjectRecord>>(emptyList())
        private set

    private val gson = Gson()
    private val projectsType = TypeToken.getParameterized(List::class.java, MLProjectRecord::class.java).type

    private fun uid(): String = FirebaseAuth.getInstance().currentUser?.uid ?: "guest_local"

    fun loadProjects(context: Context) {
        val userId = uid()
        val raw = context.getSharedPreferences("zaya_ml_studio_v1", Context.MODE_PRIVATE)
            .getString("projects_$userId", null)
        recentProjects = if (raw == null) emptyList() else try {
            val list: List<MLProjectRecord>? = gson.fromJson(raw, projectsType)
            (list ?: emptyList()).filter { it.userId == userId }.sortedByDescending { it.createdAt }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveProject(context: Context, metricLabel: String, metricValue: String) {
        val userId = uid()
        val rec = MLProjectRecord(
            userId = userId,
            datasetName = datasetName.ifBlank { "Dataset.csv" },
            taskType = selectedTask.label,
            targetColumn = selectedTarget.ifBlank { "Unsupervised" },
            primaryMetricLabel = metricLabel,
            primaryMetricValue = metricValue
        )
        recentProjects = (listOf(rec) + recentProjects).take(30)
        context.getSharedPreferences("zaya_ml_studio_v1", Context.MODE_PRIVATE)
            .edit().putString("projects_$userId", gson.toJson(recentProjects, projectsType)).apply()
    }

    fun deleteProject(context: Context, id: String) {
        val userId = uid()
        recentProjects = recentProjects.filterNot { it.id == id }
        context.getSharedPreferences("zaya_ml_studio_v1", Context.MODE_PRIVATE)
            .edit().putString("projects_$userId", gson.toJson(recentProjects, projectsType)).apply()
    }

    fun loadCsv(context: Context, uri: Uri, fileName: String) {
        errorMessage = ""
        metricsSummary = emptyMap()
        predictionOutput = ""
        viewModelScope.launch {
            try {
                val parsed = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).readLines()
                    } ?: emptyList()
                }
                if (parsed.size < 2) {
                    errorMessage = "CSV must contain a header row and at least 1 data row."
                    return@launch
                }
                val firstLine = parsed.first()
                val delimiter = when {
                    firstLine.count { it == ';' } > firstLine.count { it == ',' } -> ';'
                    firstLine.count { it == '\t' } > firstLine.count { it == ',' } -> '\t'
                    else -> ','
                }
                val hdrs = firstLine.split(delimiter).map { it.trim().removeSurrounding("\"") }
                val dataRows = parsed.drop(1)
                    .filter { it.isNotBlank() }
                    .map { line -> line.split(delimiter).map { it.trim().removeSurrounding("\"") } }
                    .filter { it.size == hdrs.size }

                datasetName = fileName
                headers = hdrs
                rows = dataRows
                duplicateCount = dataRows.size - dataRows.distinct().size
                profileColumns(hdrs, dataRows)

                selectedTarget = hdrs.lastOrNull() ?: ""
                selectedFeatures = columnProfiles.filter { it.isNumeric && it.name != selectedTarget }
                    .map { it.name }.toSet()
            } catch (e: Exception) {
                errorMessage = "Failed to parse CSV: ${e.localizedMessage}"
            }
        }
    }

    fun cleanDataset() {
        if (rows.isEmpty()) return
        val cleaned = rows.distinct().filter { row -> row.all { it.isNotBlank() } }
        rows = cleaned
        duplicateCount = 0
        profileColumns(headers, cleaned)
    }

    private fun profileColumns(hdrs: List<String>, dataRows: List<List<String>>) {
        columnProfiles = hdrs.mapIndexed { colIdx, name ->
            val values = dataRows.map { it.getOrElse(colIdx) { "" } }
            val missing = values.count { it.isBlank() || it.equals("null", true) || it.equals("na", true) }
            val nonMissing = values.filter { it.isNotBlank() }
            val nums = nonMissing.mapNotNull { it.toDoubleOrNull() }
            val isNumeric = nonMissing.isNotEmpty() && nums.size >= (nonMissing.size * 0.8)
            ColumnProfile(
                name = name,
                isNumeric = isNumeric,
                missingCount = missing,
                uniqueCount = nonMissing.distinct().size,
                mean = if (isNumeric && nums.isNotEmpty()) nums.average() else null,
                min = if (isNumeric && nums.isNotEmpty()) nums.minOrNull() else null,
                max = if (isNumeric && nums.isNotEmpty()) nums.maxOrNull() else null
            )
        }
    }

    fun trainModel(context: Context) {
        if (rows.size < 5) {
            errorMessage = "Need at least 5 rows to train a model."
            return
        }
        isTraining = true
        errorMessage = ""
        predictionOutput = ""
        viewModelScope.launch {
            try {
                trainingStage = "Preparing & splitting dataset..."
                withContext(Dispatchers.Default) {
                    when (selectedTask) {
                        MLTaskType.REGRESSION -> runRegression(context)
                        MLTaskType.CLASSIFICATION -> runClassification(context)
                        MLTaskType.CLUSTERING -> runClustering(context)
                        MLTaskType.FORECASTING -> runForecasting(context)
                    }
                }
            } catch (e: Exception) {
                errorMessage = "Training failed: ${e.localizedMessage}"
            } finally {
                isTraining = false
                trainingStage = ""
            }
        }
    }

    private fun extractFeatureMatrix(featureNames: List<String>): Pair<List<DoubleArray>, List<String>> {
        val featIndices = featureNames.map { headers.indexOf(it) }.filter { it >= 0 }
        val targetIdx = headers.indexOf(selectedTarget)
        val xList = mutableListOf<DoubleArray>()
        val yList = mutableListOf<String>()
        for (r in rows) {
            val feats = featIndices.map { idx -> r.getOrNull(idx)?.toDoubleOrNull() }
            if (feats.any { it == null }) continue
            val targetVal = if (targetIdx >= 0) r.getOrNull(targetIdx) ?: "" else ""
            if (selectedTask != MLTaskType.CLUSTERING && targetVal.isBlank()) continue
            xList.add(feats.map { it!! }.toDoubleArray())
            yList.add(targetVal)
        }
        return xList to yList
    }

    private fun standardize(x: List<DoubleArray>): List<DoubleArray> {
        if (x.isEmpty()) return x
        val cols = x[0].size
        featureMeans = DoubleArray(cols) { c -> x.map { it[c] }.average() }
        featureStds = DoubleArray(cols) { c ->
            val m = featureMeans[c]
            sqrt(x.map { (it[c] - m).pow(2) }.average()).coerceAtLeast(1e-6)
        }
        return x.map { row ->
            DoubleArray(cols) { c -> (row[c] - featureMeans[c]) / featureStds[c] }
        }
    }

    private fun runRegression(context: Context) {
        val feats = selectedFeatures.toList()
        if (feats.isEmpty()) throw IllegalStateException("Select at least 1 numeric feature.")
        val (rawX, rawY) = extractFeatureMatrix(feats)
        val y = rawY.mapNotNull { it.toDoubleOrNull() }
        if (rawX.size < 5 || y.size != rawX.size) throw IllegalStateException("Insufficient valid numeric rows.")

        val x = standardize(rawX)
        val split = (x.size * 0.8).toInt().coerceIn(2, x.size - 1)
        val trainX = x.take(split)
        val trainY = y.take(split)
        val testX = x.drop(split)
        val testY = y.drop(split)

        val cols = feats.size
        val w = DoubleArray(cols)
        var b = trainY.average()
        val lr = 0.05
        repeat(400) {
            for (i in trainX.indices) {
                var pred = b
                for (c in 0 until cols) pred += w[c] * trainX[i][c]
                val err = pred - trainY[i]
                b -= lr * err / trainX.size
                for (c in 0 until cols) w[c] -= lr * err * trainX[i][c] / trainX.size
            }
        }
        trainedWeights = w
        trainedBias = b

        val preds = testX.map { row ->
            var p = b
            for (c in 0 until cols) p += w[c] * row[c]
            p
        }
        val mae = testY.zip(preds).map { abs(it.first - it.second) }.average()
        val rmse = sqrt(testY.zip(preds).map { (it.first - it.second).pow(2) }.average())
        val yMean = testY.average()
        val ssTot = testY.sumOf { (it - yMean).pow(2) }.coerceAtLeast(1e-9)
        val ssRes = testY.zip(preds).sumOf { (it.first - it.second).pow(2) }
        val r2 = 1.0 - (ssRes / ssTot)

        metricsSummary = mapOf(
            "Algorithm" to "Linear Regression (SGD)",
            "MAE" to String.format("%.4f", mae),
            "RMSE" to String.format("%.4f", rmse),
            "R² Score" to String.format("%.4f", r2),
            "Test Samples" to "${testX.size}"
        )
        saveProject(context, "R²", String.format("%.3f", r2))
    }

    private fun runClassification(context: Context) {
        val feats = selectedFeatures.toList()
        if (feats.isEmpty()) throw IllegalStateException("Select at least 1 numeric feature.")
        val (rawX, rawY) = extractFeatureMatrix(feats)
        if (rawX.size < 5) throw IllegalStateException("Insufficient valid rows.")
        classLabels = rawY.distinct()
        val x = standardize(rawX)
        val split = (x.size * 0.8).toInt().coerceIn(2, x.size - 1)
        val trainX = x.take(split)
        val trainY = rawY.take(split)
        val testX = x.drop(split)
        val testY = rawY.drop(split)

        // Nearest-Centroid Classifier
        val centroids = classLabels.associateWith { label ->
            val group = trainX.indices.filter { trainY[it] == label }.map { trainX[it] }
            DoubleArray(feats.size) { c -> if (group.isEmpty()) 0.0 else group.map { it[c] }.average() }
        }
        clusterCentroids = classLabels.map { centroids[it]!! }

        var correct = 0
        testX.forEachIndexed { idx, row ->
            val pred = classLabels.minByOrNull { lbl ->
                val cent = centroids[lbl]!!
                row.indices.sumOf { c -> (row[c] - cent[c]).pow(2) }
            }
            if (pred == testY[idx]) correct++
        }
        val acc = correct.toDouble() / testX.size.coerceAtLeast(1)
        metricsSummary = mapOf(
            "Algorithm" to "Nearest-Centroid Classifier",
            "Accuracy" to String.format("%.2f%%", acc * 100),
            "Classes" to "${classLabels.size}",
            "Test Samples" to "${testX.size}"
        )
        saveProject(context, "Accuracy", String.format("%.1f%%", acc * 100))
    }

    private fun runClustering(context: Context) {
        val feats = selectedFeatures.toList()
        if (feats.isEmpty()) throw IllegalStateException("Select at least 1 numeric feature.")
        val (rawX, _) = extractFeatureMatrix(feats)
        if (rawX.size < clusterCount) throw IllegalStateException("Rows must be >= cluster count.")
        val x = standardize(rawX)
        val k = clusterCount.coerceIn(2, 8)
        var centroids = x.take(k).map { it.copyOf() }
        val assignments = IntArray(x.size)

        repeat(20) {
            for (i in x.indices) {
                assignments[i] = centroids.indices.minByOrNull { cIdx ->
                    x[i].indices.sumOf { d -> (x[i][d] - centroids[cIdx][d]).pow(2) }
                } ?: 0
            }
            centroids = centroids.indices.map { cIdx ->
                val members = x.indices.filter { assignments[it] == cIdx }.map { x[it] }
                if (members.isEmpty()) centroids[cIdx]
                else DoubleArray(feats.size) { d -> members.map { it[d] }.average() }
            }
        }
        clusterCentroids = centroids
        val counts = (0 until k).joinToString(", ") { c -> "C${c + 1}: ${assignments.count { it == c }}" }
        metricsSummary = mapOf(
            "Algorithm" to "K-Means (k=$k)",
            "Samples Clustered" to "${x.size}",
            "Cluster Sizes" to counts
        )
        saveProject(context, "Clusters", "$k")
    }

    private fun runForecasting(context: Context) {
        val targetIdx = headers.indexOf(selectedTarget)
        if (targetIdx < 0) throw IllegalStateException("Select a numeric target column.")
        val series = rows.mapNotNull { it.getOrNull(targetIdx)?.toDoubleOrNull() }
        if (series.size < 6) throw IllegalStateException("Need at least 6 numeric observations for forecasting.")

        val split = (series.size * 0.8).toInt().coerceIn(3, series.size - 1)
        val train = series.take(split)
        val test = series.drop(split)

        // Chronological Linear Trend
        val n = train.size.toDouble()
        val xMean = (n - 1) / 2.0
        val yMean = train.average()
        var num = 0.0
        var den = 0.0
        for (i in train.indices) {
            num += (i - xMean) * (train[i] - yMean)
            den += (i - xMean).pow(2)
        }
        val slope = if (den > 0) num / den else 0.0
        val intercept = yMean - slope * xMean
        trainedWeights = doubleArrayOf(slope)
        trainedBias = intercept

        val preds = test.indices.map { i -> intercept + slope * (split + i) }
        val mae = test.zip(preds).map { abs(it.first - it.second) }.average()
        val rmse = sqrt(test.zip(preds).map { (it.first - it.second).pow(2) }.average())
        val future = (1..forecastHorizon).map { h ->
            String.format("%.2f", intercept + slope * (series.size - 1 + h))
        }

        metricsSummary = mapOf(
            "Algorithm" to "Chronological Linear Trend",
            "MAE" to String.format("%.4f", mae),
            "RMSE" to String.format("%.4f", rmse),
            "Next $forecastHorizon Forecast" to future.joinToString(", ")
        )
        saveProject(context, "RMSE", String.format("%.3f", rmse))
    }

    fun predictSingle(inputValues: List<String>) {
        if (selectedTask == MLTaskType.FORECASTING) {
            predictionOutput = "Forecast values: ${metricsSummary["Next $forecastHorizon Forecast"] ?: "Train first"}"
            return
        }
        val nums = inputValues.mapNotNull { it.toDoubleOrNull() }
        if (nums.size != featureMeans.size || featureMeans.isEmpty()) {
            predictionOutput = "Enter valid numeric values for all ${featureMeans.size} features."
            return
        }
        val stdRow = DoubleArray(nums.size) { c -> (nums[c] - featureMeans[c]) / featureStds[c] }
        when (selectedTask) {
            MLTaskType.REGRESSION -> {
                var pred = trainedBias
                for (c in stdRow.indices) pred += trainedWeights[c] * stdRow[c]
                predictionOutput = "Predicted $selectedTarget: ${String.format("%.4f", pred)}"
            }
            MLTaskType.CLASSIFICATION -> {
                val idx = clusterCentroids.indices.minByOrNull { cIdx ->
                    stdRow.indices.sumOf { d -> (stdRow[d] - clusterCentroids[cIdx][d]).pow(2) }
                } ?: 0
                predictionOutput = "Predicted Class: ${classLabels.getOrElse(idx) { "Unknown" }}"
            }
            MLTaskType.CLUSTERING -> {
                val idx = clusterCentroids.indices.minByOrNull { cIdx ->
                    stdRow.indices.sumOf { d -> (stdRow[d] - clusterCentroids[cIdx][d]).pow(2) }
                } ?: 0
                predictionOutput = "Assigned to Cluster ${idx + 1}"
            }
            else -> {}
        }
    }

    fun exportReportCsv(context: Context) {
        if (metricsSummary.isEmpty()) return
        viewModelScope.launch {
            try {
                val csv = buildString {
                    appendLine("Metric,Value")
                    metricsSummary.forEach { (k, v) -> appendLine("\"$k\",\"$v\"") }
                }
                val fileName = "ml_report_${System.currentTimeMillis()}.csv"
                withContext(Dispatchers.IO) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val values = ContentValues().apply {
                            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                            put(MediaStore.Downloads.MIME_TYPE, "text/csv")
                            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/AI_ZAYA")
                        }
                        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        uri?.let { context.contentResolver.openOutputStream(it)?.use { os -> os.write(csv.toByteArray()) } }
                    } else {
                        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "AI_ZAYA")
                        if (!dir.exists()) dir.mkdirs()
                        FileOutputStream(File(dir, fileName)).use { it.write(csv.toByteArray()) }
                    }
                }
                Toast.makeText(context, "Saved Downloads/AI_ZAYA/$fileName", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(context, "Export failed: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
            }
        }
    }
}

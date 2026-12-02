package com.zayaai.app

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

enum class FeatureType(val key: String, val displayName: String) {
    AI_CHAT("ai_chat", "AI Chat"),
    PDF_CHAT("pdf_chat", "PDF Chat"),
    PPT_GENERATOR("presentation_generator", "Presentation Generator"),
    IMAGE_GENERATOR("image_generator", "Image Generator"),
    CODING_ASSISTANT("coding_assistant", "Coding Assistant"),
    DEEP_RESEARCH("deep_research", "Deep Research"),
    TRANSLATOR("translator", "Translator"),
    WRITING_ASSISTANT("writing_assistant", "Writing Assistant"),
    VOICE_ASSISTANT("voice_assistant", "Voice Assistant")
}

data class FeatureHistoryEntry(
    val id: String,
    val userId: String,
    val featureType: String,
    val title: String,
    val preview: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val metadataJson: String = ""
)

object FeatureHistoryManager {
    private const val PREFS_NAME = "zaya_feature_history_v1"
    private val gson = Gson()
    private val listType = TypeToken.getParameterized(List::class.java, FeatureHistoryEntry::class.java).type

    private fun currentUid(): String =
        FirebaseAuth.getInstance().currentUser?.uid ?: ""

    private fun storageKey(userId: String, featureType: FeatureType): String =
        "history_${userId}_${featureType.key}"

    fun getHistory(context: Context, featureType: FeatureType): List<FeatureHistoryEntry> {
        val uid = currentUid()
        if (uid.isBlank()) return emptyList()
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(storageKey(uid, featureType), null) ?: return emptyList()
        return try {
            val list: List<FeatureHistoryEntry>? = gson.fromJson(raw, listType)
            (list ?: emptyList())
                .filter { it.userId == uid && it.featureType == featureType.key }
                .sortedByDescending { it.updatedAt }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveEntry(
        context: Context,
        featureType: FeatureType,
        id: String,
        title: String,
        preview: String,
        metadataJson: String = ""
    ) {
        val uid = currentUid()
        if (uid.isBlank()) return
        val existing = getHistory(context, featureType).toMutableList()
        val now = System.currentTimeMillis()
        val idx = existing.indexOfFirst { it.id == id }
        val entry = if (idx >= 0) {
            existing[idx].copy(
                title = title.ifBlank { existing[idx].title },
                preview = preview,
                updatedAt = now,
                metadataJson = metadataJson.ifBlank { existing[idx].metadataJson }
            )
        } else {
            FeatureHistoryEntry(
                id = id,
                userId = uid,
                featureType = featureType.key,
                title = title.ifBlank { featureType.displayName },
                preview = preview,
                createdAt = now,
                updatedAt = now,
                metadataJson = metadataJson
            )
        }
        if (idx >= 0) existing[idx] = entry else existing.add(0, entry)
        persist(context, uid, featureType, existing.take(100))
    }

    fun renameEntry(context: Context, featureType: FeatureType, id: String, newTitle: String) {
        val uid = currentUid()
        if (uid.isBlank() || newTitle.isBlank()) return
        val list = getHistory(context, featureType).map {
            if (it.id == id) it.copy(title = newTitle.trim(), updatedAt = System.currentTimeMillis()) else it
        }
        persist(context, uid, featureType, list)
    }

    fun deleteEntry(context: Context, featureType: FeatureType, id: String) {
        val uid = currentUid()
        if (uid.isBlank()) return
        val list = getHistory(context, featureType).filterNot { it.id == id }
        persist(context, uid, featureType, list)
    }

    private fun persist(
        context: Context,
        userId: String,
        featureType: FeatureType,
        list: List<FeatureHistoryEntry>
    ) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(storageKey(userId, featureType), gson.toJson(list, listType)).apply()
    }
}

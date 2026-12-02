package com.zayaai.app

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.util.UUID

data class LocalNote(
    val id: String = UUID.randomUUID().toString(),
    val userId: String = "",
    val title: String,
    val content: String,
    val category: String = "Personal",
    val tags: List<String> = emptyList(),
    val isPinned: Boolean = false,
    val isFavorite: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

data class LocalTask(
    val id: String = UUID.randomUUID().toString(),
    val userId: String = "",
    val title: String,
    val description: String = "",
    val dueDate: Long? = null,
    val priority: String = "Medium",
    val category: String = "Personal",
    val isCompleted: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

data class LocalStudySession(
    val id: String = UUID.randomUUID().toString(),
    val userId: String = "",
    val subject: String,
    val title: String,
    val durationMinutes: Int = 45,
    val isCompleted: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

object ProductivityLocalStore {
    private const val PREFS_NAME = "zaya_productivity_v1"
    private val gson = Gson()
    private val notesType = TypeToken.getParameterized(List::class.java, LocalNote::class.java).type
    private val tasksType = TypeToken.getParameterized(List::class.java, LocalTask::class.java).type
    private val studyType = TypeToken.getParameterized(List::class.java, LocalStudySession::class.java).type

    private fun uid(): String = FirebaseAuth.getInstance().currentUser?.uid ?: "guest_local"

    // ─── Notes ───
    fun getNotes(context: Context): List<LocalNote> {
        val userId = uid()
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString("notes_$userId", null) ?: return emptyList()
        return try {
            val list: List<LocalNote>? = gson.fromJson(raw, notesType)
            (list ?: emptyList()).filter { it.userId == userId }
                .sortedWith(compareByDescending<LocalNote> { it.isPinned }.thenByDescending { it.updatedAt })
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveNote(context: Context, note: LocalNote) {
        val userId = uid()
        val list = getNotes(context).toMutableList()
        val now = System.currentTimeMillis()
        val item = note.copy(userId = userId, updatedAt = now)
        val idx = list.indexOfFirst { it.id == item.id }
        if (idx >= 0) list[idx] = item else list.add(0, item)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString("notes_$userId", gson.toJson(list, notesType)).apply()
    }

    fun deleteNote(context: Context, noteId: String) {
        val userId = uid()
        val list = getNotes(context).filterNot { it.id == noteId }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString("notes_$userId", gson.toJson(list, notesType)).apply()
    }

    // ─── Tasks ───
    fun getTasks(context: Context): List<LocalTask> {
        val userId = uid()
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString("tasks_$userId", null) ?: return emptyList()
        return try {
            val list: List<LocalTask>? = gson.fromJson(raw, tasksType)
            (list ?: emptyList()).filter { it.userId == userId }
                .sortedWith(compareBy<LocalTask> { it.isCompleted }.thenByDescending { it.updatedAt })
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveTask(context: Context, task: LocalTask) {
        val userId = uid()
        val list = getTasks(context).toMutableList()
        val item = task.copy(userId = userId, updatedAt = System.currentTimeMillis())
        val idx = list.indexOfFirst { it.id == item.id }
        if (idx >= 0) list[idx] = item else list.add(0, item)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString("tasks_$userId", gson.toJson(list, tasksType)).apply()
    }

    fun toggleTask(context: Context, taskId: String) {
        val list = getTasks(context).toMutableList()
        val idx = list.indexOfFirst { it.id == taskId }
        if (idx >= 0) {
            val t = list[idx]
            saveTask(context, t.copy(isCompleted = !t.isCompleted))
        }
    }

    fun deleteTask(context: Context, taskId: String) {
        val userId = uid()
        val list = getTasks(context).filterNot { it.id == taskId }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString("tasks_$userId", gson.toJson(list, tasksType)).apply()
    }

    // ─── Study Sessions ───
    fun getStudySessions(context: Context): List<LocalStudySession> {
        val userId = uid()
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString("study_$userId", null) ?: return emptyList()
        return try {
            val list: List<LocalStudySession>? = gson.fromJson(raw, studyType)
            (list ?: emptyList()).filter { it.userId == userId }.sortedByDescending { it.createdAt }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveStudySession(context: Context, session: LocalStudySession) {
        val userId = uid()
        val list = getStudySessions(context).toMutableList()
        val item = session.copy(userId = userId)
        val idx = list.indexOfFirst { it.id == item.id }
        if (idx >= 0) list[idx] = item else list.add(0, item)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString("study_$userId", gson.toJson(list, studyType)).apply()
    }

    fun deleteStudySession(context: Context, sessionId: String) {
        val userId = uid()
        val list = getStudySessions(context).filterNot { it.id == sessionId }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString("study_$userId", gson.toJson(list, studyType)).apply()
    }
}

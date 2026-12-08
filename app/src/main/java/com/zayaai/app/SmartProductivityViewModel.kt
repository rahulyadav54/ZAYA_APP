package com.zayaai.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.FirebaseAuth
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.UUID

object SmartProductivityStore {
    private const val PREFS = "zaya_smart_productivity_v1"
    private val gson = Gson()
    private val taskType = TypeToken.getParameterized(List::class.java, SmartTask::class.java).type
    private val remType = TypeToken.getParameterized(List::class.java, SmartReminder::class.java).type
    private val alarmType = TypeToken.getParameterized(List::class.java, SmartAlarm::class.java).type
    private val sessionType = TypeToken.getParameterized(List::class.java, TimerSessionRecord::class.java).type
    private val logType = TypeToken.getParameterized(List::class.java, NotificationLogItem::class.java).type
    private val catType = TypeToken.getParameterized(List::class.java, String::class.java).type

    fun uid(): String = FirebaseAuth.getInstance().currentUser?.uid ?: "guest_local"

    fun loadTasks(context: Context): List<SmartTask> {
        val u = uid()
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("tasks_$u", null) ?: return emptyList()
        return try { (gson.fromJson<List<SmartTask>>(raw, taskType) ?: emptyList()).filter { it.userId == u } } catch (_: Exception) { emptyList() }
    }

    fun saveTasks(context: Context, list: List<SmartTask>) {
        val u = uid()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("tasks_$u", gson.toJson(list, taskType)).apply()
    }

    fun completeTaskById(context: Context, taskId: String) {
        val list = loadTasks(context).toMutableList()
        val idx = list.indexOfFirst { it.id == taskId }
        if (idx >= 0) {
            val t = list[idx]
            list[idx] = t.copy(status = TaskStatus.COMPLETED, completedAt = System.currentTimeMillis(), updatedAt = System.currentTimeMillis())
            saveTasks(context, list)
        }
    }

    fun loadReminders(context: Context): List<SmartReminder> {
        val u = uid()
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("reminders_$u", null) ?: return emptyList()
        return try { (gson.fromJson<List<SmartReminder>>(raw, remType) ?: emptyList()).filter { it.userId == u } } catch (_: Exception) { emptyList() }
    }

    fun saveReminders(context: Context, list: List<SmartReminder>) {
        val u = uid()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("reminders_$u", gson.toJson(list, remType)).apply()
    }

    fun loadAlarms(context: Context): List<SmartAlarm> {
        val u = uid()
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("alarms_$u", null) ?: return emptyList()
        return try { (gson.fromJson<List<SmartAlarm>>(raw, alarmType) ?: emptyList()).filter { it.userId == u } } catch (_: Exception) { emptyList() }
    }

    fun saveAlarms(context: Context, list: List<SmartAlarm>) {
        val u = uid()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("alarms_$u", gson.toJson(list, alarmType)).apply()
    }

    fun loadSessions(context: Context): List<TimerSessionRecord> {
        val u = uid()
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("sessions_$u", null) ?: return emptyList()
        return try { (gson.fromJson<List<TimerSessionRecord>>(raw, sessionType) ?: emptyList()).filter { it.userId == u } } catch (_: Exception) { emptyList() }
    }

    fun saveSessions(context: Context, list: List<TimerSessionRecord>) {
        val u = uid()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("sessions_$u", gson.toJson(list.take(100), sessionType)).apply()
    }

    fun loadLogs(context: Context): List<NotificationLogItem> {
        val u = uid()
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("logs_$u", null) ?: return emptyList()
        return try { (gson.fromJson<List<NotificationLogItem>>(raw, logType) ?: emptyList()).filter { it.userId == u } } catch (_: Exception) { emptyList() }
    }

    fun appendLog(context: Context, item: NotificationLogItem) {
        val u = uid()
        val current = loadLogs(context)
        val updated = (listOf(item.copy(userId = u)) + current).take(150)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("logs_$u", gson.toJson(updated, logType)).apply()
    }

    fun loadCategories(context: Context): List<String> {
        val defaults = listOf("Personal", "Work", "Study", "College", "Projects", "Meetings", "Shopping", "Health & Fitness", "Other")
        val u = uid()
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("cats_$u", null) ?: return defaults
        return try {
            val custom = gson.fromJson<List<String>>(raw, catType) ?: emptyList()
            (defaults + custom).distinct()
        } catch (_: Exception) { defaults }
    }

    fun addCustomCategory(context: Context, cat: String) {
        val u = uid()
        val current = loadCategories(context)
        val updated = (current + cat.trim()).distinct()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("cats_$u", gson.toJson(updated, catType)).apply()
    }
}

class SmartProductivityViewModel : ViewModel() {

    var tasks by mutableStateOf<List<SmartTask>>(emptyList())
        private set
    var reminders by mutableStateOf<List<SmartReminder>>(emptyList())
        private set
    var alarms by mutableStateOf<List<SmartAlarm>>(emptyList())
        private set
    var timerSessions by mutableStateOf<List<TimerSessionRecord>>(emptyList())
        private set
    var notificationLogs by mutableStateOf<List<NotificationLogItem>>(emptyList())
        private set
    var categories by mutableStateOf<List<String>>(emptyList())
        private set

    // Dashboard & Filters
    var selectedDashboardFilter by mutableStateOf("All Tasks")
    var selectedCategoryFilter by mutableStateOf("All")
    var searchQuery by mutableStateOf("")
    var sortBy by mutableStateOf("Due Date") // Due Date, Priority, Created

    // Natural Language Draft
    var nlDraft by mutableStateOf<NaturalLanguageTaskDraft?>(null)
    var isParsingNl by mutableStateOf(false)

    // ─── Timestamp-based Pomodoro State ───
    var pomodoroFocusMin by mutableIntStateOf(25)
    var pomodoroShortBreakMin by mutableIntStateOf(5)
    var pomodoroLongBreakMin by mutableIntStateOf(15)
    var pomodoroPhase by mutableStateOf("FOCUS") // FOCUS, SHORT_BREAK, LONG_BREAK
    var pomodoroCycleCount by mutableIntStateOf(0)
    var pomodoroRunning by mutableStateOf(false)
    var pomodoroRemainingSec by mutableLongStateOf(25 * 60L)
    private var pomodoroEndAtMillis by mutableLongStateOf(0L)
    private var pomodoroStartedAtMillis by mutableLongStateOf(0L)

    // ─── Timestamp-based Stopwatch State ───
    var stopwatchRunning by mutableStateOf(false)
    var stopwatchElapsedMs by mutableLongStateOf(0L)
    var stopwatchLaps by mutableStateOf<List<Long>>(emptyList())
    private var stopwatchStartAtMs by mutableLongStateOf(0L)
    private var stopwatchAccumMs by mutableLongStateOf(0L)

    // ─── Timestamp-based Countdown Timer State ───
    var countdownTotalSec by mutableLongStateOf(15 * 60L)
    var countdownRemainingSec by mutableLongStateOf(15 * 60L)
    var countdownRunning by mutableStateOf(false)
    private var countdownEndAtMillis by mutableLongStateOf(0L)

    init {
        viewModelScope.launch {
            while (true) {
                val now = System.currentTimeMillis()
                if (pomodoroRunning) {
                    val rem = ((pomodoroEndAtMillis - now) / 1000L).coerceAtLeast(0L)
                    pomodoroRemainingSec = rem
                    if (rem == 0L) {
                        pomodoroRunning = false
                        advancePomodoroPhase()
                    }
                }
                if (stopwatchRunning) {
                    stopwatchElapsedMs = stopwatchAccumMs + (now - stopwatchStartAtMs)
                }
                if (countdownRunning) {
                    val rem = ((countdownEndAtMillis - now) / 1000L).coerceAtLeast(0L)
                    countdownRemainingSec = rem
                    if (rem == 0L) {
                        countdownRunning = false
                    }
                }
                delay(200L)
            }
        }
    }

    fun loadAll(context: Context) {
        tasks = SmartProductivityStore.loadTasks(context)
        reminders = SmartProductivityStore.loadReminders(context)
        alarms = SmartProductivityStore.loadAlarms(context)
        timerSessions = SmartProductivityStore.loadSessions(context)
        notificationLogs = SmartProductivityStore.loadLogs(context)
        categories = SmartProductivityStore.loadCategories(context)
    }

    fun isTaskOverdue(task: SmartTask, now: Long = System.currentTimeMillis()): Boolean {
        return task.dueAt != null &&
            task.dueAt < now &&
            task.status != TaskStatus.COMPLETED &&
            task.status != TaskStatus.ARCHIVED
    }

    fun createTask(
        context: Context,
        title: String,
        description: String = "",
        category: String = "Personal",
        priority: TaskPriority = TaskPriority.MEDIUM,
        startAt: Long? = null,
        dueAt: Long? = null,
        recurrence: RecurrenceRule = RecurrenceRule.NONE,
        tags: List<String> = emptyList(),
        reminderOffsetsMin: List<Int> = listOf(0),
        createAlarm: Boolean = false
    ): SmartTask {
        val u = SmartProductivityStore.uid()
        val now = System.currentTimeMillis()
        val task = SmartTask(
            userId = u,
            title = title.trim(),
            description = description.trim(),
            category = category,
            priority = priority,
            startAt = startAt,
            dueAt = dueAt,
            recurrence = recurrence,
            tags = tags,
            createdAt = now,
            updatedAt = now
        )
        tasks = listOf(task) + tasks
        SmartProductivityStore.saveTasks(context, tasks)

        if (dueAt != null) {
            reminderOffsetsMin.distinct().forEach { offsetMin ->
                val triggerAt = dueAt - offsetMin * 60_000L
                val label = when (offsetMin) {
                    0 -> "At scheduled time"
                    60 -> "1 hour before"
                    1440 -> "1 day before"
                    else -> "$offsetMin min before"
                }
                addReminder(
                    context = context,
                    taskId = task.id,
                    title = "Reminder: ${task.title}",
                    message = if (offsetMin == 0) "Task due now" else "Due in $label",
                    scheduledAt = triggerAt,
                    offsetLabel = label,
                    recurrence = recurrence
                )
            }
            if (createAlarm) {
                addAlarm(
                    context = context,
                    taskId = task.id,
                    title = "Alarm: ${task.title}",
                    scheduledAt = dueAt,
                    recurrence = recurrence
                )
            }
        }
        return task
    }

    fun updateTask(context: Context, updated: SmartTask) {
        tasks = tasks.map { if (it.id == updated.id) updated.copy(updatedAt = System.currentTimeMillis()) else it }
        SmartProductivityStore.saveTasks(context, tasks)
    }

    fun toggleTaskCompletion(context: Context, task: SmartTask) {
        val now = System.currentTimeMillis()
        if (task.status == TaskStatus.COMPLETED) {
            updateTask(context, task.copy(status = TaskStatus.PENDING, completedAt = null))
            return
        }
        // Mark current completed
        val completed = task.copy(status = TaskStatus.COMPLETED, completedAt = now, updatedAt = now)
        val nextList = tasks.map { if (it.id == task.id) completed else it }.toMutableList()

        // Cancel future one-time reminders for completed task
        reminders.filter { it.taskId == task.id && it.recurrence == RecurrenceRule.NONE }.forEach {
            SmartAlarmScheduler.cancelTrigger(context, it.notificationId)
        }

        // Advance recurring task cleanly without duplicating completed entry
        if (task.recurrence != RecurrenceRule.NONE && task.dueAt != null) {
            val nextDue = SmartAlarmScheduler.computeNextOccurrence(task.dueAt, task.recurrence)
            if (nextDue != null) {
                val nextTask = task.copy(
                    id = UUID.randomUUID().toString(),
                    status = TaskStatus.PENDING,
                    dueAt = nextDue,
                    completedAt = null,
                    createdAt = now,
                    updatedAt = now
                )
                nextList.add(0, nextTask)
            }
        }
        tasks = nextList
        SmartProductivityStore.saveTasks(context, tasks)
    }

    fun archiveTask(context: Context, task: SmartTask) {
        updateTask(context, task.copy(status = TaskStatus.ARCHIVED))
    }

    fun duplicateTask(context: Context, task: SmartTask) {
        createTask(
            context = context,
            title = "${task.title} (Copy)",
            description = task.description,
            category = task.category,
            priority = task.priority,
            startAt = task.startAt,
            dueAt = task.dueAt,
            recurrence = task.recurrence,
            tags = task.tags,
            reminderOffsetsMin = emptyList()
        )
    }

    fun deleteTask(context: Context, taskId: String) {
        reminders.filter { it.taskId == taskId }.forEach { SmartAlarmScheduler.cancelTrigger(context, it.notificationId) }
        alarms.filter { it.taskId == taskId }.forEach { SmartAlarmScheduler.cancelTrigger(context, it.notificationId) }
        reminders = reminders.filterNot { it.taskId == taskId }
        alarms = alarms.filterNot { it.taskId == taskId }
        tasks = tasks.filterNot { it.id == taskId }
        SmartProductivityStore.saveTasks(context, tasks)
        SmartProductivityStore.saveReminders(context, reminders)
        SmartProductivityStore.saveAlarms(context, alarms)
    }

    fun addReminder(
        context: Context,
        taskId: String,
        title: String,
        message: String,
        scheduledAt: Long,
        offsetLabel: String = "Custom",
        recurrence: RecurrenceRule = RecurrenceRule.NONE,
        soundEnabled: Boolean = true,
        vibrationEnabled: Boolean = true
    ) {
        val rem = SmartReminder(
            userId = SmartProductivityStore.uid(),
            taskId = taskId,
            title = title,
            message = message,
            scheduledAt = scheduledAt,
            offsetLabel = offsetLabel,
            recurrence = recurrence,
            soundEnabled = soundEnabled,
            vibrationEnabled = vibrationEnabled
        )
        reminders = listOf(rem) + reminders
        SmartProductivityStore.saveReminders(context, reminders)
        SmartAlarmScheduler.scheduleTrigger(
            context = context,
            type = "REMINDER",
            itemId = rem.id,
            taskId = rem.taskId,
            title = rem.title,
            message = rem.message,
            triggerAtMillis = rem.scheduledAt,
            notificationId = rem.notificationId,
            recurrence = rem.recurrence,
            vibrate = rem.vibrationEnabled
        )
    }

    fun deleteReminder(context: Context, remId: String) {
        reminders.firstOrNull { it.id == remId }?.let { SmartAlarmScheduler.cancelTrigger(context, it.notificationId) }
        reminders = reminders.filterNot { it.id == remId }
        SmartProductivityStore.saveReminders(context, reminders)
    }

    fun addAlarm(
        context: Context,
        taskId: String = "",
        title: String,
        scheduledAt: Long,
        recurrence: RecurrenceRule = RecurrenceRule.NONE,
        snoozeDurationMin: Int = 10,
        vibrationEnabled: Boolean = true
    ) {
        val alarm = SmartAlarm(
            userId = SmartProductivityStore.uid(),
            taskId = taskId,
            title = title,
            scheduledAt = scheduledAt,
            recurrence = recurrence,
            snoozeDurationMin = snoozeDurationMin,
            vibrationEnabled = vibrationEnabled
        )
        alarms = listOf(alarm) + alarms
        SmartProductivityStore.saveAlarms(context, alarms)
        SmartAlarmScheduler.scheduleTrigger(
            context = context,
            type = "ALARM",
            itemId = alarm.id,
            taskId = alarm.taskId,
            title = alarm.title,
            message = "Alarm ringing",
            triggerAtMillis = alarm.scheduledAt,
            notificationId = alarm.notificationId,
            snoozeMinutes = alarm.snoozeDurationMin,
            recurrence = alarm.recurrence,
            vibrate = alarm.vibrationEnabled
        )
    }

    fun toggleAlarm(context: Context, alarm: SmartAlarm) {
        val nextEnabled = !alarm.enabled
        val updated = alarm.copy(enabled = nextEnabled, updatedAt = System.currentTimeMillis())
        alarms = alarms.map { if (it.id == alarm.id) updated else it }
        SmartProductivityStore.saveAlarms(context, alarms)
        if (nextEnabled) {
            SmartAlarmScheduler.scheduleTrigger(
                context = context,
                type = "ALARM",
                itemId = updated.id,
                taskId = updated.taskId,
                title = updated.title,
                message = "Alarm ringing",
                triggerAtMillis = updated.scheduledAt,
                notificationId = updated.notificationId,
                snoozeMinutes = updated.snoozeDurationMin,
                recurrence = updated.recurrence,
                vibrate = updated.vibrationEnabled
            )
        } else {
            SmartAlarmScheduler.cancelTrigger(context, updated.notificationId)
        }
    }

    fun deleteAlarm(context: Context, alarmId: String) {
        alarms.firstOrNull { it.id == alarmId }?.let { SmartAlarmScheduler.cancelTrigger(context, it.notificationId) }
        alarms = alarms.filterNot { it.id == alarmId }
        SmartProductivityStore.saveAlarms(context, alarms)
    }

    fun addCustomCategory(context: Context, name: String) {
        if (name.isBlank()) return
        SmartProductivityStore.addCustomCategory(context, name)
        categories = SmartProductivityStore.loadCategories(context)
    }

    // ─── Natural Language Task Parsing ───
    fun parseNaturalLanguage(input: String) {
        if (input.isBlank()) return
        isParsingNl = true
        viewModelScope.launch {
            try {
                val lower = input.lowercase()
                val cal = Calendar.getInstance()
                if (lower.contains("tomorrow")) cal.add(Calendar.DAY_OF_YEAR, 1)
                val timeRegex = Regex("(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)")
                val match = timeRegex.find(lower)
                if (match != null) {
                    var hr = match.groupValues[1].toInt()
                    val min = match.groupValues[2].toIntOrNull() ?: 0
                    val ampm = match.groupValues[3]
                    if (ampm == "pm" && hr < 12) hr += 12
                    if (ampm == "am" && hr == 12) hr = 0
                    cal.set(Calendar.HOUR_OF_DAY, hr)
                    cal.set(Calendar.MINUTE, min)
                    cal.set(Calendar.SECOND, 0)
                }
                val rec = when {
                    lower.contains("every day") || lower.contains("daily") -> RecurrenceRule.DAILY
                    lower.contains("every monday") || lower.contains("every week") || lower.contains("weekly") -> RecurrenceRule.WEEKLY
                    lower.contains("weekday") -> RecurrenceRule.WEEKDAYS
                    lower.contains("weekend") -> RecurrenceRule.WEEKENDS
                    else -> RecurrenceRule.NONE
                }
                val isAlarm = lower.contains("wake me") || lower.contains("alarm")
                val cleanedTitle = input
                    .replace(Regex("(?i)remind me to|wake me up|schedule"), "")
                    .trim()
                    .replaceFirstChar { it.uppercaseChar() }
                val dueAt = if (match != null || lower.contains("tomorrow") || lower.contains("today")) cal.timeInMillis else null
                nlDraft = NaturalLanguageTaskDraft(
                    title = cleanedTitle.ifBlank { input.trim() },
                    dueAt = dueAt,
                    recurrence = rec,
                    isAlarm = isAlarm,
                    summary = buildString {
                        append(cleanedTitle.ifBlank { input.trim() })
                        if (dueAt != null) {
                            append(" • ${java.text.SimpleDateFormat("dd MMM, hh:mm a", java.util.Locale.getDefault()).format(java.util.Date(dueAt))}")
                        }
                        if (rec != RecurrenceRule.NONE) append(" • ${rec.label}")
                        if (isAlarm) append(" • Alarm enabled")
                    }
                )
            } finally {
                isParsingNl = false
            }
        }
    }

    // ─── Pomodoro Controls ───
    fun startPomodoro(context: Context) {
        pomodoroStartedAtMillis = System.currentTimeMillis()
        pomodoroEndAtMillis = pomodoroStartedAtMillis + pomodoroRemainingSec * 1000L
        pomodoroRunning = true
        SmartAlarmScheduler.scheduleTrigger(
            context = context,
            type = "TIMER",
            itemId = "pomo",
            taskId = "",
            title = "Pomodoro Complete!",
            message = "$pomodoroPhase session finished.",
            triggerAtMillis = pomodoroEndAtMillis,
            notificationId = 8801
        )
    }

    fun pausePomodoro(context: Context) {
        pomodoroRunning = false
        SmartAlarmScheduler.cancelTrigger(context, 8801)
    }

    fun resetPomodoro(context: Context) {
        pomodoroRunning = false
        SmartAlarmScheduler.cancelTrigger(context, 8801)
        pomodoroRemainingSec = when (pomodoroPhase) {
            "SHORT_BREAK" -> pomodoroShortBreakMin * 60L
            "LONG_BREAK" -> pomodoroLongBreakMin * 60L
            else -> pomodoroFocusMin * 60L
        }
    }

    fun advancePomodoroPhase() {
        if (pomodoroPhase == "FOCUS") {
            pomodoroCycleCount++
            pomodoroPhase = if (pomodoroCycleCount % 4 == 0) "LONG_BREAK" else "SHORT_BREAK"
        } else {
            pomodoroPhase = "FOCUS"
        }
        pomodoroRemainingSec = when (pomodoroPhase) {
            "SHORT_BREAK" -> pomodoroShortBreakMin * 60L
            "LONG_BREAK" -> pomodoroLongBreakMin * 60L
            else -> pomodoroFocusMin * 60L
        }
    }

    // ─── Stopwatch Controls ───
    fun startStopwatch() {
        stopwatchStartAtMs = System.currentTimeMillis()
        stopwatchRunning = true
    }

    fun pauseStopwatch() {
        if (stopwatchRunning) {
            stopwatchAccumMs += System.currentTimeMillis() - stopwatchStartAtMs
            stopwatchElapsedMs = stopwatchAccumMs
            stopwatchRunning = false
        }
    }

    fun lapStopwatch() {
        stopwatchLaps = listOf(stopwatchElapsedMs) + stopwatchLaps
    }

    fun resetStopwatch() {
        stopwatchRunning = false
        stopwatchAccumMs = 0L
        stopwatchElapsedMs = 0L
        stopwatchLaps = emptyList()
    }

    // ─── Countdown Timer Controls ───
    fun setCountdownMinutes(min: Int) {
        countdownRunning = false
        countdownTotalSec = min * 60L
        countdownRemainingSec = countdownTotalSec
    }

    fun startCountdown(context: Context) {
        countdownEndAtMillis = System.currentTimeMillis() + countdownRemainingSec * 1000L
        countdownRunning = true
        SmartAlarmScheduler.scheduleTrigger(
            context = context,
            type = "TIMER",
            itemId = "countdown",
            taskId = "",
            title = "Countdown Complete!",
            message = "Your ${countdownTotalSec / 60}m timer has finished.",
            triggerAtMillis = countdownEndAtMillis,
            notificationId = 8802
        )
    }

    fun pauseCountdown(context: Context) {
        countdownRunning = false
        SmartAlarmScheduler.cancelTrigger(context, 8802)
    }

    fun resetCountdown(context: Context) {
        countdownRunning = false
        SmartAlarmScheduler.cancelTrigger(context, 8802)
        countdownRemainingSec = countdownTotalSec
    }
}

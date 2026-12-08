package com.zayaai.app

import java.util.UUID

enum class TaskPriority(val label: String) {
    URGENT("Urgent"),
    HIGH("High"),
    MEDIUM("Medium"),
    LOW("Low")
}

enum class TaskStatus(val label: String) {
    PENDING("Pending"),
    IN_PROGRESS("In Progress"),
    COMPLETED("Completed"),
    OVERDUE("Overdue"),
    ARCHIVED("Archived")
}

enum class RecurrenceRule(val label: String) {
    NONE("Never"),
    DAILY("Every day"),
    WEEKDAYS("Weekdays"),
    WEEKENDS("Weekends"),
    WEEKLY("Every week"),
    MONTHLY("Every month"),
    YEARLY("Every year")
}

data class SmartTask(
    val id: String = UUID.randomUUID().toString(),
    val userId: String = "",
    val title: String,
    val description: String = "",
    val category: String = "Personal",
    val priority: TaskPriority = TaskPriority.MEDIUM,
    val status: TaskStatus = TaskStatus.PENDING,
    val startAt: Long? = null,
    val dueAt: Long? = null,
    val recurrence: RecurrenceRule = RecurrenceRule.NONE,
    val tags: List<String> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null
)

data class SmartReminder(
    val id: String = UUID.randomUUID().toString(),
    val userId: String = "",
    val taskId: String,
    val title: String,
    val message: String,
    val scheduledAt: Long,
    val offsetLabel: String = "At scheduled time",
    val recurrence: RecurrenceRule = RecurrenceRule.NONE,
    val soundEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
    val enabled: Boolean = true,
    val notificationId: Int = UUID.randomUUID().hashCode(),
    val status: String = "UPCOMING", // UPCOMING, SNOOZED, DISMISSED, TRIGGERED
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

data class SmartAlarm(
    val id: String = UUID.randomUUID().toString(),
    val userId: String = "",
    val taskId: String = "",
    val title: String,
    val scheduledAt: Long,
    val vibrationEnabled: Boolean = true,
    val recurrence: RecurrenceRule = RecurrenceRule.NONE,
    val snoozeDurationMin: Int = 10,
    val enabled: Boolean = true,
    val notificationId: Int = UUID.randomUUID().hashCode(),
    val status: String = "UPCOMING", // UPCOMING, SNOOZED, DISMISSED, TRIGGERED
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

data class TimerSessionRecord(
    val id: String = UUID.randomUUID().toString(),
    val userId: String = "",
    val taskId: String = "",
    val timerType: String, // POMODORO, COUNTDOWN, STOPWATCH
    val durationSec: Long,
    val startedAt: Long,
    val endedAt: Long,
    val completed: Boolean = true
)

data class NotificationLogItem(
    val id: String = UUID.randomUUID().toString(),
    val userId: String = "",
    val relatedId: String = "",
    val taskId: String = "",
    val type: String, // ALARM, REMINDER, TIMER
    val title: String,
    val message: String,
    val timestamp: Long = System.currentTimeMillis(),
    val state: String = "TRIGGERED" // TRIGGERED, SNOOZED, DISMISSED, COMPLETED
)

data class NaturalLanguageTaskDraft(
    val title: String,
    val dueAt: Long?,
    val recurrence: RecurrenceRule,
    val isAlarm: Boolean,
    val summary: String
)

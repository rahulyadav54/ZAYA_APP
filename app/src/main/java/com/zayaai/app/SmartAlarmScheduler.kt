package com.zayaai.app

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.util.Calendar
import java.util.UUID

object SmartAlarmScheduler {
    const val CHANNEL_ALARMS = "zaya_smart_alarms"
    const val CHANNEL_REMINDERS = "zaya_smart_reminders"
    const val CHANNEL_TIMERS = "zaya_smart_timers"

    const val ACTION_TRIGGER = "com.zayaai.app.ACTION_SMART_TRIGGER"
    const val ACTION_DISMISS = "com.zayaai.app.ACTION_SMART_DISMISS"
    const val ACTION_SNOOZE = "com.zayaai.app.ACTION_SMART_SNOOZE"
    const val ACTION_COMPLETE = "com.zayaai.app.ACTION_SMART_COMPLETE"

    const val EXTRA_TYPE = "extra_type" // ALARM, REMINDER, TIMER
    const val EXTRA_ITEM_ID = "extra_item_id"
    const val EXTRA_TASK_ID = "extra_task_id"
    const val EXTRA_TITLE = "extra_title"
    const val EXTRA_MESSAGE = "extra_message"
    const val EXTRA_NOTIF_ID = "extra_notif_id"
    const val EXTRA_SNOOZE_MIN = "extra_snooze_min"
    const val EXTRA_RECURRENCE = "extra_recurrence"
    const val EXTRA_VIBRATE = "extra_vibrate"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

            val alarmSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            val alarmAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            val alarmChannel = NotificationChannel(
                CHANNEL_ALARMS,
                "AI ZAYA Smart Alarms",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Task alarms and wake-up schedules"
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 500, 300, 500)
                setSound(alarmSound, alarmAttrs)
            }

            val reminderChannel = NotificationChannel(
                CHANNEL_REMINDERS,
                "Task Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Scheduled task deadline reminders"
                enableVibration(true)
            }

            val timerChannel = NotificationChannel(
                CHANNEL_TIMERS,
                "Focus & Countdown Timers",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Pomodoro & countdown completion alerts"
                enableVibration(true)
            }

            nm.createNotificationChannel(alarmChannel)
            nm.createNotificationChannel(reminderChannel)
            nm.createNotificationChannel(timerChannel)
        }
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) am.canScheduleExactAlarms() else true
    }

    fun openExactAlarmSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (_: Exception) {}
        }
    }

    fun scheduleTrigger(
        context: Context,
        type: String,
        itemId: String,
        taskId: String,
        title: String,
        message: String,
        triggerAtMillis: Long,
        notificationId: Int,
        snoozeMinutes: Int = 10,
        recurrence: RecurrenceRule = RecurrenceRule.NONE,
        vibrate: Boolean = true
    ) {
        if (triggerAtMillis <= System.currentTimeMillis() - 60_000L) return
        ensureChannels(context)

        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, SmartAlarmReceiver::class.java).apply {
            action = ACTION_TRIGGER
            putExtra(EXTRA_TYPE, type)
            putExtra(EXTRA_ITEM_ID, itemId)
            putExtra(EXTRA_TASK_ID, taskId)
            putExtra(EXTRA_TITLE, title)
            putExtra(EXTRA_MESSAGE, message)
            putExtra(EXTRA_NOTIF_ID, notificationId)
            putExtra(EXTRA_SNOOZE_MIN, snoozeMinutes)
            putExtra(EXTRA_RECURRENCE, recurrence.name)
            putExtra(EXTRA_VIBRATE, vibrate)
        }

        val pi = PendingIntent.getBroadcast(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        try {
            if (canScheduleExactAlarms(context)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            }
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
        }
    }

    fun cancelTrigger(context: Context, notificationId: Int) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, SmartAlarmReceiver::class.java).apply {
            action = ACTION_TRIGGER
        }
        val pi = PendingIntent.getBroadcast(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            am.cancel(pi)
            pi.cancel()
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.cancel(notificationId)
    }

    fun computeNextOccurrence(currentMillis: Long, rule: RecurrenceRule): Long? {
        if (rule == RecurrenceRule.NONE) return null
        val cal = Calendar.getInstance().apply { timeInMillis = currentMillis }
        when (rule) {
            RecurrenceRule.DAILY -> cal.add(Calendar.DAY_OF_YEAR, 1)
            RecurrenceRule.WEEKDAYS -> {
                do {
                    cal.add(Calendar.DAY_OF_YEAR, 1)
                } while (cal.get(Calendar.DAY_OF_WEEK) in listOf(Calendar.SATURDAY, Calendar.SUNDAY))
            }
            RecurrenceRule.WEEKENDS -> {
                do {
                    cal.add(Calendar.DAY_OF_YEAR, 1)
                } while (cal.get(Calendar.DAY_OF_WEEK) !in listOf(Calendar.SATURDAY, Calendar.SUNDAY))
            }
            RecurrenceRule.WEEKLY -> cal.add(Calendar.WEEK_OF_YEAR, 1)
            RecurrenceRule.MONTHLY -> cal.add(Calendar.MONTH, 1)
            RecurrenceRule.YEARLY -> cal.add(Calendar.YEAR, 1)
            RecurrenceRule.NONE -> return null
        }
        return cal.timeInMillis
    }

    fun rescheduleAllForBoot(context: Context) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: "guest_local"
        val prefs = context.getSharedPreferences("zaya_smart_productivity_v1", Context.MODE_PRIVATE)
        val gson = Gson()

        val alarmsRaw = prefs.getString("alarms_$uid", null)
        if (alarmsRaw != null) {
            val type = TypeToken.getParameterized(List::class.java, SmartAlarm::class.java).type
            val alarms: List<SmartAlarm> = try { gson.fromJson(alarmsRaw, type) ?: emptyList() } catch (_: Exception) { emptyList() }
            alarms.filter { it.enabled && it.scheduledAt > System.currentTimeMillis() }.forEach { a ->
                scheduleTrigger(
                    context = context,
                    type = "ALARM",
                    itemId = a.id,
                    taskId = a.taskId,
                    title = a.title,
                    message = "Scheduled Alarm",
                    triggerAtMillis = a.scheduledAt,
                    notificationId = a.notificationId,
                    snoozeMinutes = a.snoozeDurationMin,
                    recurrence = a.recurrence,
                    vibrate = a.vibrationEnabled
                )
            }
        }

        val remsRaw = prefs.getString("reminders_$uid", null)
        if (remsRaw != null) {
            val type = TypeToken.getParameterized(List::class.java, SmartReminder::class.java).type
            val rems: List<SmartReminder> = try { gson.fromJson(remsRaw, type) ?: emptyList() } catch (_: Exception) { emptyList() }
            rems.filter { it.enabled && it.scheduledAt > System.currentTimeMillis() }.forEach { r ->
                scheduleTrigger(
                    context = context,
                    type = "REMINDER",
                    itemId = r.id,
                    taskId = r.taskId,
                    title = r.title,
                    message = r.message,
                    triggerAtMillis = r.scheduledAt,
                    notificationId = r.notificationId,
                    recurrence = r.recurrence,
                    vibrate = r.vibrationEnabled
                )
            }
        }
    }
}

class SmartAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val type = intent.getStringExtra(SmartAlarmScheduler.EXTRA_TYPE) ?: "REMINDER"
        val itemId = intent.getStringExtra(SmartAlarmScheduler.EXTRA_ITEM_ID) ?: ""
        val taskId = intent.getStringExtra(SmartAlarmScheduler.EXTRA_TASK_ID) ?: ""
        val title = intent.getStringExtra(SmartAlarmScheduler.EXTRA_TITLE) ?: "AI ZAYA Reminder"
        val message = intent.getStringExtra(SmartAlarmScheduler.EXTRA_MESSAGE) ?: "Scheduled activity"
        val notifId = intent.getIntExtra(SmartAlarmScheduler.EXTRA_NOTIF_ID, itemId.hashCode())
        val snoozeMin = intent.getIntExtra(SmartAlarmScheduler.EXTRA_SNOOZE_MIN, 10)
        val recName = intent.getStringExtra(SmartAlarmScheduler.EXTRA_RECURRENCE) ?: RecurrenceRule.NONE.name
        val vibrate = intent.getBooleanExtra(SmartAlarmScheduler.EXTRA_VIBRATE, true)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

        when (action) {
            SmartAlarmScheduler.ACTION_DISMISS -> {
                nm?.cancel(notifId)
                SmartProductivityStore.appendLog(
                    context,
                    NotificationLogItem(
                        relatedId = itemId,
                        taskId = taskId,
                        type = type,
                        title = title,
                        message = "Dismissed",
                        state = "DISMISSED"
                    )
                )
            }

            SmartAlarmScheduler.ACTION_SNOOZE -> {
                nm?.cancel(notifId)
                val nextAt = System.currentTimeMillis() + snoozeMin * 60_000L
                SmartAlarmScheduler.scheduleTrigger(
                    context = context,
                    type = type,
                    itemId = itemId,
                    taskId = taskId,
                    title = title,
                    message = "Snoozed $snoozeMin min: $message",
                    triggerAtMillis = nextAt,
                    notificationId = notifId,
                    snoozeMinutes = snoozeMin,
                    recurrence = RecurrenceRule.NONE,
                    vibrate = vibrate
                )
                SmartProductivityStore.appendLog(
                    context,
                    NotificationLogItem(
                        relatedId = itemId,
                        taskId = taskId,
                        type = type,
                        title = title,
                        message = "Snoozed for $snoozeMin minutes",
                        state = "SNOOZED"
                    )
                )
            }

            SmartAlarmScheduler.ACTION_COMPLETE -> {
                nm?.cancel(notifId)
                if (taskId.isNotBlank()) {
                    SmartProductivityStore.completeTaskById(context, taskId)
                }
                SmartProductivityStore.appendLog(
                    context,
                    NotificationLogItem(
                        relatedId = itemId,
                        taskId = taskId,
                        type = type,
                        title = title,
                        message = "Task marked completed",
                        state = "COMPLETED"
                    )
                )
            }

            SmartAlarmScheduler.ACTION_TRIGGER -> {
                SmartAlarmScheduler.ensureChannels(context)
                val channel = when (type) {
                    "ALARM" -> SmartAlarmScheduler.CHANNEL_ALARMS
                    "TIMER" -> SmartAlarmScheduler.CHANNEL_TIMERS
                    else -> SmartAlarmScheduler.CHANNEL_REMINDERS
                }

                val openIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                val openPi = PendingIntent.getActivity(
                    context,
                    notifId,
                    openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )

                val dismissIntent = Intent(context, SmartAlarmReceiver::class.java).apply {
                    this.action = SmartAlarmScheduler.ACTION_DISMISS
                    putExtra(SmartAlarmScheduler.EXTRA_TYPE, type)
                    putExtra(SmartAlarmScheduler.EXTRA_ITEM_ID, itemId)
                    putExtra(SmartAlarmScheduler.EXTRA_TASK_ID, taskId)
                    putExtra(SmartAlarmScheduler.EXTRA_TITLE, title)
                    putExtra(SmartAlarmScheduler.EXTRA_NOTIF_ID, notifId)
                }
                val dismissPi = PendingIntent.getBroadcast(
                    context,
                    notifId + 101,
                    dismissIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )

                val snoozeIntent = Intent(context, SmartAlarmReceiver::class.java).apply {
                    this.action = SmartAlarmScheduler.ACTION_SNOOZE
                    putExtra(SmartAlarmScheduler.EXTRA_TYPE, type)
                    putExtra(SmartAlarmScheduler.EXTRA_ITEM_ID, itemId)
                    putExtra(SmartAlarmScheduler.EXTRA_TASK_ID, taskId)
                    putExtra(SmartAlarmScheduler.EXTRA_TITLE, title)
                    putExtra(SmartAlarmScheduler.EXTRA_MESSAGE, message)
                    putExtra(SmartAlarmScheduler.EXTRA_NOTIF_ID, notifId)
                    putExtra(SmartAlarmScheduler.EXTRA_SNOOZE_MIN, snoozeMin)
                }
                val snoozePi = PendingIntent.getBroadcast(
                    context,
                    notifId + 202,
                    snoozeIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )

                val builder = NotificationCompat.Builder(context, channel)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle(title)
                    .setContentText(message)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                    .setPriority(NotificationCompat.PRIORITY_MAX)
                    .setCategory(if (type == "ALARM") NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)
                    .setAutoCancel(true)
                    .setContentIntent(openPi)
                    .addAction(0, "Dismiss", dismissPi)
                    .addAction(0, "Snooze ${snoozeMin}m", snoozePi)

                if (taskId.isNotBlank()) {
                    val completeIntent = Intent(context, SmartAlarmReceiver::class.java).apply {
                        this.action = SmartAlarmScheduler.ACTION_COMPLETE
                        putExtra(SmartAlarmScheduler.EXTRA_TYPE, type)
                        putExtra(SmartAlarmScheduler.EXTRA_ITEM_ID, itemId)
                        putExtra(SmartAlarmScheduler.EXTRA_TASK_ID, taskId)
                        putExtra(SmartAlarmScheduler.EXTRA_TITLE, title)
                        putExtra(SmartAlarmScheduler.EXTRA_NOTIF_ID, notifId)
                    }
                    val completePi = PendingIntent.getBroadcast(
                        context,
                        notifId + 303,
                        completeIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    builder.addAction(0, "Done", completePi)
                }

                try {
                    nm?.notify(notifId, builder.build())
                } catch (_: SecurityException) {}

                SmartProductivityStore.appendLog(
                    context,
                    NotificationLogItem(
                        relatedId = itemId,
                        taskId = taskId,
                        type = type,
                        title = title,
                        message = message,
                        state = "TRIGGERED"
                    )
                )

                // Schedule next occurrence if recurring
                val rule = try { RecurrenceRule.valueOf(recName) } catch (_: Exception) { RecurrenceRule.NONE }
                val nextAt = SmartAlarmScheduler.computeNextOccurrence(System.currentTimeMillis(), rule)
                if (nextAt != null) {
                    SmartAlarmScheduler.scheduleTrigger(
                        context = context,
                        type = type,
                        itemId = itemId,
                        taskId = taskId,
                        title = title,
                        message = message,
                        triggerAtMillis = nextAt,
                        notificationId = notifId,
                        snoozeMinutes = snoozeMin,
                        recurrence = rule,
                        vibrate = vibrate
                    )
                }
            }
        }
    }
}

class BootRescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        SmartAlarmScheduler.rescheduleAllForBoot(context)
    }
}

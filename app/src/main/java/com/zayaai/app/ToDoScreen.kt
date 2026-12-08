package com.zayaai.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zayaai.app.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun ToDoScreen(viewModel: ToDoViewModel, paddingValues: PaddingValues) {
    val smartVm: SmartProductivityViewModel = viewModel()
    val context = LocalContext.current
    val isDark = LocalIsDarkTheme.current

    var activeTab by remember { mutableIntStateOf(0) } // 0=Tasks, 1=Alarms, 2=Calendar, 3=Timers, 4=History
    var showCreateTaskDialog by remember { mutableStateOf(false) }
    var showCreateAlarmDialog by remember { mutableStateOf(false) }
    var nlInput by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        smartVm.loadAll(context)
    }

    // Confirmation Dialog for Natural Language Task Creation
    smartVm.nlDraft?.let { draft ->
        AlertDialog(
            onDismissRequest = { smartVm.nlDraft = null },
            title = { Text("Confirm Smart Task") },
            text = { Text(draft.summary) },
            confirmButton = {
                Button(
                    onClick = {
                        smartVm.createTask(
                            context = context,
                            title = draft.title,
                            dueAt = draft.dueAt,
                            recurrence = draft.recurrence,
                            reminderOffsetsMin = if (draft.dueAt != null) listOf(0) else emptyList(),
                            createAlarm = draft.isAlarm
                        )
                        nlInput = ""
                        smartVm.nlDraft = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BurntOrange)
                ) { Text("Create", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { smartVm.nlDraft = null }) { Text("Cancel") }
            }
        )
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues),
        containerColor = if (isDark) DarkBackground else PearlBackground,
        floatingActionButton = {
            if (activeTab == 0 || activeTab == 1) {
                FloatingActionButton(
                    onClick = {
                        if (activeTab == 1) showCreateAlarmDialog = true else showCreateTaskDialog = true
                    },
                    containerColor = BurntOrange,
                    contentColor = Color.White,
                    shape = CircleShape
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Add")
                }
            }
        }
    ) { inner ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .padding(horizontal = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Smart Productivity Studio",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = "Tasks, Smart Alarms, Reminders, Calendar & Focus Timers",
                style = MaterialTheme.typography.bodySmall,
                color = if (isDark) DarkTextSecondary else SecondaryWarmGray
            )

            Spacer(modifier = Modifier.height(10.dp))

            // ─── Section Tabs ───
            val tabs = listOf("Tasks", "Alarms", "Calendar", "Timers", "History")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                tabs.forEachIndexed { idx, label ->
                    val selected = activeTab == idx
                    Surface(
                        shape = RoundedCornerShape(50.dp),
                        color = if (selected) BurntOrange else if (isDark) DarkSurface else WhiteSurface,
                        border = BorderStroke(1.dp, if (selected) BurntOrange else if (isDark) DarkBorder else WarmBorder),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50.dp))
                            .clickable { activeTab = idx }
                    ) {
                        Text(
                            text = label,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) Color.White else if (isDark) DarkTextPrimary else CharcoalText
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            when (activeTab) {
                0 -> TasksDashboardTab(
                    smartVm = smartVm,
                    nlInput = nlInput,
                    onNlChange = { nlInput = it },
                    onParseNl = { smartVm.parseNaturalLanguage(nlInput) }
                )
                1 -> AlarmsRemindersTab(smartVm = smartVm)
                2 -> CalendarTab(smartVm = smartVm, onAddTaskForDate = { showCreateTaskDialog = true })
                3 -> TimersTab(smartVm = smartVm)
                4 -> NotificationCenterTab(smartVm = smartVm)
            }
        }
    }

    if (showCreateTaskDialog) {
        CreateTaskDialog(
            categories = smartVm.categories,
            onDismiss = { showCreateTaskDialog = false },
            onSave = { title, desc, cat, prio, dueAt, offsets, alarm, rec ->
                smartVm.createTask(
                    context = context,
                    title = title,
                    description = desc,
                    category = cat,
                    priority = prio,
                    dueAt = dueAt,
                    recurrence = rec,
                    reminderOffsetsMin = offsets,
                    createAlarm = alarm
                )
                showCreateTaskDialog = false
            }
        )
    }

    if (showCreateAlarmDialog) {
        CreateAlarmDialog(
            onDismiss = { showCreateAlarmDialog = false },
            onSave = { title, atMillis, rec, snooze ->
                smartVm.addAlarm(
                    context = context,
                    title = title,
                    scheduledAt = atMillis,
                    recurrence = rec,
                    snoozeDurationMin = snooze
                )
                showCreateAlarmDialog = false
            }
        )
    }
}

@Composable
private fun TasksDashboardTab(
    smartVm: SmartProductivityViewModel,
    nlInput: String,
    onNlChange: (String) -> Unit,
    onParseNl: () -> Unit
) {
    val context = LocalContext.current
    val isDark = LocalIsDarkTheme.current
    val now = System.currentTimeMillis()

    val all = smartVm.tasks.filter { it.status != TaskStatus.ARCHIVED }
    val completedCount = all.count { it.status == TaskStatus.COMPLETED }
    val overdueCount = all.count { smartVm.isTaskOverdue(it, now) }
    val pendingCount = all.count { it.status != TaskStatus.COMPLETED }
    val progress = if (all.isEmpty()) 0f else completedCount.toFloat() / all.size

    val filters = listOf("All Tasks", "My Day", "Upcoming", "Important", "Overdue", "Completed")
    val filtered = remember(smartVm.tasks, smartVm.selectedDashboardFilter, smartVm.searchQuery) {
        val q = smartVm.searchQuery.trim().lowercase()
        val endOfToday = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 23); set(Calendar.MINUTE, 59); set(Calendar.SECOND, 59)
        }.timeInMillis
        all.filter { t ->
            val matchesFilter = when (smartVm.selectedDashboardFilter) {
                "My Day" -> t.dueAt == null || t.dueAt <= endOfToday
                "Upcoming" -> t.dueAt != null && t.dueAt > now && t.status != TaskStatus.COMPLETED
                "Important" -> t.priority == TaskPriority.URGENT || t.priority == TaskPriority.HIGH
                "Overdue" -> smartVm.isTaskOverdue(t, now)
                "Completed" -> t.status == TaskStatus.COMPLETED
                else -> true
            }
            val matchesQuery = q.isEmpty() || t.title.lowercase().contains(q) || t.category.lowercase().contains(q)
            matchesFilter && matchesQuery
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 84.dp)
    ) {
        item {
            // Stats Summary Row
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatPill("Pending", "$pendingCount", BurntOrange, Modifier.weight(1f))
                StatPill("Done", "$completedCount", EmeraldGreen, Modifier.weight(1f))
                StatPill("Overdue", "$overdueCount", Color(0xFFD95D48), Modifier.weight(1f))
                StatPill("Alarms", "${smartVm.alarms.count { it.enabled }}", ChampagneGold, Modifier.weight(1f))
            }
            Spacer(modifier = Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = EmeraldGreen,
                trackColor = if (isDark) DarkSurfaceVariant else WarmBorder
            )
        }

        item {
            // Natural Language Smart Task Bar
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = nlInput,
                    onValueChange = onNlChange,
                    placeholder = { Text("e.g. Remind me tomorrow at 9 AM...", fontSize = 13.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = onParseNl,
                    enabled = nlInput.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = BurntOrange),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = "Smart Add", tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
        }

        item {
            OutlinedTextField(
                value = smartVm.searchQuery,
                onValueChange = { smartVm.searchQuery = it },
                placeholder = { Text("Search tasks & categories...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                filters.forEach { f ->
                    FilterChip(
                        selected = smartVm.selectedDashboardFilter == f,
                        onClick = { smartVm.selectedDashboardFilter = f },
                        label = { Text(f, fontSize = 12.sp) }
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                ZayaGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Rounded.Checklist, contentDescription = null, tint = BurntOrange, modifier = Modifier.size(36.dp))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("You're all caught up!", fontWeight = FontWeight.Bold)
                        Text("Tap + or type a natural-language task above.", style = MaterialTheme.typography.bodySmall, color = SecondaryWarmGray)
                    }
                }
            }
        } else {
            items(filtered, key = { it.id }) { task ->
                val overdue = smartVm.isTaskOverdue(task, now)
                val taskRemCount = smartVm.reminders.count { it.taskId == task.id && it.enabled }
                ZayaGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    borderColor = if (overdue) Color(0xFFD95D48).copy(alpha = 0.6f) else null
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = task.status == TaskStatus.COMPLETED,
                            onCheckedChange = { smartVm.toggleTaskCompletion(context, task) },
                            colors = CheckboxDefaults.colors(checkedColor = EmeraldGreen)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = task.title,
                                fontWeight = FontWeight.SemiBold,
                                textDecoration = if (task.status == TaskStatus.COMPLETED) TextDecoration.LineThrough else null,
                                color = if (task.status == TaskStatus.COMPLETED) SecondaryWarmGray else MaterialTheme.colorScheme.onSurface
                            )
                            val dueStr = task.dueAt?.let {
                                SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(it))
                            } ?: "No due date"
                            Text(
                                text = "${task.category} • ${task.priority.label} • $dueStr" +
                                    (if (taskRemCount > 0) " • ${taskRemCount}R" else "") +
                                    (if (overdue) " • OVERDUE" else ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (overdue) Color(0xFFD95D48) else SecondaryWarmGray,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = { smartVm.duplicateTask(context, task) }) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Duplicate", tint = ChampagneGold, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { smartVm.deleteTask(context, task.id) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = Color(0xFFD95D48), modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatPill(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    ZayaGlassCard(modifier = modifier, cornerRadius = 14.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = color)
            Text(label, fontSize = 11.sp, color = SecondaryWarmGray)
        }
    }
}

@Composable
private fun AlarmsRemindersTab(smartVm: SmartProductivityViewModel) {
    val context = LocalContext.current
    val exactOk = remember { SmartAlarmScheduler.canScheduleExactAlarms(context) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 84.dp)
    ) {
        if (!exactOk) {
            item {
                ZayaGlassCard(borderColor = ChampagneGold, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("Exact Alarm Permission Recommended", fontWeight = FontWeight.Bold, color = BurntOrange)
                        Text("Allow exact alarms in Android Settings for pinpoint reminder timing.", style = MaterialTheme.typography.bodySmall)
                        Spacer(modifier = Modifier.height(6.dp))
                        OutlinedButton(onClick = { SmartAlarmScheduler.openExactAlarmSettings(context) }) {
                            Text("Open Alarm Settings")
                        }
                    }
                }
            }
        }

        item {
            Text("Smart Alarms (${smartVm.alarms.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        if (smartVm.alarms.isEmpty()) {
            item {
                Text("No alarms scheduled. Tap + to create an alarm.", style = MaterialTheme.typography.bodySmall, color = SecondaryWarmGray)
            }
        } else {
            items(smartVm.alarms, key = { it.id }) { alarm ->
                ZayaGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Alarm, contentDescription = null, tint = BurntOrange)
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(alarm.title, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(alarm.scheduledAt))} • ${alarm.recurrence.label} • Snooze ${alarm.snoozeDurationMin}m",
                                style = MaterialTheme.typography.bodySmall,
                                color = SecondaryWarmGray
                            )
                        }
                        Switch(checked = alarm.enabled, onCheckedChange = { smartVm.toggleAlarm(context, alarm) })
                        IconButton(onClick = { smartVm.deleteAlarm(context, alarm.id) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = Color(0xFFD95D48))
                        }
                    }
                }
            }
        }

        item {
            Spacer(modifier = Modifier.height(8.dp))
            Text("Task Reminders (${smartVm.reminders.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        if (smartVm.reminders.isEmpty()) {
            item {
                Text("No reminders yet. Add a task with a due date to attach multiple reminders.", style = MaterialTheme.typography.bodySmall, color = SecondaryWarmGray)
            }
        } else {
            items(smartVm.reminders, key = { it.id }) { rem ->
                ZayaGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.NotificationsActive, contentDescription = null, tint = EmeraldGreen)
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(rem.title, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(rem.scheduledAt))} • ${rem.offsetLabel}",
                                style = MaterialTheme.typography.bodySmall,
                                color = SecondaryWarmGray
                            )
                        }
                        IconButton(onClick = { smartVm.deleteReminder(context, rem.id) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = Color(0xFFD95D48))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarTab(smartVm: SmartProductivityViewModel, onAddTaskForDate: () -> Unit) {
    var selectedCal by remember { mutableStateOf(Calendar.getInstance()) }
    val monthFmt = SimpleDateFormat("MMMM yyyy", Locale.getDefault())
    val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
    val selectedDayKey = dayFmt.format(selectedCal.time)

    val dayTasks = smartVm.tasks.filter { t ->
        t.dueAt != null && dayFmt.format(Date(t.dueAt)) == selectedDayKey
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ZayaGlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = {
                        selectedCal = (selectedCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
                    }) { Icon(Icons.Rounded.ChevronLeft, contentDescription = "Prev Day") }
                    Text(
                        SimpleDateFormat("EEE, dd MMM yyyy", Locale.getDefault()).format(selectedCal.time),
                        fontWeight = FontWeight.Bold,
                        color = BurntOrange
                    )
                    IconButton(onClick = {
                        selectedCal = (selectedCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
                    }) { Icon(Icons.Rounded.ChevronRight, contentDescription = "Next Day") }
                }
                Text(monthFmt.format(selectedCal.time), style = MaterialTheme.typography.labelSmall, color = SecondaryWarmGray)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Scheduled for Day (${dayTasks.size})", fontWeight = FontWeight.Bold)
            TextButton(onClick = onAddTaskForDate) { Text("+ Add Task", color = BurntOrange) }
        }

        if (dayTasks.isEmpty()) {
            Text("No tasks scheduled on this date.", style = MaterialTheme.typography.bodySmall, color = SecondaryWarmGray)
        } else {
            dayTasks.forEach { t ->
                ZayaGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.EventNote, contentDescription = null, tint = EmeraldGreen)
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(t.title, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${t.category} • ${SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(t.dueAt!!))}",
                                style = MaterialTheme.typography.bodySmall,
                                color = SecondaryWarmGray
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimersTab(smartVm: SmartProductivityViewModel) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Pomodoro Focus Timer
        ZayaGlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Pomodoro Focus (${smartVm.pomodoroPhase}) • Cycles: ${smartVm.pomodoroCycleCount}", fontWeight = FontWeight.Bold, color = BurntOrange)
                Spacer(modifier = Modifier.height(8.dp))
                val min = smartVm.pomodoroRemainingSec / 60
                val sec = smartVm.pomodoroRemainingSec % 60
                Text(String.format("%02d:%02d", min, sec), fontSize = 36.sp, fontWeight = FontWeight.ExtraBold)
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { if (smartVm.pomodoroRunning) smartVm.pausePomodoro(context) else smartVm.startPomodoro(context) },
                        colors = ButtonDefaults.buttonColors(containerColor = BurntOrange)
                    ) { Text(if (smartVm.pomodoroRunning) "Pause" else "Start", color = Color.White) }
                    OutlinedButton(onClick = { smartVm.resetPomodoro(context) }) { Text("Reset") }
                    OutlinedButton(onClick = { smartVm.advancePomodoroPhase() }) { Text("Skip") }
                }
            }
        }

        // 2. Countdown Timer
        ZayaGlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Countdown Timer", fontWeight = FontWeight.Bold, color = EmeraldGreen)
                Spacer(modifier = Modifier.height(6.dp))
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(5, 10, 15, 30, 45, 60).forEach { m ->
                        FilterChip(
                            selected = smartVm.countdownTotalSec == m * 60L,
                            onClick = { smartVm.setCountdownMinutes(m) },
                            label = { Text("${m}m") }
                        )
                    }
                }
                val cMin = smartVm.countdownRemainingSec / 60
                val cSec = smartVm.countdownRemainingSec % 60
                Text(String.format("%02d:%02d", cMin, cSec), fontSize = 32.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { if (smartVm.countdownRunning) smartVm.pauseCountdown(context) else smartVm.startCountdown(context) },
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldGreen)
                    ) { Text(if (smartVm.countdownRunning) "Pause" else "Start", color = Color.White) }
                    OutlinedButton(onClick = { smartVm.resetCountdown(context) }) { Text("Reset") }
                }
            }
        }

        // 3. Stopwatch
        ZayaGlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Stopwatch", fontWeight = FontWeight.Bold, color = ChampagneGold)
                val totalSec = smartVm.stopwatchElapsedMs / 1000
                val cs = (smartVm.stopwatchElapsedMs % 1000) / 10
                Text(String.format("%02d:%02d.%02d", totalSec / 60, totalSec % 60, cs), fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { if (smartVm.stopwatchRunning) smartVm.pauseStopwatch() else smartVm.startStopwatch() },
                        colors = ButtonDefaults.buttonColors(containerColor = BurntOrange)
                    ) { Text(if (smartVm.stopwatchRunning) "Pause" else "Start", color = Color.White) }
                    OutlinedButton(onClick = { smartVm.lapStopwatch() }, enabled = smartVm.stopwatchRunning) { Text("Lap") }
                    OutlinedButton(onClick = { smartVm.resetStopwatch() }) { Text("Reset") }
                }
                if (smartVm.stopwatchLaps.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    smartVm.stopwatchLaps.take(5).forEachIndexed { i, ms ->
                        val s = ms / 1000
                        Text("Lap ${smartVm.stopwatchLaps.size - i}: ${String.format("%02d:%02d.%02d", s / 60, s % 60, (ms % 1000) / 10)}", fontSize = 12.sp, color = SecondaryWarmGray)
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationCenterTab(smartVm: SmartProductivityViewModel) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { smartVm.loadAll(context) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 84.dp)
    ) {
        item {
            Text("Notification Center (${smartVm.notificationLogs.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        if (smartVm.notificationLogs.isEmpty()) {
            item {
                Text("No notification history yet. Alarms, reminders, and timers will log here.", style = MaterialTheme.typography.bodySmall, color = SecondaryWarmGray)
            }
        } else {
            items(smartVm.notificationLogs, key = { it.id }) { log ->
                ZayaGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            when (log.type) {
                                "ALARM" -> Icons.Rounded.Alarm
                                "TIMER" -> Icons.Rounded.Timer
                                else -> Icons.Rounded.Notifications
                            },
                            contentDescription = null,
                            tint = BurntOrange
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${log.title} [${log.state}]", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Text(
                                "${log.message} • ${SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(log.timestamp))}",
                                style = MaterialTheme.typography.bodySmall,
                                color = SecondaryWarmGray
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CreateTaskDialog(
    categories: List<String>,
    onDismiss: () -> Unit,
    onSave: (String, String, String, TaskPriority, Long?, List<Int>, Boolean, RecurrenceRule) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var selectedCat by remember { mutableStateOf(categories.firstOrNull() ?: "Personal") }
    var selectedPrio by remember { mutableStateOf(TaskPriority.MEDIUM) }
    var selectedShortcut by remember { mutableIntStateOf(0) } // 0=Today+1h, 1=Tomorrow 9AM, 2=Next Week, 3=None
    var attach15MinBefore by remember { mutableStateOf(true) }
    var attach1DayBefore by remember { mutableStateOf(false) }
    var createAlarm by remember { mutableStateOf(false) }
    var recurrence by remember { mutableStateOf(RecurrenceRule.NONE) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Smart Task") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Task Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Description (optional)") }, modifier = Modifier.fillMaxWidth())

                Text("Priority", style = MaterialTheme.typography.labelMedium)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TaskPriority.entries.forEach { p ->
                        FilterChip(selected = selectedPrio == p, onClick = { selectedPrio = p }, label = { Text(p.label, fontSize = 11.sp) })
                    }
                }

                Text("Category", style = MaterialTheme.typography.labelMedium)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    categories.take(6).forEach { c ->
                        FilterChip(selected = selectedCat == c, onClick = { selectedCat = c }, label = { Text(c, fontSize = 11.sp) })
                    }
                }

                Text("Due Schedule", style = MaterialTheme.typography.labelMedium)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("In 1 hr", "Tomorrow 9AM", "Next Week", "No Date").forEachIndexed { idx, lbl ->
                        FilterChip(selected = selectedShortcut == idx, onClick = { selectedShortcut = idx }, label = { Text(lbl, fontSize = 11.sp) })
                    }
                }

                Text("Recurrence", style = MaterialTheme.typography.labelMedium)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    RecurrenceRule.entries.forEach { r ->
                        FilterChip(selected = recurrence == r, onClick = { recurrence = r }, label = { Text(r.label, fontSize = 11.sp) })
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = attach15MinBefore, onCheckedChange = { attach15MinBefore = it })
                    Text("Remind 15m before & at due time", fontSize = 12.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = attach1DayBefore, onCheckedChange = { attach1DayBefore = it })
                    Text("Also remind 1 day before", fontSize = 12.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = createAlarm, onCheckedChange = { createAlarm = it })
                    Text("Trigger Smart Alarm", fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (title.isBlank()) return@Button
                    val cal = Calendar.getInstance()
                    val dueAt = when (selectedShortcut) {
                        0 -> { cal.add(Calendar.HOUR_OF_DAY, 1); cal.timeInMillis }
                        1 -> { cal.add(Calendar.DAY_OF_YEAR, 1); cal.set(Calendar.HOUR_OF_DAY, 9); cal.set(Calendar.MINUTE, 0); cal.timeInMillis }
                        2 -> { cal.add(Calendar.WEEK_OF_YEAR, 1); cal.set(Calendar.HOUR_OF_DAY, 9); cal.set(Calendar.MINUTE, 0); cal.timeInMillis }
                        else -> null
                    }
                    val offsets = buildList {
                        add(0)
                        if (attach15MinBefore) add(15)
                        if (attach1DayBefore) add(1440)
                    }
                    onSave(title, desc, selectedCat, selectedPrio, dueAt, offsets, createAlarm, recurrence)
                },
                colors = ButtonDefaults.buttonColors(containerColor = BurntOrange)
            ) { Text("Save Task", color = Color.White) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun CreateAlarmDialog(
    onDismiss: () -> Unit,
    onSave: (String, Long, RecurrenceRule, Int) -> Unit
) {
    var title by remember { mutableStateOf("Study & Task Alarm") }
    var minutesFromNow by remember { mutableIntStateOf(5) }
    var recurrence by remember { mutableStateOf(RecurrenceRule.NONE) }
    var snoozeMin by remember { mutableIntStateOf(10) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Smart Alarm") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Alarm Title") }, singleLine = true)
                Text("Ring in:", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1, 5, 15, 30, 60).forEach { m ->
                        FilterChip(selected = minutesFromNow == m, onClick = { minutesFromNow = m }, label = { Text("${m}m") })
                    }
                }
                Text("Snooze Duration:", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(5, 10, 15, 30).forEach { s ->
                        FilterChip(selected = snoozeMin == s, onClick = { snoozeMin = s }, label = { Text("${s}m") })
                    }
                }
                Text("Repeat:", style = MaterialTheme.typography.labelMedium)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    RecurrenceRule.entries.forEach { r ->
                        FilterChip(selected = recurrence == r, onClick = { recurrence = r }, label = { Text(r.label, fontSize = 11.sp) })
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trigger = System.currentTimeMillis() + minutesFromNow * 60_000L
                    onSave(title.ifBlank { "Alarm" }, trigger, recurrence, snoozeMin)
                },
                colors = ButtonDefaults.buttonColors(containerColor = BurntOrange)
            ) { Text("Set Alarm", color = Color.White) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

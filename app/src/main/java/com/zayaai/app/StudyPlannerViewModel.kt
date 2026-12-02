package com.zayaai.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class StudyPlannerViewModel(private val repository: AiZayaRepository) : ViewModel() {

    val studyPlans: StateFlow<List<StudyPlanEntity>> = repository.allStudyPlans
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun addPlan(subject: String, date: Long, startTime: String, endTime: String, context: android.content.Context? = null) {
        viewModelScope.launch {
            repository.insertStudyPlan(
                StudyPlanEntity(
                    subject = subject,
                    date = date,
                    startTime = startTime,
                    endTime = endTime
                )
            )
            context?.let {
                com.zayaai.app.events.EventsNotificationHelper.showNotification(
                    context = it,
                    notificationId = ("study_${subject}_${System.currentTimeMillis()}").hashCode(),
                    title = "Study Plan Remaining",
                    message = "Reminder: \"$subject\" ($startTime - $endTime) is scheduled in your Study Planner.",
                    subText = "AI ZAYA Study Planner"
                )
            }
        }
    }

    fun deletePlan(plan: StudyPlanEntity) {
        viewModelScope.launch {
            repository.deleteStudyPlan(plan)
        }
    }
}


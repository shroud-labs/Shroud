package com.shroudlabs.shroud.feature.projects.importing

import androidx.annotation.StringRes
import androidx.compose.foundation.text.input.TextFieldState
import com.shroudlabs.shroud.core.domain.ProjectId

sealed interface ImportProjectUiState {
    data class Form(
        val link: TextFieldState,
        @param:StringRes val error: Int?,
        val isOnline: Boolean,
        val canCheck: Boolean,
    ) : ImportProjectUiState

    data class Working(@param:StringRes val stepLabel: Int) : ImportProjectUiState

    data class Report(
        val repoFullName: String,
        val isSupported: Boolean,
        val canRun: Boolean,
        val checks: List<ReportCheck>,
        /** Why Shroud can't run a supported app yet, one sentence each. */
        val problems: List<ReportProblem>,
    ) : ImportProjectUiState
}

data class ReportCheck(
    @param:StringRes val label: Int,
    val passed: Boolean,
)

data class ReportProblem(
    @param:StringRes val text: Int,
    val args: List<String> = emptyList(),
)

interface ImportProjectContract {
    fun onCheck()
    fun onAdd()
    fun onBack()
}

sealed interface ImportProjectUiEvent {
    data class Added(val id: ProjectId) : ImportProjectUiEvent
    data object Close : ImportProjectUiEvent
}

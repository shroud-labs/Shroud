package com.shroudlabs.shroud.feature.projects.create

import androidx.annotation.StringRes
import androidx.compose.foundation.text.input.TextFieldState
import com.shroudlabs.shroud.core.domain.ProjectId

sealed interface CreateProjectUiState {
    data object Loading : CreateProjectUiState

    /** The fields are edited in place by the text fields, so typing never waits for a state round trip. */
    data class Form(
        val appName: TextFieldState,
        val packageName: TextFieldState,
        val repoName: TextFieldState,
        val repoOwner: String,
        @param:StringRes val appNameError: Int?,
        @param:StringRes val packageNameError: Int?,
        @param:StringRes val repoNameError: Int?,
        @param:StringRes val failureMessage: Int?,
        val isOnline: Boolean,
    ) : CreateProjectUiState

    data class Working(
        @param:StringRes val stepLabel: Int,
        val stepNumber: Int,
        val stepCount: Int,
    ) : CreateProjectUiState

    /** The app exists on the device; [CreateProjectContract.onRetry] finishes the GitHub steps. */
    data class Failed(@param:StringRes val message: Int) : CreateProjectUiState
}

interface CreateProjectContract {
    fun onCreate()
    fun onRetry()
    fun onBack()
}

sealed interface CreateProjectUiEvent {
    data class Created(val id: ProjectId) : CreateProjectUiEvent
    data object Close : CreateProjectUiEvent
}

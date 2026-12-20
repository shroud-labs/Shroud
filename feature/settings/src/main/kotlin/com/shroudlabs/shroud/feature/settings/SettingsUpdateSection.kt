package com.shroudlabs.shroud.feature.settings

import android.text.format.Formatter
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.shroudlabs.shroud.core.designsystem.component.ShroudButton
import com.shroudlabs.shroud.core.designsystem.component.ShroudButtonStyle
import com.shroudlabs.shroud.core.designsystem.theme.ShroudTheme
import com.shroudlabs.shroud.engine.apk.UpdateProblem
import com.shroudlabs.shroud.engine.apk.UpdateState

@Composable
internal fun UpdateSection(update: UpdateUi, contract: SettingsContract) {
    Section(stringResource(R.string.settings_update_heading), modifier = Modifier.testTag("settings_update")) {
        Body(stringResource(R.string.settings_update_current, update.currentVersion))
        when (val state = update.state) {
            UpdateState.NotChecked -> CheckButton(contract)
            UpdateState.Checking -> Body(stringResource(R.string.settings_update_checking), announce = true)
            UpdateState.UpToDate -> {
                Body(stringResource(R.string.settings_update_up_to_date), announce = true)
                CheckButton(contract)
            }
            is UpdateState.Available -> {
                val size = Formatter.formatShortFileSize(LocalContext.current, state.sizeBytes)
                Body(stringResource(R.string.settings_update_available, state.version, size), announce = true)
                if (state.notes.isNotEmpty()) {
                    Text(
                        text = state.notes,
                        style = ShroudTheme.typography.bodyMedium,
                        maxLines = NOTES_MAX_LINES,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                ShroudButton(
                    text = stringResource(R.string.settings_update_install),
                    onClick = contract::onInstallUpdate,
                    modifier = Modifier.testTag("settings_update_install"),
                )
            }
            is UpdateState.Downloading -> {
                Body(
                    stringResource(R.string.settings_update_downloading, state.version, (state.progress * 100).toInt()),
                )
                LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
            }
            is UpdateState.Installing -> Body(stringResource(R.string.settings_update_installing), announce = true)
            is UpdateState.Failed -> FailedUpdate(state, contract)
        }
    }
}

@Composable
private fun FailedUpdate(state: UpdateState.Failed, contract: SettingsContract) {
    Body(stringResource(state.problem.message()), isError = true, announce = true)
    if (state.problem == UpdateProblem.SignatureMismatch) {
        ShroudButton(
            text = stringResource(R.string.settings_update_open_page),
            onClick = contract::onOpenReleasePage,
            style = ShroudButtonStyle.Secondary,
        )
        return
    }
    ShroudButton(
        text = stringResource(R.string.settings_update_try_again),
        onClick = if (state.version != null) contract::onInstallUpdate else contract::onCheckForUpdate,
        style = ShroudButtonStyle.Secondary,
        modifier = Modifier.testTag("settings_update_retry"),
    )
}

@Composable
private fun CheckButton(contract: SettingsContract) {
    ShroudButton(
        text = stringResource(R.string.settings_update_check),
        onClick = contract::onCheckForUpdate,
        style = ShroudButtonStyle.Text,
        modifier = Modifier.testTag("settings_update_check"),
    )
}

private fun UpdateProblem.message(): Int = when (this) {
    UpdateProblem.Offline -> R.string.settings_update_error_offline
    UpdateProblem.CheckFailed -> R.string.settings_update_error_check
    UpdateProblem.Corrupt -> R.string.settings_update_error_corrupt
    UpdateProblem.Cancelled -> R.string.settings_update_error_cancelled
    UpdateProblem.SignatureMismatch -> R.string.settings_update_error_signature
    UpdateProblem.NoSpace -> R.string.settings_update_error_space
    UpdateProblem.InstallFailed -> R.string.settings_update_error_install
}

private const val NOTES_MAX_LINES = 6

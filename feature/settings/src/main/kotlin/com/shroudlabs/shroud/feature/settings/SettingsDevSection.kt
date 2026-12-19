package com.shroudlabs.shroud.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import com.shroudlabs.shroud.core.designsystem.component.ShroudButton
import com.shroudlabs.shroud.core.designsystem.component.ShroudButtonStyle
import com.shroudlabs.shroud.core.designsystem.theme.ShroudSpacing
import com.shroudlabs.shroud.core.designsystem.theme.ShroudTheme

/** Debug builds only: callers guard it with `BuildConfig.DEBUG`, so R8 removes it from release builds. */
@Composable
internal fun DevSection(dev: DevUi, contract: SettingsContract) {
    Section(stringResource(R.string.settings_dev_heading), modifier = Modifier.testTag("settings_dev")) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ShroudSpacing.sm),
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(value = dev.devMode, onValueChange = contract::onDevModeChange, role = Role.Switch)
                .testTag("settings_dev_mode"),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.settings_dev_mode), style = ShroudTheme.typography.bodyLarge)
                Body(stringResource(R.string.settings_dev_mode_detail))
            }
            Switch(checked = dev.devMode, onCheckedChange = null)
        }
        Body(stringResource(if (dev.botTokenSaved) R.string.settings_dev_bot_saved else R.string.settings_dev_bot_missing))
        OutlinedSecureTextField(
            state = dev.botTokenField,
            label = { Text(stringResource(R.string.settings_dev_bot_label)) },
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
            onKeyboardAction = { contract.onSaveBotToken() },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_dev_bot_field"),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(ShroudSpacing.sm)) {
            ShroudButton(
                text = stringResource(R.string.settings_dev_bot_save),
                onClick = contract::onSaveBotToken,
                style = ShroudButtonStyle.Secondary,
            )
            if (dev.botTokenSaved) {
                ShroudButton(
                    text = stringResource(R.string.settings_dev_bot_remove),
                    onClick = contract::onRemoveBotToken,
                    style = ShroudButtonStyle.Text,
                )
            }
        }
    }
}

package com.shroudlabs.shroud.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import com.shroudlabs.shroud.core.designsystem.component.ShroudButton
import com.shroudlabs.shroud.core.designsystem.component.ShroudButtonStyle
import com.shroudlabs.shroud.core.designsystem.theme.ShroudSpacing
import com.shroudlabs.shroud.core.designsystem.theme.ShroudTheme
import com.shroudlabs.shroud.core.domain.AgentModel
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

@Composable
internal fun Section(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(ShroudSpacing.sm), modifier = modifier.fillMaxWidth()) {
        Text(text = title, style = ShroudTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        content()
    }
}

@Composable
internal fun Body(text: String, modifier: Modifier = Modifier, isError: Boolean = false, announce: Boolean = false) {
    Text(
        text = text,
        style = ShroudTheme.typography.bodyMedium,
        color = if (isError) ShroudTheme.colors.error else ShroudTheme.colors.onSurfaceVariant,
        modifier = if (announce) modifier.semantics { liveRegion = LiveRegionMode.Polite } else modifier,
    )
}

@Composable
internal fun ApiKeySection(key: ApiKeyUi, contract: SettingsContract) {
    Section(stringResource(R.string.settings_key_heading)) {
        val field = key.field
        if (field == null) {
            Body(stringResource(if (key.justSaved) R.string.settings_key_just_saved else R.string.settings_key_saved), announce = true)
            Row(horizontalArrangement = Arrangement.spacedBy(ShroudSpacing.sm)) {
                ShroudButton(
                    text = stringResource(R.string.settings_key_replace),
                    onClick = contract::onReplaceKey,
                    style = ShroudButtonStyle.Secondary,
                )
                ShroudButton(
                    text = stringResource(R.string.settings_key_remove),
                    onClick = contract::onRemoveKey,
                    style = ShroudButtonStyle.Text,
                    modifier = Modifier.testTag("settings_key_remove"),
                )
            }
            return@Section
        }
        Body(stringResource(R.string.settings_key_intro))
        ShroudButton(
            text = stringResource(R.string.settings_key_get),
            onClick = contract::onGetKey,
            style = ShroudButtonStyle.Text,
        )
        OutlinedSecureTextField(
            state = field,
            label = { Text(stringResource(R.string.settings_key_label)) },
            placeholder = { Text(stringResource(R.string.settings_key_placeholder)) },
            supportingText = key.error?.let { { Text(stringResource(it), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) } },
            isError = key.error != null,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
            onKeyboardAction = { contract.onSaveKey() },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_key_field"),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(ShroudSpacing.sm)) {
            ShroudButton(
                text = stringResource(R.string.settings_key_save),
                onClick = contract::onSaveKey,
                isLoading = key.isChecking,
                modifier = Modifier.testTag("settings_key_save"),
            )
            if (key.isSaved) {
                ShroudButton(
                    text = stringResource(R.string.settings_key_cancel),
                    onClick = contract::onCancelReplaceKey,
                    style = ShroudButtonStyle.Text,
                )
            }
        }
    }
}

@Composable
internal fun ModelSection(selected: AgentModel, contract: SettingsContract) {
    Section(stringResource(R.string.settings_model_heading)) {
        Column(modifier = Modifier.selectableGroup()) {
            AgentModel.entries.forEach { model ->
                val (label, detail) = model.labels()
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(ShroudSpacing.sm),
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(
                            selected = model == selected,
                            onClick = { contract.onModelSelected(model) },
                            role = Role.RadioButton,
                        )
                        .padding(vertical = ShroudSpacing.xs)
                        .testTag("settings_model_${model.name.lowercase()}"),
                ) {
                    RadioButton(selected = model == selected, onClick = null)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(label), style = ShroudTheme.typography.bodyLarge)
                        Body(stringResource(detail))
                    }
                }
            }
        }
    }
}

private fun AgentModel.labels(): Pair<Int, Int> = when (this) {
    AgentModel.Opus -> R.string.settings_model_opus to R.string.settings_model_opus_detail
    AgentModel.Sonnet -> R.string.settings_model_sonnet to R.string.settings_model_sonnet_detail
    AgentModel.Fable -> R.string.settings_model_fable to R.string.settings_model_fable_detail
}

@Composable
internal fun UsageSection(usage: UsageUi, contract: SettingsContract) {
    Section(stringResource(R.string.settings_usage_heading)) {
        if (usage.requests == 0 && usage.estimatedCostUsd == 0.0) {
            Body(stringResource(R.string.settings_usage_none))
        } else {
            Text(
                text = stringResource(R.string.settings_usage_cost, formatUsd(usage.estimatedCostUsd)),
                style = ShroudTheme.typography.headlineSmall,
                modifier = Modifier.testTag("settings_usage_cost"),
            )
            Body(pluralStringResource(R.plurals.settings_usage_requests, usage.requests, usage.requests))
        }
        if (BuildConfig.DEBUG) usage.tokens?.let { tokens ->
            val format = NumberFormat.getIntegerInstance()
            Body(
                stringResource(
                    R.string.settings_usage_tokens,
                    format.format(tokens.inputTokens),
                    format.format(tokens.outputTokens),
                    format.format(tokens.cacheReadTokens),
                    format.format(tokens.cacheWriteTokens),
                ),
            )
        }
        Body(stringResource(R.string.settings_usage_note))
        ShroudButton(
            text = stringResource(R.string.settings_usage_console),
            onClick = contract::onOpenConsole,
            style = ShroudButtonStyle.Text,
        )
    }
}

// Anthropic bills in US dollars; cents are enough, and tiny amounts still show as "$0.01".
private fun formatUsd(amount: Double): String {
    val format = NumberFormat.getCurrencyInstance(Locale.getDefault()).apply {
        currency = Currency.getInstance("USD")
        minimumFractionDigits = 2
        maximumFractionDigits = 2
    }
    return format.format(if (amount in 0.0..0.01 && amount > 0) 0.01 else amount)
}

@Composable
internal fun GitHubSection(github: GitHubUi, contract: SettingsContract) {
    Section(stringResource(R.string.settings_github_heading)) {
        when (github) {
            GitHubUi.Checking -> Body(stringResource(R.string.settings_github_checking))
            is GitHubUi.SignedOut, GitHubUi.Starting -> {
                Body(stringResource(R.string.settings_github_intro))
                (github as? GitHubUi.SignedOut)?.error?.let { Body(stringResource(it), isError = true, announce = true) }
                ShroudButton(
                    text = stringResource(R.string.settings_github_sign_in),
                    onClick = contract::onSignIn,
                    isLoading = github == GitHubUi.Starting,
                    modifier = Modifier.testTag("settings_github_sign_in"),
                )
            }
            is GitHubUi.WaitingForApproval -> SignInCode(github, contract)
            is GitHubUi.SignedIn -> {
                Body(stringResource(R.string.settings_github_signed_in, github.login), announce = true)
                ShroudButton(
                    text = stringResource(R.string.settings_github_sign_out),
                    onClick = contract::onSignOut,
                    style = ShroudButtonStyle.Secondary,
                )
            }
            GitHubUi.Unverified -> {
                Body(stringResource(R.string.settings_github_unverified))
                ShroudButton(
                    text = stringResource(R.string.settings_github_sign_out),
                    onClick = contract::onSignOut,
                    style = ShroudButtonStyle.Secondary,
                )
            }
        }
    }
}

@Composable
private fun SignInCode(waiting: GitHubUi.WaitingForApproval, contract: SettingsContract) {
    Body(stringResource(R.string.settings_github_code_intro))
    // Spaced out so a screen reader spells the code instead of reading it as a word.
    val spoken = stringResource(R.string.settings_github_code_label, waiting.userCode.toList().joinToString(" "))
    Text(
        text = waiting.userCode,
        style = ShroudTheme.typography.headlineMedium,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = spoken }
            .testTag("settings_github_code"),
    )
    ShroudButton(
        text = stringResource(R.string.settings_github_open),
        onClick = contract::onOpenGitHub,
        modifier = Modifier.fillMaxWidth(),
    )
    Body(stringResource(R.string.settings_github_waiting), announce = true)
    ShroudButton(
        text = stringResource(R.string.settings_github_cancel),
        onClick = contract::onCancelSignIn,
        style = ShroudButtonStyle.Text,
    )
}

@Composable
internal fun AppsSection(apps: List<AppItem>, contract: SettingsContract) {
    Section(stringResource(R.string.settings_apps_heading)) {
        if (apps.isEmpty()) {
            Body(stringResource(R.string.settings_apps_empty))
            return@Section
        }
        Card(modifier = Modifier.fillMaxWidth()) {
            apps.forEachIndexed { index, app ->
                if (index > 0) HorizontalDivider()
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(ShroudSpacing.sm),
                    modifier = Modifier.padding(horizontal = ShroudSpacing.md, vertical = ShroudSpacing.sm),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(app.name, style = ShroudTheme.typography.bodyLarge)
                        Body(app.repoFullName ?: stringResource(R.string.settings_app_only_on_phone))
                    }
                    val label = stringResource(R.string.settings_apps_delete_label, app.name)
                    ShroudButton(
                        text = stringResource(R.string.settings_apps_delete),
                        onClick = { contract.onDeleteApp(app.id) },
                        style = ShroudButtonStyle.Text,
                        modifier = Modifier
                            .semantics { contentDescription = label }
                            .testTag("settings_app_delete"),
                    )
                }
            }
        }
    }
}

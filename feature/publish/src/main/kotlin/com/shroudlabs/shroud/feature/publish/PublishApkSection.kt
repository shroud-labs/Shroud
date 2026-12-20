package com.shroudlabs.shroud.feature.publish

import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.shroudlabs.shroud.core.designsystem.component.ShroudButton
import com.shroudlabs.shroud.core.designsystem.component.ShroudButtonStyle
import com.shroudlabs.shroud.core.designsystem.theme.ShroudTheme

@Composable
internal fun ApkSection(phone: PhoneApkCard, ci: ApkCard, contract: PublishContract) {
    Section(title = stringResource(R.string.publish_apk_heading)) {
        PhoneApk(phone, contract)
        when (ci) {
            ApkCard.Unavailable -> Unit
            ApkCard.NeedsGitHub -> {
                HorizontalDivider()
                Body(stringResource(R.string.publish_apk_needs_github), muted = true)
            }
            else -> {
                HorizontalDivider()
                Text(
                    text = stringResource(R.string.publish_apk_ci_heading),
                    style = ShroudTheme.typography.titleSmall,
                    modifier = Modifier.semantics { heading() },
                )
                CiApk(ci, contract)
            }
        }
    }
}

@Composable
private fun PhoneApk(card: PhoneApkCard, contract: PublishContract) {
    when (card) {
        PhoneApkCard.Ready -> {
            Body(stringResource(R.string.publish_phone_body))
            ShroudButton(text = stringResource(R.string.publish_phone_action), onClick = contract::onBuildOnPhone)
        }
        is PhoneApkCard.Working -> {
            Progress(stringResource(card.step), progress = if (card.total > 0) card.done.toFloat() / card.total else null)
            if (card.total > 0) Body(stringResource(R.string.publish_phone_step_progress, card.done, card.total), muted = true)
        }
        PhoneApkCard.Installed -> {
            Body(stringResource(R.string.publish_phone_installed), live = true)
            ShroudButton(text = stringResource(R.string.publish_phone_open), onClick = contract::onOpenBuiltApp)
            ShroudButton(
                text = stringResource(R.string.publish_phone_again),
                onClick = contract::onBuildOnPhone,
                style = ShroudButtonStyle.Text,
            )
        }
        is PhoneApkCard.Failed -> {
            Body(stringResource(card.message), error = true, live = true)
            ShroudButton(text = stringResource(R.string.publish_try_again), onClick = contract::onBuildOnPhone)
        }
    }
}

@Composable
private fun CiApk(card: ApkCard, contract: PublishContract) {
    when (card) {
        ApkCard.Unavailable, ApkCard.NeedsGitHub -> Unit
        ApkCard.Ready -> {
            Body(stringResource(R.string.publish_apk_body))
            ShroudButton(
                text = stringResource(R.string.publish_apk_action),
                onClick = contract::onCreateApk,
                style = ShroudButtonStyle.Secondary,
            )
        }
        is ApkCard.Working -> {
            Progress(stringResource(card.step), progress = null)
            card.runUrl?.let { LinkButton(stringResource(R.string.publish_apk_see_build), it, contract) }
        }
        is ApkCard.Done -> {
            Body(stringResource(R.string.publish_apk_ready), live = true)
            ShroudButton(
                text = stringResource(R.string.publish_apk_download),
                onClick = { contract.onOpenLink(card.downloadUrl) },
                style = ShroudButtonStyle.Secondary,
            )
        }
        is ApkCard.Failed -> {
            Body(stringResource(card.message), error = true, live = true)
            ShroudButton(
                text = stringResource(R.string.publish_try_again),
                onClick = contract::onCreateApk,
                style = ShroudButtonStyle.Secondary,
            )
            card.runUrl?.let { LinkButton(stringResource(R.string.publish_apk_see_build), it, contract) }
        }
    }
}

package com.shroudlabs.shroud.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.shroudlabs.shroud.core.designsystem.R
import com.shroudlabs.shroud.core.designsystem.preview.ShroudPreview
import com.shroudlabs.shroud.core.designsystem.preview.ThemePreviews
import com.shroudlabs.shroud.core.designsystem.theme.ShroudSpacing
import com.shroudlabs.shroud.core.designsystem.theme.ShroudTheme

// The floating mic of the Studio overlay. It carries the logo gradient so it reads as Shroud, not as the wrapped app.
@Composable
fun MicButton(
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isListening: Boolean = false,
) {
    val listeningDescription = stringResource(R.string.designsystem_listening)
    val extended = ShroudTheme.extendedColors
    // The ring space is always reserved so the overlay doesn't jump when listening starts.
    val ringColor = if (isListening) ShroudTheme.colors.primary else Color.Transparent
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .border(width = 3.dp, color = ringColor, shape = CircleShape)
            .padding(6.dp)
            .size(64.dp)
            .shadow(elevation = 6.dp, shape = CircleShape)
            .clip(CircleShape)
            .background(extended.brandGradient)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                this.contentDescription = contentDescription
                if (isListening) stateDescription = listeningDescription
            },
    ) {
        Icon(
            imageVector = ShroudIcons.Mic,
            contentDescription = null,
            tint = extended.onBrandGradient,
            modifier = Modifier.size(28.dp),
        )
    }
}

@ThemePreviews
@Composable
private fun MicButtonPreview() {
    ShroudPreview {
        Row(
            modifier = Modifier.padding(ShroudSpacing.md),
            horizontalArrangement = Arrangement.spacedBy(ShroudSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MicButton(contentDescription = "Speak a change", onClick = {})
            MicButton(contentDescription = "Speak a change", onClick = {}, isListening = true)
        }
    }
}

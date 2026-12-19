package com.shroudlabs.shroud.core.designsystem.component

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.shroudlabs.shroud.core.designsystem.preview.FontScalePreview
import com.shroudlabs.shroud.core.designsystem.preview.ShroudPreview
import com.shroudlabs.shroud.core.designsystem.preview.ThemePreviews

class TopBarBack(val contentDescription: String, val onClick: () -> Unit)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShroudTopBar(
    title: String,
    modifier: Modifier = Modifier,
    back: TopBarBack? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        title = { Text(text = title, modifier = Modifier.semantics { heading() }) },
        modifier = modifier,
        navigationIcon = {
            if (back != null) {
                IconButton(onClick = back.onClick) {
                    Icon(imageVector = ShroudIcons.ArrowBack, contentDescription = back.contentDescription)
                }
            }
        },
        actions = actions,
    )
}

@ThemePreviews
@FontScalePreview
@Composable
private fun ShroudTopBarPreview() {
    ShroudPreview {
        ShroudTopBar(title = "My Shop app", back = TopBarBack(contentDescription = "Back", onClick = {}))
    }
}

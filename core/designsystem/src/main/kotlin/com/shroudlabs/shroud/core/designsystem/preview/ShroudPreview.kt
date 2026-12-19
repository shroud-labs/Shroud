package com.shroudlabs.shroud.core.designsystem.preview

import android.content.res.Configuration.UI_MODE_NIGHT_NO
import android.content.res.Configuration.UI_MODE_NIGHT_YES
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.shroudlabs.shroud.core.designsystem.theme.ShroudTheme

@Preview(name = "Light", uiMode = UI_MODE_NIGHT_NO, showBackground = true)
@Preview(name = "Dark", uiMode = UI_MODE_NIGHT_YES, showBackground = true)
annotation class ThemePreviews

@Preview(name = "Font 200%", fontScale = 2f, showBackground = true)
annotation class FontScalePreview

@Composable
fun ShroudPreview(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    ShroudTheme {
        Surface(modifier = modifier, color = ShroudTheme.colors.background, content = content)
    }
}

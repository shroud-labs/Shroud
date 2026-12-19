---
name: compose-previews
description: How to write Compose Multiplatform previews in Shroud — stateless screens with no-op contracts, sample data, @ThemePreviews (light/dark), @FontScalePreview, one preview per UiState variant, and KMP preview tooling setup. Use whenever creating or changing a screen or component, or when previews fail to render in Android Studio.
---

# Previews

Every component file and every screen file ends with previews. Previews are how the design gets reviewed, so they show real-looking data and every state.

## Rules

1. Preview the **stateless** composable (`FooScreen`, components), never the Route or anything that needs Koin, a ViewModel or a navigator.
2. Wrap content in `ShroudPreview { }` (applies `ShroudTheme` and a background surface).
3. Annotate with `@ThemePreviews` (light + dark). Add `@FontScalePreview` (font scale 2.0) to at least the `Loaded` state of each screen and to every text-bearing component.
4. One preview function per meaningful state: for screens, one per `UiState` variant (`Loading`, `Empty`, `Error`, `Loaded`, plus notable `Loaded` variations like "refreshing" or "with field errors"); for components, enabled/disabled/loading/error/selected as relevant.
5. Preview functions are `private`, named `FooScreenLoadedPreview`, `PrimaryButtonLoadingPreview`.
6. Screens get a private no-op contract in the same file:

```kotlin
private object PreviewVaultListContract : VaultListContract {
    override fun onFilterSelected(filter: VaultFilter) {}
    override fun onRefresh() {}
    override fun onVaultClick(vaultId: String) {}
    override fun onCreateVaultClick() {}
}

@ThemePreviews
@FontScalePreview
@Composable
private fun VaultListScreenLoadedPreview() {
    ShroudPreview {
        VaultListScreen(
            uiState = VaultListUiState.Loaded(
                vaults = VaultSampleData.vaults,
                filter = VaultFilter.All,
                isRefreshing = false,
            ),
            contract = PreviewVaultListContract,
            snackbarHostState = remember { SnackbarHostState() },
        )
    }
}
```

7. Sample data lives in one internal object per feature (`VaultSampleData`) next to the UI, using realistic values: checksummed addresses, ETH amounts with decimals, mixed statuses, one long name to test wrapping. Never call repositories or `Clock.System` in previews; use fixed instants.
8. Previews must not depend on resources that are missing at preview time; string resources and fonts from Compose resources do work.

## Annotations (core/designsystem)

```kotlin
@Preview(name = "Light", uiMode = UI_MODE_NIGHT_NO, showBackground = true)
@Preview(name = "Dark", uiMode = UI_MODE_NIGHT_YES, showBackground = true)
annotation class ThemePreviews

@Preview(name = "Font 200%", fontScale = 2f, showBackground = true)
annotation class FontScalePreview
```

`Preview` here is `androidx.compose.ui.tooling.preview.Preview`, available in `commonMain` since Compose Multiplatform 1.10. Do not use the deprecated `org.jetbrains.compose.ui.tooling.preview.Preview`. `ShroudPreview` picks dark/light from `isSystemInDarkTheme()`, which follows the preview's `uiMode`.

## Tooling setup

- Library modules use `com.android.kotlin.multiplatform.library`, which has no debug build type. The `shroud.android.feature` convention plugin adds Compose `ui-tooling` to the Android runtime classpath and `ui-tooling-preview` to `commonMain`; without the former, Android Studio shows "preview failed to render".
- Previews render in Android Studio only (not from the CLI). After a change, check that the project still compiles; the user reviews rendering in the IDE.

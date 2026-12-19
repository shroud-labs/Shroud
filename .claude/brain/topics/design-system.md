# Design system

Created by F2. Module `core/designsystem` (`com.shroudlabs.shroud.core.designsystem`), convention `shroud.android.compose`.

## Palette source

The Shroud Labs GitHub org avatar (neon circuit cloak on black). Sampled hues: cyan `#7FC5D4`, steel `#5B72AB`, violet `#766AB5`, background `#010101`. These are `BrandColors` in `theme/Color.kt`. The brand gradient is cyan→steel→violet, with `onBrandGradient` = ink `#0B0E14`.

## Contrast (WCAG ratios, checked with a script)

| Pair | Light | Dark |
|---|---|---|
| primary / onPrimary | 6.44 | 7.73 |
| primaryContainer / on | 13.19 | 7.19 |
| secondary / on | 6.49 | 7.78 |
| tertiary / on | 6.49 | 7.69 |
| error / on | 6.46 | 7.72 |
| surface / onSurface | 16.39 | 15.01 |
| surface / onSurfaceVariant | 8.90 | 11.41 |
| surface / outline (non-text, ≥3) | 4.29 | 6.12 |
| surface / primary (text links) | 6.16 | 11.37 |
| success / on, container / on | 6.41, 13.26 | 7.76, 7.17 |
| warning / on, container / on | 6.45, 13.18 | 7.78, 7.25 |
| gradient end (violet) / ink icon | 4.14 | 4.14 |

If you change a color, recheck its pair and update this table.

## API

- `ShroudTheme { }` and `ShroudTheme.colors|extendedColors|typography|shapes`. `ShroudSpacing.xs..xl` (4/8/16/24/32 dp).
- Components: `ShroudButton(style = Primary|Secondary|Text, isLoading)`, `MicButton(contentDescription, isListening)`, `StatusPill(label, StatusTone.Neutral|Working|Success|Warning|Error)`, `ShroudTopBar(title, back = TopBarBack(...))`, `LoadingState`, `EmptyState`, `ErrorState`, `ShroudIcons.Mic|ArrowBack`.
- `ObserveAsEvents(flow) { }` collects on `Main.immediate` while RESUMED.
- Previews: `ShroudPreview { }`, `@ThemePreviews`, `@FontScalePreview`. `ComponentGallery` shows everything on one page.
- Components take user-facing strings as parameters. The module only owns generic state words (`designsystem_loading`, `designsystem_listening`).

## Gotchas

- material3 1.5 has no icons dependency. Add icons to `ShroudIcons` from Material Symbols path data (Apache 2.0) as needed.
- A loading `ShroudButton` keeps its enabled colors and ignores clicks. Its label stays laid out (alpha 0) so the width and the TalkBack name don't change.
- `MicButton` always reserves the 6dp ring space, so the layout doesn't jump when listening toggles.

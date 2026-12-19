---
name: compose-accessibility
description: WCAG 2.2 AA accessibility checklist and Compose Multiplatform patterns (semantics, roles, headings, touch targets, contrast, font scaling, TalkBack/VoiceOver labels, reduced motion, IME, RTL). Use whenever writing or reviewing any composable, screen or design-system component, and when auditing an app screen on a device or emulator.
---

# Accessibility in Compose

Target: WCAG 2.2 AA on Android (TalkBack, Switch Access, font scale up to 200%) and iOS (VoiceOver, Dynamic Type). Treat every item as required, not polish.

## Checklist per composable

**Perceivable**
- [ ] Text contrast ≥ 4.5:1 (≥ 3:1 for ≥ 18sp or 14sp bold). Borders, icons and focus indicators that convey state ≥ 3:1. Use the design-system color roles; their ratios are documented there.
- [ ] Color is never the only signal: pair status colors with text or an icon with a label.
- [ ] Text sizes in `sp` from the theme. No fixed heights on containers that hold text; use `heightIn(min = …)`.
- [ ] Layout survives font scale 2.0: rows wrap or stack, long values wrap, screens scroll.
- [ ] Decorative images/icons: `contentDescription = null`. Meaningful icons: a short, specific description.

**Operable**
- [ ] Every interactive element ≥ 48×48dp (`Modifier.minimumInteractiveComponentSize()` or real size). Small visuals keep a large touch area.
- [ ] Custom clickables declare a role: `Modifier.clickable(role = Role.Button, onClickLabel = "Open vault") { … }`.
- [ ] Toggles use `Modifier.toggleable(value, role = Role.Switch, onValueChange = …)` on the whole row; the inner `Switch` gets `onCheckedChange = null`.
- [ ] Single choice: `Modifier.selectableGroup()` on the container, `Modifier.selectable(selected, role = Role.RadioButton)` on each option. Tabs use `Role.Tab`.
- [ ] Destructive or irreversible actions (withdraw, emergency unlock, reset) require a confirmation dialog.
- [ ] No content flashes or loops; respect `LocalReducedMotion`.
- [ ] Back is always available: top bar back button plus system back / iOS swipe.

**Understandable**
- [ ] Screen titles and section headers: `Modifier.semantics { heading() }`.
- [ ] Inputs have a persistent visible label (not placeholder-only). Errors are shown as text below the field and exposed with `Modifier.semantics { error(message) }` (or `isError` + `supportingText` on M3 fields).
- [ ] Keyboard type and IME action match the field: `KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next)`; the last field uses `ImeAction.Done` and submits.
- [ ] Button labels say what happens ("Check in", "Remove guardian 2"), never just "OK"/"Remove" when several exist.

**Robust**
- [ ] Cards and list rows that act as one unit: `Modifier.semantics(mergeDescendants = true) { }` or `clickable` on the container, so TalkBack reads one sentence.
- [ ] Custom state is described: `stateDescription = "12 days left of 30"` for meters, `progressBarRangeInfo` for progress.
- [ ] Async results that appear without focus change (errors, "transaction submitted") are announced: snackbar, or `liveRegion = LiveRegionMode.Polite`.
- [ ] No duplicate announcements: an icon next to its own text label gets `contentDescription = null`.
- [ ] Use `start`/`end`, never `left`/`right`; directional icons are `AutoMirrored`.

## Project-specific patterns

**Wallet addresses and hashes.** Reading 42 hex characters aloud is useless. Show the shortened form visually and give a concise label plus a copy action:

```kotlin
Text(
    text = address.short(),
    style = ShroudTheme.typography.dataMedium,
    modifier = Modifier.semantics {
        contentDescription = "Wallet ending in ${address.takeLast(4)}"
        customActions = listOf(CustomAccessibilityAction("Copy address") { onCopy(); true })
    },
)
```

**Amounts.** Expose units in words: "1.25 ether", not "1.25 Ξ".

**Charts and meters.** Provide the same information as text (a summary line or `stateDescription`); the drawing itself is `clearAndSetSemantics { }` when the text equivalent is adjacent.

**Strings.** Every label above comes from string resources, including content descriptions.

## Verifying on the emulator

```bash
adb shell settings put system font_scale 2.0     # then reset to 1.0
adb shell cmd uimode night yes                    # and no
adb shell uiautomator dump /sdcard/ui.xml && adb pull /sdcard/ui.xml
```

In the dump, every clickable node must have `text` or `content-desc`, a sensible `class`/role, bounds at least 48dp (in px: 48 × density), and no two adjacent nodes announcing the same text. Walk the main flows with TalkBack on when a change touches navigation or forms.

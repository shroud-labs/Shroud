# Interpreter: parser choice, design and subset

Created by S2 (2026-12-19). E4 builds the production runtime from this. Spike code: `spikes/s2/` (throwaway, flavors `hand`, `ts`, `psi`).

## Parser measurements (S2, emulator Pixel_10_Pro API 37 arm64, not a physical device)

Inputs: the 33-line Hello World demo and a synthetic 1,023-line file (60 screens). 20 warmup + 50 runs, median. Release builds with R8.

| Parser | APK (release, universal) | Hello median | Large median | Notes |
|---|---|---|---|---|
| hand-written (pure Kotlin) | 1.36 MB (baseline app) | 0.06 ms | 0.75–0.8 ms | subset only, no error recovery |
| tree-sitter-kotlin, AndroidIDE prebuilt `com.itsaky.androidide:{android-tree-sitter,tree-sitter-kotlin}:3.4.0` | 21.3 MB (+20 MB, 4 ABIs; ~5 MB for arm64 alone) | 0.31 ms | 13.4 ms | includes JNI-per-node conversion to our AST |
| Kotlin PSI, `kotlin-compiler-embeddable:2.4.21` | 17.4 MB (+16 MB) | 1.7 ms | 8.2 ms | parse only, no AST conversion; env setup 37 ms (debug: 159 ms) |

Debug (unminified) APKs: hand 12.9 MB, ts 33.0 MB, psi 37.1 MB. Debug parse is 5–10× slower than release for all three.

tree-sitter and hand-written produced **identical ASTs including every source range** on the demo, which cross-checks the range logic.

## Findings per parser

- **tree-sitter (prebuilt):** the `.so` files are **not 16 KB page aligned** ("LOAD segment not aligned"; Android 15+ shows a compatibility dialog). Play requires 16 KB support for apps targeting Android 15+, so this artifact can't ship. Using tree-sitter would mean building `tree-sitter` + `tree-sitter-kotlin` from source with NDK r28+ (not installed on the dev machine). Grammar gotchas (fwcd grammar): `f(a) { }` parses as `call_expression(call_expression(f, value_arguments), annotated_lambda)` and must be flattened; string content is anonymous, so literal text has to be read from the gaps between `interpolated_identifier`/`interpolated_expression` nodes; `val`/`var` are anonymous tokens; byte offsets are UTF-16 (divide by 2 for `parseString(String)`).
- **Kotlin PSI:** runs on ART. `KotlinCoreEnvironment.createForProduction` needs, in Kotlin 2.4: `CLIConfigurationKeys.DIAGNOSTICS_COLLECTOR`, `MESSAGE_COLLECTOR_KEY` and `configuration.extensionsStorage = CompilerPluginRegistrar.ExtensionStorage()`. It also needs opt-in suppression (`KotlinCoreEnvironment` is "planned to be reworked"). R8 breaks it (`listenerClass must be an interface`) unless `-keep class org.jetbrains.kotlin.** { *; }`. It's internal API that changes with every Kotlin release.
- **Hand-written:** about 400 lines (lexer + recursive descent). It rejects anything outside the subset by construction, which is exactly what the agent's `validate` tool needs, and the error message is ours. No JNI, no reflection, so it fits the policy constraints in `play-policy.md` trivially.

## Runtime design that worked (S2)

- **Common AST** (`KFile`, `FunDecl`, `Stmt`, `Expr`) with `SourceRange(file, line/col 1-based, char offsets)` on every node. Parsers only produce this AST; the evaluator never sees parser types.
- **Resolve, then render.** `try/catch` can't wrap composable calls, so each call node is first *resolved* in plain Kotlin under a guard (args evaluated, types checked, whitelist lookup) into a `Resolved` value (`RText`, `RButton`, `RLayout`, `RUserFn`, `RError`). Only then does the renderer call a Shroud-owned composable with already-validated arguments. A failure yields an `ErrorNode` placeholder carrying the range; siblings keep rendering.
- **State:** `var x by remember { mutableStateOf(..) }` uses Compose `remember(stmt)` whose calculation runs under the guard; the `MutableState` is bound in an `Env` slot. Reads during resolution happen inside composition, so snapshot tracking and recomposition work without extra plumbing.
- **Lambdas:** `onClick` runs the interpreted body through `Interpreter.runLambda` (guard + fresh `Evaluator` with a 10,000-step budget). An exception becomes a runtime-error message with the exact range; the process survives.
- **Tap → source:** each rendered node gets `Modifier.onGloballyPositioned` recording `boundsInRoot` per range. The select overlay picks the smallest containing rect, with ties (`Row { Text }`) broken by the shorter source range (the inner node).
- **Whitelist only:** calls resolve by name against fixed tables (`Text`, `Button`, `Column`, `Row`, user `@Composable` funs, `mutableStateOf`, `Modifier.padding/fillMaxWidth/fillMaxSize`, `Int.dp`). Unknown names give "Shroud can't preview 'X' yet".

## Proposed v1 subset (answers Q1; confirmed by the user 2026-12-19)

Declarations: top-level `@Composable fun` with typed params (String, Int, Boolean, lambdas); `val`/`var` locals; `var x by remember { mutableStateOf(..) }`; `data class` for UI models.
Expressions: Int/String/Boolean literals, string templates, `+ - * / %`, comparisons, `&& || !`, `if`/`when` as expression and statement, `for` over lists, list literals (`listOf`), member access on data classes, lambdas.
Composables: `Column`, `Row`, `Box`, `Text`, `Button`, `TextField`, `LazyColumn { items(..) }`, `Image` (resource), `Spacer`, `Scaffold`, `Card`, plus the template's design-system components.
Modifiers: `padding`, `fillMaxWidth/Size`, `size`, `background`, `clickable`, `weight` (in Row/Column).
Effects: `LaunchedEffect` with `delay` only (guarded dispatcher).
Out of v1: classes with behaviour, generics, coroutines beyond `LaunchedEffect`, ViewModels (v1.1: a simple `StateFlow` ViewModel), navigation (v1.1: Nav3 keys).

## S2 follow-ups (status after E4)

- Error recovery in the hand parser: still open. A syntax error fails the whole file.
- State keys: E4 uses one host per load, so state resets on reload by design. Stable keys are a later improvement.
- `NodeTracker` stale bounds: done (per-instance tokens, removed on dispose).
- Exceptions inside a whitelisted composable: done for arguments (modifiers/arrangements built under the guard). Measure-time crashes (nested same-direction lazy lists) are rejected statically.
- Time budgets and guarded `LaunchedEffect`: done.
- B4: check every bundled `.so` for 16 KB alignment (S2 found an unaligned AndroidX `libandroidx.graphics.path.so` warning too, on the debug build).

## Subset v1 as implemented (E4, `shroud.yaml` `subset: 1`)

Source of truth: `engine/runtime/.../check/Builtins.kt` (whitelist) and `SubsetChecker.kt`. `Program.SUBSET_VERSION = 1`; a project asking for more gets `Invalid`.

- Declarations: top-level `@Composable fun` and plain `fun` (visibility modifiers ignored, default values allowed), `data class`, `val`/`var`, `var x by remember(keys) { mutableStateOf(..) }`. `package`/`import` are skipped.
- Expressions: Int/Long/Double/String/Boolean literals, templates, arithmetic, comparisons, `&& || !`, `if`/`when` (expression and statement), `for` over lists and Int ranges (`..`, `until`, `downTo`, `step`), `while`, `listOf`/`emptyList`, list/string helpers (`size`, `isEmpty`, `map`, `filter`, `joinToString`, `uppercase`, ...), `throw`/`error`/`require`/`check`, `maxOf`/`minOf`, `Unit`. Not supported: `null`, `try`, `return`, `object`, classes with bodies, generics.
- Composables: `Text`, `Button`, `OutlinedButton`, `TextButton`, `Column`, `Row`, `Box`, `Spacer`, `Card`, `TextField`, `OutlinedTextField`, `LazyColumn`/`LazyRow` (`items(list|count) {}`, `item {}`), `Image(painterResource(Res.drawable.x))` (raster only), `Scaffold`, `TopAppBar`, `MaterialTheme`, `LaunchedEffect(keys) { }` with `delay`.
- Styling: `MaterialTheme.colorScheme.*`, `MaterialTheme.typography.*`, `Color(0x..)`, named `Color.*`, `FontWeight`, `TextAlign`, `Arrangement`, `Alignment`, `RoundedCornerShape`, `CircleShape`, `PaddingValues`.
- Modifiers: `padding`, `fillMaxWidth/Height/Size`, `size`, `width`, `height`, `background`, `clickable`, `weight`, `shroudId`.
- Budgets: composition 50k steps / 150 ms, lambda and effect segment 200k / 500 ms, call depth 64, composable nesting 32, lazy items 10k. Files > 512 KB are skipped.
- Static rejects: unknown names, nested same-direction lazy lists, state writes during composition (runtime).

Open after E4: `null`, vector images, off-main image preload, design-system components, parser error recovery, friendly ErrorNode copy (P2), `Parser.kt` size (≈440 lines).


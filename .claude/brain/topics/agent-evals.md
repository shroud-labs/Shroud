# Agent evals (R5)

Created by R5 (2026-12-20). How the agent's quality is measured, and how to compare a change (prompt, model, effort, B1 backend) against the baseline.

## Pieces

- `app/src/androidTest/assets/agent-evals/cases.json`: 40 recorded requests. Each has `id`, `tags`, `snapshot`, `instruction`, optional `selection` (shroudId), `voice`, `previousFailure` (`validation` = the snapshot's own compile errors, `crash` = a stack trace with `__PKG__`), `expect` (`change` default, `noChange`, `any`), `changedAny`, `checks`. The format is described in the file's `about` field.
- `templateRef`: the template commit every snapshot starts from (`shroud-template-hello` `63a75c2` since A1, 2026-12-20; was `6f8b107`). The snapshot overlays are copies of template files: keep them in step when the template changes (A1 removed the interpreter comment from their `HomeContent.kt`). Bump it only on purpose and re-baseline, because the template's CLAUDE.md is part of the prompt.
- Snapshots: `hello` (template as is), `counter` (Home with a counter through Contract/UiState/ViewModel), `broken` (HomeContent with 2 compile errors), `crash` (index out of bounds on the 3rd "Next tip" tap). Overlays live in `assets/agent-evals/snapshots/<name>/`, with paths relative to the package directory. They're written in `com.shroudlabs.hello` and rewritten to the eval package `cz.example.evals`. The runner checks that each snapshot builds (and that `broken` doesn't) before using it.
- `AgentEvalTest` (androidTest, app Koin graph, real `AnthropicCodeAgent` + on-device compiler): builds each snapshot once, copies it for every case, runs the agent (10 min timeout) and grades. It writes `files/agent-evals/results.json` after every case: summary, commit message, changed files with their content, failures, seconds, cost (delta of `UsageRepository`'s monthly estimate, so failed runs are counted too), fix attempts. It never fails on a case.
- `scripts/agent-eval.sh`: pipes the key (`~/.config/shroud/anthropic_key`) into the app, runs the test, pulls results to `build/agent-eval/<timestamp>.json`, prints the per-case table, the pass rate by tag, the overall pass rate and the cost. `--no-build`, `--cases a,b`, `--tags fix,style`, `--report FILE` (reprint an old run).

## Grading

Every case: agent `Completed` (not `Failed`), change/no change as expected, the final checkout compiles (validator, errors only), no `.git`/`build` paths, a non-blank summary without developer jargon (`.kt`, `FooContent/ViewModel/Contract/UiState/Repository`, composable, StateFlow). Then the case's own regex checks on the files. The checks are deliberately loose (any reasonable implementation passes). They check that the right thing changed, not how it looks: nothing renders the app, so a layout that compiles but looks wrong still passes.

## Writing cases

- Name the element exactly. The template has two "titles" (the top bar's "Hello" and Home's "Hello, World!"): in the shakedown, "make the title bigger" restyled the top bar, which was a fair reading. Instructions now say "the Hello, World! text".
- Checks on a `*` path pass if any file matches `has`, and fail if any file matches `lacks`.
- Allow decorations in strings: the agent wrote `"• Apple"`, so a check for `"apple` failed (fixed: `"[^"\\n]{0,4}(apple|...)`).
- A case that may legitimately be declined uses `expect: any` plus guard checks (`libs.versions.toml` unchanged, no secret anywhere).

## Running

```
J=$(/usr/libexec/java_home -v 21); JAVA_HOME=$J ./gradlew -Dorg.gradle.java.home=$J :app:installDebug :app:installDebugAndroidTest
scripts/agent-eval.sh --no-build                 # all 40, ~$4, ~15 min on the emulator
scripts/agent-eval.sh --no-build --tags fix      # a slice
adb logcat -s AgentEval                          # progress
```

The model is whatever the app's settings say (`results.json` → `model`). A single run is noisy: before you trust a difference of 1–3 cases, run the failing cases again.

An account error (no credit, rejected key) stops the run: `results.json` gets `aborted`, the report prints "INCOMPLETE RUN" and the script exits 3. Don't compare an incomplete run.

## Baseline

**Current (A1), 2026-12-20, Opus 5.5 (effort high), template `63a75c2` (shroud.yaml v2, CLAUDE.md without the interpreter subset): 40/40 = 100 %**, $3.08, 13 min. `dark-mode-switch` and `loading-spinner` now pass. Still declined on purpose: today's date ("needs a date add-on") and remember the count, until A3.

Previous (R5): **2026-12-20, Opus 5.5 (effort high), template `6f8b107`: 38/40 = 95 %**, $3.80, 15 min (median 22 s, max 73 s / $0.29 per case). Failing: `dark-mode-switch`, `loading-spinner`. Both come from the template CLAUDE.md's interpreter subset, which lacks `Switch` and `CircularProgressIndicator`; they should pass after shroud.yaml v2. Run 2 reached 31 cases before the credit ran out: 30/31, with the same failure plus a grader bug (fixed). Declined on purpose (and passing): Google sign-in, cat picture (no image library), today's date (no datetime library), remember the count (no storage), secret key. Per-run results files stay local (`build/` is ignored). Decision log: decisions.md "R5".

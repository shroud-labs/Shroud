# Phase 0: Spikes

**Goal:** Go/no-go on the riskiest assumptions before writing product code.

**Status:** IN PROGRESS

## Tasks
- [x] S1 Play policy check
- [x] S2 Interpreter prototype
- [x] S3 Git + PR on device
- [ ] S4 Compiled preview feasibility (dev flavor)

## Journal

Append one entry per finished task:

```
### <ID> <title> (<date>)
- Done: what was built or learned (2–5 bullets)
- Files/modules: main paths touched
- Verified: commands/devices used; what could not be verified
- Gotchas: surprises worth remembering
- Follow-ups: work deferred to later tasks (with task ID)
```

### S1 Play policy check (2026-12-19)
- Done: read the current Device and Network Abuse and Malware policies and saved verbatim quotes with links. The interpreter exception ("code that runs in a virtual machine or an interpreter where either provides indirect access to Android APIs") covers a whitelist interpreter. Compiled dex preview stays dev-only. Drafted the question to Play support.
- Files/modules: `.claude/brain/topics/play-policy.md`, `decisions.md`, `docs/OPEN_QUESTIONS.md` (Q9).
- Verified: policy pages fetched on 2026-12-19. Neither page shows a last-updated date. Play support has not answered (the question is not sent yet).
- Gotchas: the policy says nothing about AI-generated code. The interpreted-languages clause makes Shroud responsible for anything interpreted code can do, so the interpreter must have no reflection, JNI or direct Android API access.
- Follow-ups: E4 enforces the interpreter constraints in `play-policy.md`. B4 adds an APK check that the `play` flavor has no DexClassLoader/kotlinc/D8 and re-reads the policy. The user sends the Play support question (Q9).

### S2 Interpreter prototype (2026-12-19)
- Done: built a throwaway interpreter in `spikes/s2/` with one common AST and three parser front-ends (hand-written, tree-sitter via the AndroidIDE prebuilt JNI, Kotlin PSI). It renders the Hello World demo (`Column`, `Row`, `Text`, `Button`, `remember { mutableStateOf }`, a user `@Composable` with a param). The counter works. Two broken nodes (division by zero in a template, unknown `FancyChart`) show placeholders while the rest renders. A throwing `onClick` is caught with its exact range, and the process survives. Select-mode taps report correct file:line:col ranges.
- Parser choice: **hand-written recursive-descent parser for the subset** (0 APK cost, 0.8 ms per 1,000 lines in release). tree-sitter is rejected (prebuilt `.so` not 16 KB aligned, +20 MB, 13 ms). PSI is the fallback (works on ART, but +16 MB, internal API, blanket R8 keep). Numbers and gotchas are in `topics/interpreter-subset.md`.
- Files/modules: `spikes/s2/**`, `.claude/brain/topics/interpreter-subset.md`, `decisions.md`, `docs/ARCHITECTURE.md` §1, `docs/OPEN_QUESTIONS.md` (Q1).
- Verified: emulator `Pixel_10_Pro` (API 37, arm64) with debug and R8 release builds of all three flavors. Screenshots and uiautomator dumps were checked. tree-sitter and hand-written ASTs are equal, including ranges. **Not verified on a physical device**: the user chose the emulator because no phone was connected. Timings are from the emulator, not a phone.
- Gotchas: the `Pixel_9_Pro_XL_API_35` AVD has only about 300 MB free, so installs fail; use `Pixel_10_Pro`. Compose 1.13 / material3 1.5 need compileSdk 37.1 (`compileSdk { version = release(37) { minorApiLevel = 1 } }`). `Row { Text }` gives identical bounds, so tap hits need a range-length tie-break. The NDK was not installed and is not needed now.
- Follow-ups: E4 (parser error recovery per function, stable state keys across edits, stale tracker bounds, time budget + guarded `LaunchedEffect` dispatcher, crash fixture for a throw inside a whitelisted composable); B4 (16 KB alignment check of all bundled `.so`). Run the S2 demo on a physical device when one is available (`./gradlew` is not set up in the spike; use `gradle :app:installHandDebug` from `spikes/s2`). The user confirms the v1 subset proposal (Q1).

### S3 Git + PR on device (2026-12-19)
- Done: built `spikes/s3/`, a one-screen app that clones `shroud-labs/shroud-s3-sandbox` over HTTPS with JGit 8.0, creates `shroud/<timestamp>-s3-spike`, commits a file as `shroud-bot`, fetches, pushes without force, and opens a PR through the GitHub REST API. PRs #1 (debug build) and #2 (R8 release build) are open on GitHub, authored by `shroud-bot`, with commits authored and committed by `shroud-bot`. The token is typed at runtime into a masked field and held only in memory.
- Setup: created the public repos `shroud-labs/Shroud` (this workspace, pushed after removing Claude co-author trailers from the 3 earlier commits, per the user) and `shroud-labs/shroud-s3-sandbox`. `shroud-bot` is an org member with access to the sandbox. Its fine-grained PAT is kept on the dev Mac in `~/.config/shroud/bot_pat` (mode 600), outside every repo.
- Files/modules: `spikes/s3/**`, `.claude/brain/topics/git-on-android.md`, `decisions.md`, `INDEX.md`.
- Verified: emulator `Pixel_10_Pro` (API 37), debug and release. A token search (exact value and `github_pat_` prefix) found nothing in the working tree, all git history, the debug APK, the release APK, or the app data directory on the device; `.git/config` on the device has a token-free remote URL. Push permission preflighted with `curl` against `info/refs?service=git-receive-pack`. **Not verified:** a physical device, and API levels below 37 (minSdk 26).
- Gotchas: excluding `**/*.properties` from packaging breaks JGit (`JGitText.properties` is a resource bundle). Fine-grained PATs reach org repos only for org members, can't be scoped to a repo that doesn't exist yet, and the org may hold permission edits for approval. Typing a token with `adb shell input text` at fixed coordinates once landed in a plain-text field; the run script now checks focus through a UI dump before typing. Details in `topics/git-on-android.md`.
- Security incidents: the first PAT was pasted into the chat via a `!` command, and part of the second appeared in a screenshot after the mis-tap. Both were replaced by the user; the current token (expires 2027-12-20) never appeared in the conversation.
- Follow-ups: E2 (JGit on API 26–33, shallow clone + progress, non-fast-forward handling without force, pre-commit secret scan, narrower R8 keep rules); E3 (Keystore-backed token storage behind the dev-only settings screen, PR body crediting the requester); B2 replaces the PAT with GitHub App installation tokens using the same `x-access-token` path. Run the S3 flow on a physical device when one is available.

## Phase summary

_Written when the phase ends. The next phase reads only this block._

- Outcome:
- What the next phase inherits:
- Open risks:

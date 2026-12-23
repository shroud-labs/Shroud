# Agent prompting (engine:agent)

Created by E5 (2026-12-19). How `AnthropicCodeAgent` talks to the model and what the real runs showed.

## Request shape

- Beta Messages endpoint (`client.beta().messages().createStreaming`), `anthropic-java` 3.17.0. Model `claude-opus-5-5`, `max_tokens` 64k, adaptive thinking with `display: updates` (beta `thinking-display-updates-2026-08-18`; notes go to the log only), effort `high`, `fallbacksDefault()` (beta `server-side-fallback-2026-07-01`).
- Order (cache prefix): tools (text editor `text_editor_20250728` with `max_characters` 256k, then `list_files`, `get_selected_node`, `validate`, `read_api_spec`, `finish`; fixed order, `strict` + `eager_input_streaming`) -> system block 1 `AgentPrompt.ROLE` (never changes) -> system block 2 project context (`ProjectGuide`: rules, skills or default patterns, design system; then `shroud.yaml`, file list) with a cache breakpoint -> top-level automatic breakpoint on the transcript -> user message (instruction, selection id, previous failure).
- Every assistant message is appended whole (`addMessage(BetaMessage)`), tool results go back in one user message per turn: append-only, as preserved thinking requires.
- Eager input streaming means the server doesn't validate tool input: `ToolInput` checks every field and a bad input becomes an `is_error` tool result.

## Project context (A2)

- `ProjectGuideReader` (engine:agent) builds the block from the file index. Rules: `CLAUDE.md`/`AGENTS.md` at depth < 4, root first, CLAUDE before AGENTS in a folder, identical texts skipped. Skills: `.claude/skills/<name>/SKILL.md` only (not nested modules). Budget 48k chars for rules + skills, 16k per file: a rule file over it is cut (`note="cut short"`), a skill over the remaining budget goes in as its frontmatter `description` only (`note="description only"`).
- No rules and no skills -> `<default_app_patterns>`: the resource `engine/agent/src/main/resources/.../default-app-patterns.md` with the frontmatter stripped. **It is a copy of the template's `.claude/skills/app-architecture/SKILL.md`: change both together.**
- `DesignSystemScanner`: `.kt` files under `src/<non-test source set>/` that contain a theme marker (`MaterialTheme(`, `light/darkColorScheme(`, `dynamic*ColorScheme(`, `Typography(`, `Shapes(`, a top-level `val X = Color(`) or sit in a design folder (any segment containing `designsystem`, or `design`, `theme(s)`, `ds`, `uikit`, `component(s)`, `style(s)`; `ui/` alone is not one, too many screens live there). Theme files first, then by path. Imports stripped; whole file up to 4k chars, otherwise an outline of non-private declarations. Budget 20k chars; the rest are listed by path (max 50).
- Platform libraries (A3): `<platform_libraries>` after `<design_system>`: one line per catalog entry (`- libs.<accessor>: g:m:v`, sorted), then `PLATFORM_NOTES` (in `AgentPrompt`, keyed by module) for the listed libraries: dates (kotlinx-datetime + `kotlin.time.Clock`, `todayIn`) and DataStore (one per file, `createWithPath`, expect/actual path). ROLE: add a platform library when the request needs it, never another one. ~2k chars.
- Secrets: `SecretRedactor` (engine:git, the bundled secret rules) skips forbidden paths and replaces matching lines with `(line hidden: it looks like a secret)`.
- Sizes: the template's block is ~4.6k chars. Shroud's own repo (8 vendored skills, big design system) is ~67k chars (~17k tokens), close to the ceiling. Everything is sorted, so the cached prefix stays stable between runs.
- ROLE states the precedence (project rules > existing code's patterns > default patterns > generic Compose) and the expert-code rules (theme tokens and shared components instead of literals, hoisting, `modifier` first optional param, immutable params, accessibility, commonMain).

## Loop rules

- `finish(summary, commit_message)` ends the run. Shroud runs `PreviewEngine.validate` itself before accepting it; errors go back as an error result.
- Every validation with errors counts as a fix attempt; the 4th failed validation (`> PipelineState.FixLoop.MAX_ATTEMPTS`) ends with `Failed(ValidationFailed)`.
- `end_turn` without `finish` gets one nudge, then `Failed(AgentFailed)`. `refusal` and `max_tokens` stop without running tools. 30 turns max.
- API errors map to `FailureReason.AgentFailed(detail)`; the detail includes the API's error text (never the key).

## Real runs (E5, emulator, template `main` and `preview/subset-1`)

| Request | Time | Files | Result |
|---|---|---|---|
| add a button under the title | 29–33 s | Contract, ViewModel, Screen, Content | Button wired through the contract, plain summary |
| add a counter (0, plus button) | 35 s | 5 files | State in UiState/ViewModel |
| show a list of five fruits | 12 s | Content | |
| add sign in with Google | 9 s | none | Declined: needs libraries and secrets; explained simply |
| make the title bigger, bold and blue | 11 s | Content | needs subset-1 docs |
| make this red (title selected) | 7 s | Content | used the selection |
| name text field + live greeting | 37 s | 5 files | needs subset-1 docs |

No run needed a fix attempt. Cache reads ≈5.1k tokens from the first turn on; output 0.1–4k tokens per turn.

## Lessons

- **The agent follows the repo's CLAUDE.md literally.** With the template's subset-0 docs it refused to style text ("the preview can't show colors") and moved a TextField into a non-previewed file. Template docs must match the interpreter. Imported repos have no subset docs at all: P-phase import should put Shroud's own subset text into the project context.
- It edits non-previewed files (Contract, UiState, ViewModel, Screen) to follow the architecture. On device only `*Content.kt` is validated, so compile errors there surface only in CI (R4 auto-fix, or B1 sandbox compile).
- Summaries come out plain and user-facing without extra prompting beyond the `finish` field description; the "button does nothing yet, tell me what it should do" follow-up is a good pattern.
- Don't over-specify: the short ROLE prompt was enough; the model chose IDs, placement and wording consistently.

## Running the real scenarios

Since C4 the scenarios live in `app/src/androidTest` and run through the app's Koin graph (validated by the on-device compiler). Pipe the key into the app (never via `-e` args, which reach logcat):

```
./gradlew :app:installDebug :app:installDebugAndroidTest
adb shell "run-as com.shroudlabs.shroud sh -c 'mkdir -p files && cat > files/anthropic_key'" < ~/.config/shroud/anthropic_key
adb shell am instrument -w -e class com.shroudlabs.shroud.AgentScenarioTest[#name] com.shroudlabs.shroud.test/androidx.test.runner.AndroidJUnitRunner
```

`engine:agent`'s own `AgentLoopDeviceTest` uses a scripted model and a scripted `CodeValidator` (`Unknown(` = error).

The test deletes the file on first read. All 7 cost roughly $1–2.

## Measuring changes

Since R5, measure any prompt, model or effort change with the eval set (`topics/agent-evals.md`, `scripts/agent-eval.sh`). Baseline: 38/40 on Opus 5.5.

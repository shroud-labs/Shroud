# Phase 8: Agent quality + hardening

**Goal:** Plain Android apps (Compose or XML Views) become importable, kept Android-only or converted to Compose Multiplatform (added 2026-12-20). The agent writes expert-level code that follows the wrapped project's own rules and design system first, with Shroud's app patterns as the fallback. Fix the `shroud.yaml` v1 and interpreter leftovers, add on-phone storage, and harden the backend and the build/update flows.

**Status:** IN PROGRESS

## Tasks
- [x] A1 shroud.yaml v2 + ShroudConfig + template docs
- [x] A2 Project conventions + design system in the agent context
- [ ] A3 Platform catalog: DataStore + library awareness
- [ ] I1 Import any Android app + output choice
- [ ] I2 Run Android-only Compose apps in the preview + agent
- [ ] I3 One-time conversion on GitHub Actions
- [ ] I4 Conversion evals + cost calibration
- [ ] H1 Backend CI + deploy on tag + rate limiting
- [ ] H2 Robustness follow-ups (Studio refresh, APK watchdog, update retry)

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

### A1 shroud.yaml v2 + ShroudConfig + template docs (2026-12-20)
- Done: `ShroudConfig(version, entry: EntryRef?, apiSpecs)`; v2 top-level `entry:` (`file` + `function`, or a fully qualified name), v1 still read with `subset`/`preview` ignored; a missing `shroud.yaml` is `ShroudConfig.Default`. `EntryFinder` reads the entry through the parser; `CheckoutValidator` checks the entry via `EntryFinder` (bootstrap + agent `validate`). The agent no longer requires `shroud.yaml` (and no longer crashes reading a missing one).
- Template PR #11 merged (`63a75c2`): `shroud.yaml` v2 → `App.kt`/`App`, `CLAUDE.md` "Live preview" replaces the interpreter subset, README and `*Content.kt` comments updated. Eval `templateRef` bumped, snapshot overlays cleaned, `preview-template` fixture on v2.
- Files/modules: `engine/workspace` (`ShroudConfig`, `CheckoutValidator`, `EntryFinder` + tests), `engine/agent` (`AnthropicCodeAgent`, `AgentPrompt`, `AgentLoopDeviceTest`), `TemplateBootstrapDeviceTest`, `app/src/androidTest/assets/{agent-evals,preview-template}`, `docs/ARCHITECTURE.md`.
- Verified: `:engine:{workspace,agent,libraries,compiler}:testDebugUnitTest`, `:app:assembleDebug :app:assembleDebugAndroidTest`. Emulator (debug build): imported `JetBrains/compose-multiplatform-template` → "Shroud can run this app" → runs embedded ("Hello, World!" button) → agent "Make the button green" produced a working change (discarded). Evals: **40/40**, $3.08, 13 min (`dark-mode-switch`, `loading-spinner` pass). Not run: `TemplateBootstrapDeviceTest`, `AgentLoopDeviceTest` (fixtures updated only), iOS (template CI built iOS green).
- Gotchas: the first import check failed with "couldn't download the parts" while the emulator's DNS-over-TLS validation was failing; a retry passed. `LibraryStore` doesn't log the `DownloadFailed` detail. The before/after thumbnails of the JetBrains app are black around the button (the app draws no background; JPEG of a transparent window).
- Follow-ups: A3 (today's date / remember the count still declined: libraries the agent isn't told about). Logging the library download failure detail (H2 or later).

### A2 Project conventions + design system in the agent context (2026-12-20)
- Done: `ProjectGuideReader` + `DesignSystemScanner` (engine:agent) put the repo's rules (`CLAUDE.md`/`AGENTS.md` root + modules, `.claude/skills/*/SKILL.md`), the design system (theme/tokens/typography/shapes/components, whole or outline) and, for repos without rules, the bundled default app patterns into the cached project block, within budgets (48k rules + skills, 20k design). `AgentPrompt.ROLE` states precedence (project rules > existing code > defaults > generic) and expert-code rules. `SecretRedactor` (engine:git) keeps forbidden files out and hides secret-looking lines.
- Template PR #12 merged (`22bd00e`): `.claude/skills/app-architecture/SKILL.md` (same text as `default-app-patterns.md`), `CLAUDE.md` points to it. Eval `templateRef` bumped; runner supports `repo/` overlays (`dot-` = `.`) and `delete.txt`; snapshots `themed`, `own-rules`, `no-rules`; 6 new cases.
- Files/modules: `engine/agent` (`ProjectGuide.kt`, `DesignSystemScanner.kt`, `AgentPrompt.kt`, `AnthropicCodeAgent.kt`, `AgentModule.kt`, resource `default-app-patterns.md`, `ProjectGuideTest`, `AgentLoopDeviceTest`), `engine/git` (`SecretRedactor` + test), `AgentEvalTest`, `assets/agent-evals`, `docs/ARCHITECTURE.md`.
- Verified: `:engine:agent:testDebugUnitTest`, `:engine:git:testDebugUnitTest` (SecretRedactorTest, default JDK), `:engine:agent:lintDebug :engine:git:lintDebug`, `:app:assembleDebug :app:assembleDebugAndroidTest`. Rendered the block for the template (4.6k chars) and Shroud's own repo (67k chars, skills over budget as descriptions). Evals **46/46**, $4.42, 21 min. Not run: `AgentLoopDeviceTest` (constructor change only), release build (disk at 2 GB free), iOS (template CI built it green).
- Gotchas: an About tab with no state made the agent (fairly) skip the ViewModel in `no-rules`; cases about patterns need state that justifies them. Asset packaging drops dot files, hence the `dot-` prefix. The template's `HomeContent` still hardcodes `Color(0xFFE91E63)`; the `themed` snapshot replaces it.
- Follow-ups: A3 (date and storage still declined: the agent says the template rules forbid adding a library; tell it what the platform provides). Keep `default-app-patterns.md` and the template skill identical (no automated check yet).

## Phase summary

_Written when the phase ends. The next phase reads only this block._

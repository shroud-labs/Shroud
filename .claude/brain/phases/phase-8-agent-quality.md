# Phase 8: Agent quality + hardening

**Goal:** The agent writes expert-level code that follows the wrapped project's own rules and design system first, with Shroud's app patterns as the fallback. Fix the `shroud.yaml` v1 and interpreter leftovers, add on-phone storage, and harden the backend and the build/update flows.

**Status:** IN PROGRESS

## Tasks
- [x] A1 shroud.yaml v2 + ShroudConfig + template docs
- [ ] A2 Project conventions + design system in the agent context
- [ ] A3 Platform catalog: DataStore + library awareness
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

## Phase summary

_Written when the phase ends. The next phase reads only this block._

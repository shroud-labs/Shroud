# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-19
- **Current phase:** 1 Foundation (not started). Phase 0 Spikes is DONE; its journal has the Phase summary.
- **Last finished task:** S4 Compiled preview feasibility. GO: kotlinc + Compose plugin + D8 compile on device, and the dex is loaded from memory in a separate non-isolated `:preview` process and embedded via `SurfaceControlViewHost`. `isolatedProcess` can't create Views. Details in `brain/topics/compiled-preview.md`.
- **Next task:** F1 Gradle + build-logic (`docs/EXECUTION_PLAN.md` → Phase 1). Deps: Phase 0 (DONE). Read `phases/phase-0-spikes.md` → "Phase summary" only, then `phases/phase-1-foundation.md`.
- **Blockers:** none for F1. Q9: the user still has to send the Play support question (needed before B4). Q1: the user should confirm the v1 subset proposal (needed before E4).
- **Uncommitted work:** none.
- **Notes for the next session:**
  - **Commits and PRs must not list Claude as author or co-author** (user rule, 2026-12-19). No `Co-Authored-By: Claude` trailer, no "Generated with Claude Code" line.
  - The workspace repo is public at `github.com/shroud-labs/Shroud` (remote `origin`, SSH). Push only when the user asks. Local `main` is ahead of `origin/main` (S3 and S4 commits not pushed).
  - F1 sets minSdk 26. The compiled preview (B3) needs minSdk 30 in the `dev` flavor only; don't raise it in F1, just keep flavor-specific minSdk possible.
  - Bot setup: GitHub user `shroud-bot` (id 371047319) is a member of org `shroud-labs` with access to `shroud-s3-sandbox`. Its fine-grained PAT lives only at `~/.config/shroud/bot_pat` on the dev Mac (mode 600, expires 2027-12-20). Never print it.
  - Spikes in `spikes/<id>/` are throwaway, standalone Gradle projects without a wrapper (run `gradle` from the spike folder). Each has a gitignored `local.properties`.
  - Emulator: AVD `Pixel_10_Pro` (API 37). `Pixel_9_Pro_XL_API_35` is out of storage. No physical device has been connected; S2–S4 physical-device checks are still open.
  - Compose 1.13 / material3 1.5 need compileSdk 37.1. AGP 9.5.3 + Kotlin 2.4.21 are cached locally. Gradle 9.8.1 deprecates `configurations.creating` delegates in build scripts (use `create(name)`).
  - Never use or bundle the user's SSH keys in app code.

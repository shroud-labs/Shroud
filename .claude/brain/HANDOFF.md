# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-19
- **Current phase:** 0 Spikes (in progress)
- **Last finished task:** S3 Git + PR on device. JGit 8.0 over HTTPS + GitHub REST works from the emulator in debug and R8 release builds; PRs #1 and #2 in `shroud-labs/shroud-s3-sandbox` are authored by `shroud-bot`. Details in `brain/topics/git-on-android.md` and the phase journal.
- **Next task:** S4 Compiled preview feasibility (dev flavor) (`docs/EXECUTION_PLAN.md` → Phase 0). No dependencies, timebox 3 days. It is the last Phase 0 task: when it ends (DONE or DROPPED), write the Phase summary and stop for `/clear`.
- **Blockers:** none for S4. Q9: the user still has to send the Play support question (needed before B4). Q1: the user should confirm the v1 subset proposal (needed before E4).
- **Uncommitted work:** none.
- **Notes for the next session:**
  - **Commits and PRs must not list Claude as author or co-author** (user rule, 2026-12-19). No `Co-Authored-By: Claude` trailer, no "Generated with Claude Code" line.
  - The workspace repo is public at `github.com/shroud-labs/Shroud` (remote `origin`, SSH). Push only when the user asks.
  - Bot setup: GitHub user `shroud-bot` (id 371047319) is a member of org `shroud-labs` with access to `shroud-s3-sandbox`. Its fine-grained PAT lives only at `~/.config/shroud/bot_pat` on the dev Mac (mode 600, expires 2027-12-20). Never print it; read it into a shell variable and `unset` it. Preflight push rights with `curl -u x-access-token:$T .../info/refs?service=git-receive-pack`.
  - To type a secret into an emulator, find the field via `uiautomator dump` and confirm `focused="true"` first. A fixed-coordinate tap once put the token in a plain-text field.
  - Spikes go in `spikes/<id>/` and are throwaway, standalone Gradle projects without a wrapper (run `gradle` from the spike folder). Each has a gitignored `local.properties`.
  - Emulator: AVD `Pixel_10_Pro` (API 37). `Pixel_9_Pro_XL_API_35` is out of storage. No physical device has been connected; S2 and S3 physical-device checks are still open.
  - Compose 1.13 / material3 1.5 need compileSdk 37.1. AGP 9.5.3 + Kotlin 2.4.21 are cached locally.
  - Never use or bundle the user's SSH keys in app code.

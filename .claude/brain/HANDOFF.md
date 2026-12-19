# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-19
- **Current phase:** 0 Spikes (in progress)
- **Last finished task:** S2 Interpreter prototype. The hand-written subset parser is chosen; tree-sitter is rejected and PSI is the fallback. The demo works on an emulator. Details are in `brain/topics/interpreter-subset.md` and the phase journal.
- **Next task:** S3 Git + PR on device (`docs/EXECUTION_PLAN.md` → Phase 0). No dependencies.
- **Blockers:** S3 needs from the user, asked *before* starting: a test bot GitHub account, a fine-grained PAT for it (entered at runtime, never committed), and a throwaway public repo. Q9: the user still has to send the Play support question (needed before B4). Q1: the user should confirm the v1 subset proposal (needed before E4).
- **Uncommitted work:** none.
- **Notes for the next session:**
  - Spikes go in `spikes/<id>/` and are throwaway. `spikes/s2` is a standalone Gradle project (no wrapper; run `gradle` from that folder). It has a `local.properties` that is gitignored.
  - Emulator: use AVD `Pixel_10_Pro` (API 37). `Pixel_9_Pro_XL_API_35` is out of storage. No physical device has been connected so far; S2's physical-device check is still open.
  - Compose 1.13 / material3 1.5 need compileSdk 37.1. AGP 9.5.3 + Kotlin 2.4.21 are cached locally.
  - Never use or bundle the user's SSH keys in app code.

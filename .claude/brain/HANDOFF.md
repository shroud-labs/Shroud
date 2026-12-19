# Handoff

Overwrite this file at the end of every task. It must be enough to resume from a cold context.

- **Updated:** 2026-12-19
- **Current phase:** 0 Spikes (in progress)
- **Last finished task:** S1 Play policy check. The interpreted preview is confirmed for the Play build, and the compiled preview stays dev-only. Notes are in `brain/topics/play-policy.md`.
- **Next task:** S2 Interpreter prototype (`docs/EXECUTION_PLAN.md` → Phase 0). It has no dependencies and needs a physical Android device.
- **Blockers:** none for S2. Q9: the user still has to send the drafted Play support question (in `play-policy.md`). The answer is needed before B4.
- **Uncommitted work:** none.
- **Notes for the next session:**
  - Spikes go in `spikes/<id>/` and are throwaway. Only their conclusions matter (journal + decisions).
  - S2's interpreter must follow the policy constraints in `play-policy.md`: whitelist-only, no reflection or JNI reachable from interpreted code. Using tree-sitter via JNI inside *Shroud's own parser* is fine, because the native library ships in the APK.
  - S3 needs a test bot GitHub account + fine-grained PAT + a throwaway public repo from the user. Ask before starting S3.
  - Never use or bundle the user's SSH keys in app code.

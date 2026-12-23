# Open questions

Owner `user` = product decision for the project owner. When resolved, move the answer to `.claude/brain/decisions.md` and mark it here.

| # | Question | Owner | Blocks | Status |
|---|---|---|---|---|
| Q1 | How big is the interpreter subset in v1? | user + agent proposal after S2 | E4 | resolved 2026-12-19: proposal confirmed as is; implemented spec in `brain/topics/interpreter-subset.md` (see `decisions.md`) |
| Q2 | When a change can't be previewed: block it, or allow it with "build to see"? | user | P2 | resolved 2026-12-19: moot after the plan revision; whatever compiles runs, compile failures never reach preview, install-only features are seen via Create APK (see `decisions.md`) |
| Q3 | Generated repos: in the user's GitHub account (the App opens PRs) or in a Shroud org (the user is a collaborator)? | user | P1, B2 | resolved 2026-12-19: Shroud org now (user invited as collaborator), move to the user's account later (see `decisions.md`). Superseded 2026-12-19: repos are in the user's account with `shroud-bot` as a collaborator; projects stay local until published |
| Q4 | Who merges the PR: Shroud's "Publish" button via the API, or the user on GitHub? | user | P5 | resolved 2026-12-19: Shroud's Publish squash-merges via the API once CI is green (see `decisions.md`) |
| Q5 | Per-user LLM budget and pricing once the backend exists | user | B1 (dropped) | open, parked: B1 dropped 2026-12-20, users bring their own key; revisit only if a proxy comes back |
| Q6 | Application id / package name (placeholder `com.shroud`) | user | F1 | resolved 2026-12-19: `com.shroudlabs.shroud` (see `decisions.md`) |
| Q7 | Visual direction for Shroud's own design system | user | F2 | resolved 2026-12-19: Material 3 with a fixed brand palette from the Shroud Labs logo (see `decisions.md`) |
| Q8 | Remote for the Shroud repo itself (private GitHub?) | user | F6 | resolved 2026-12-19: public `github.com/shroud-labs/Shroud`, CI runs there (see `decisions.md`) |
| Q9 | Play policy answer for interpreted preview | Play support | — | dropped 2026-12-19: no Google Play, interpreter removed; revisit only if Play returns |
| Q10 | Conversion runner on GitHub Actions: Anthropic's `claude-code-action` (Claude Code in the job, file + shell tools, needs a new third-party action in user repos) or Shroud's own agent loop as a small Kotlin/JVM CLI using `anthropic-java` (same prompts as the phone, more code to own)? Agent proposal: `claude-code-action`, pinned by commit SHA | user | I3 | open |
| Q11 | Apps using Hilt/Dagger, Room or other KSP/kapt processors, and apps with Java sources: still refused, or does the conversion replace them (Hilt → Koin, Room → DataStore or a KMP database, Java → Kotlin)? Replacing changes the app's architecture and raises cost | user | I1, I3 | open |
| Q12 | Android-only apps in the preview: Android `res/` (strings, drawables, themes) via aapt2 + `R` (I2 as planned), or require conversion to Compose resources even for "Keep Android-only"? | user + agent proposal | I2 | open (proposal: aapt2 + `R`, the pieces exist in `engine:apk`) |


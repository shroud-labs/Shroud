# Secret scan

Created by T3 (2026-12-19). The rule set that keeps secrets out of public wrapped-app repos, and what engine:git (E2) must reuse.

## Where

- Template repo `shroud-labs/shroud-template-hello` (PR #3, branch `security/secret-scan`, stacked on PR #1):
  - `scripts/secret-patterns.json`: **canonical rule set** (`version: 1`). `rules` = `{id, description, regex}` for values in added lines; `forbiddenPaths` = `{id, glob}`; `allowedPaths` = exact names (`.env.example`).
  - `scripts/secret-scan.py` (stdlib only, Python 3.9+): `--staged`, `--range A..B` (parses `git log -p --unified=0`, so a secret added and later removed in the range is still caught), `--all` (tracked files, skips binaries and files > 2 MB), or file args. Exit 0 clean / 1 found / 2 error. Prints only the first 4 chars of a match.
  - `.githooks/pre-commit` + `scripts/install-hooks.sh` (`core.hooksPath`), `scripts/test-secret-scan.sh` (self-test with runtime-generated fake keys), `scripts/enable-secret-scanning.sh <owner>/<repo>`, `docs/SECURITY.md`.
  - CI: `Secret scan` job in `ci.yml` (self-test, `--range base..head` on PRs, `--all` always), included in `CI passed`.

## Rules for editing the pattern file

- Regexes must behave the same in Python `re` and `java.util.regex`: no named groups (syntax differs), no possessive/atomic groups, inline flags only at the start (`(?i)...`). Lookaheads are fine. T3 checked all 15 rules on samples in both engines with identical results.
- Globs use only `*`. A glob without `/` matches the file name; with `/` the whole path. Python uses `fnmatchcase` (case-sensitive).
- Keep `.gitignore` in the template in sync with `forbiddenPaths`.
- The generic rule (`generic-secret-assignment`) needs a quoted literal of 20+ chars with at least one digit and one letter after a key/secret/token/password/access-key name. Placeholders without digits pass on purpose.

## E2 (engine:git) contract

- Bundle a copy of `secret-patterns.json` as a resource of `engine:git` (don't read it from the checkout: the agent can edit files in the checkout). Add a unit test that the bundled copy parses and that each rule matches a runtime-built sample.
- Scan the staged change before every JGit commit: added lines of each changed text file + forbidden paths. JGit does not run `.githooks`, so the Kotlin scanner is the only local gate. A finding blocks the commit and maps to `PipelineState.Failed` (Fix/Undo). Never log the matched value.
- When `version` changes, update the bundled copy in Shroud too.

## E2 implementation

- Bundled copy: `engine/git/src/main/resources/com/shroudlabs/shroud/engine/git/secret-patterns.json` (from template commit 312954e). Loaded as a Java resource, so it works on the JVM and in the APK.
- `SecretRules` (parse, globs, allow list) + `SecretScanner` (staged diff vs HEAD, or a commit vs its parent; histogram diff, added lines only; skips binary and > 2 MB content but still checks the path). Tests in `SecretRulesTest` build every sample at runtime.

## Open points

- GitHub secret scanning + push protection are **not enabled** on the template yet (needs the user's OK). Generated repos: E1/P1/B2 should call the same API as `enable-secret-scanning.sh`.
- No inline allow marker on purpose (the agent could abuse it). Revisit only if real false positives show up.

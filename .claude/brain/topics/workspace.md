# Workspace (engine:workspace)

Created by E1 (2026-12-19). Per-project checkouts, template bootstrap, `shroud.yaml`, file index.

## API (`com.shroudlabs.shroud.engine.workspace`)

- `Workspace` (Koin `workspaceModule`, single, `TemplateSpec.HelloWorld`): `createFromTemplate(id, NewProjectSpec)`, `config(id)`, `validate(id): List<Diagnostic>` (empty = usable), `index(id): FileIndex`, `checkoutDir(id)`.
- `NewProjectSpec(appName, packageName, repoName)`, `problems(): Set<SpecProblem>` for P1 field errors. `isValidPackageName` = `[a-z][a-z0-9]*(\.[a-z][a-z0-9]*)+`, no keywords, ≤150 chars, so it is valid as an Android applicationId and an iOS bundle ID. App name ≤30 chars, no control chars. Repo name `[A-Za-z0-9][A-Za-z0-9._-]{0,99}`.
- `BootstrapResult`: `Created(checkout, config, templateCommit)`, `InvalidSpec`, `AlreadyExists` (non-empty checkout), `Offline` (any non-HTTP IOException during download), `TemplateUnusable(detail)` (HTTP error, bad archive, drift, invalid result). `detail` is technical, not user copy.
- `ShroudConfig(version, entry: EntryRef?, apiSpecs)`; `ConfigResult.Valid/Invalid(diagnostics)`. **v2 (A1):** top-level `entry:` is either a section `file` (repo-relative path) + `function` (simple name) or one fully qualified name (`com.example.App`); optional. v1 is still read: `subset` and `preview` (with its indented `entry`) are ignored. Any other version is invalid. **No `shroud.yaml` = `ShroudConfig.Default`** (v2, no entry, no specs), not an error. Diagnostics carry the line number for syntax errors.
- `inspect(id): ProjectShape` (P1): KMP / Compose MP / Android / iOS / `shroud.yaml` from build-file text, plus `commonMain` Kotlin files. Used by `CompatibilityChecker` in engine:libraries.
- `FileIndex(files: List<IndexedFile(path, sizeBytes)>, truncated)`, sorted, skips `.git .gradle .idea .kotlin build xcuserdata DerivedData Pods node_modules`, cap 10 000 files. `kotlinSources` = `*.kt` (C4; was `interpreted` = `*Content.kt`).
- `EntryFinder.find(checkout)` → `EntryResult.Found(EntryPoint, source)` / `NotFound` (moved here from engine:preview in C4 so the import check can use it; rules in `topics/preview.md`). It reads the entry through `ShroudConfigParser`; an invalid `shroud.yaml` counts as no entry (the validator reports it).

## Layout on device

`files/projects/<id>/checkout/` (the app), `checkout.staging/` (only during bootstrap), `work/template.zip` (deleted afterwards). Paths come from `core:data` `ProjectStorage`.

## Bootstrap steps

1. Download `https://codeload.github.com/shroud-labs/shroud-template-hello/zip/<ref>` (`ref` defaults to `main`; a branch with a slash needs `refs/heads/<branch>`). Cap 64 MB.
2. `TemplateArchive.extract`: strips the single top folder, rejects `..`, absolute paths, backslashes, symlinks, >5 000 entries, >64 MB unpacked. Sets the exec bit from the central directory modes (Android writes 0711, which git still records as 100755). The zip comment is the commit SHA.
3. `TemplateCustomizer`: moves `kotlin/com/shroudlabs/hello` in every source set (through a temp dir, so `com.shroudlabs.hello.x` works), rewrites `com.shroudlabs.hello` and `com/shroudlabs/hello/` in text files, sets `app_name` (Android string escaping), `CFBundleDisplayName` (XML escaping), `rootProject.name`, README/CLAUDE.md titles. Then `leftovers()` must be empty.
4. `CheckoutValidator`: `settings.gradle.kts` and `gradlew` exist, `shroud.yaml` valid if present, and `EntryFinder` finds the entry (A1; the `entry.file` must be inside the checkout, in `commonMain`/`androidMain`, and declare `fun <function>()`). The same check is the config half of the agent's `validate`, so renaming or moving `App()` without updating `shroud.yaml` is a validation error.
5. Rename staging to `checkout/`.

## Gotchas

- GitHub's archive zip has no directory entries for some trees and Unix modes only in the central directory: `java.util.zip` can't see them.
- If the template gains a new text file type that mentions the package, add its extension to `TEXT_EXTENSIONS` in `TemplateCustomizer`, otherwise bootstrap fails with "Template package still referenced".
- Changing the template's `app_name`, `CFBundleDisplayName` line, `rootProject.name` or README/CLAUDE.md first line breaks the anchors on purpose (`TemplateUnusable`). Update `TemplateCustomizer` with it.
- The secret scan's `--all` mode needs a git repo. A fresh checkout has none until E2 makes the first commit.

## Tests

- Unit (`./gradlew :engine:workspace:testDebugUnitTest`): YAML/config, package rules, archive safety (traversal, symlink, flat archive, non-zip), installer end to end on `TemplateFixture` (renames, escaping, nested package, drift leaves nothing behind), file index.
- Device (`./gradlew :engine:workspace:connectedDebugAndroidTest`, needs network): downloads the real template. Try a template branch with `-Pandroid.testInstrumentationRunnerArguments.templateRef=refs/heads/<branch>`.

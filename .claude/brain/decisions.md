# Decision log

Newest at the bottom. Format: date, decision, why, rejected alternatives.

## 2026-12-19: Initial product and architecture decisions (planning session)

**Product.** Shroud is an Android app that wraps another Compose Multiplatform app (Android + iOS only), generated from a Hello World template or imported from GitHub. Many projects per user. Primary users are non-developers: they see a plain-language summary + before/after preview; raw diffs only in developer mode. Online-first with explicit offline states.

**Distribution: Google Play.** Play forbids executing code obtained outside Play (dex/jar/.so). LLM-generated code compiled to dex on device is likely to count as that. Therefore:
- `play` flavor previews via an **interpreter** of a restricted Kotlin/Compose subset, read directly from the source files (git stays the single source of truth).
- `dev` flavor (sideload) may use a compiled preview (kotlinc + D8 + `isolatedProcess`) if spike S4 succeeds.
- Rejected: compiled dex preview in the Play build (policy risk); a separate JSON UI IR (drifts from the Kotlin source).
- To be confirmed by S1.

**Runtime default: live preview.** Real builds are optional: CI builds the APK and the iOS app. Android is distributed via Firebase App Distribution, iOS via TestFlight. Rejected: installing APKs from Shroud (`REQUEST_INSTALL_PACKAGES` is restricted on Play); building iOS on Android (impossible: Kotlin/Native Apple targets and signing need macOS + Xcode).

**Crash isolation.** A wrapped app must never crash Shroud. `try/catch` cannot wrap `@Composable` calls, so the interpreter's evaluator guards each node (error boundary placeholder) and each interpreted lambda/coroutine (guarded dispatcher + `CoroutineExceptionHandler`), with execution budgets against loops. The compiled preview runs in a separate isolated process; a crash there becomes an error card. Every failure maps to `PipelineState.Failed` with Fix/Undo.

**Compilability.** Layered gates: agent `validate` tool + fix loop (≤3), then a required CI check on every PR (the real compiler is the source of truth), then branch protection on `main`, with "Publish" disabled until green. A red CI feeds its log back to the agent.

**Architecture.** Shroud is Android-only (KMP adds nothing: compiler, git and voice are JVM/Android). Nivali MVVM rules (Contract, sealed UiState/UiEvent, ViewModel, Koin, Navigation 3, build-logic convention plugins). Modules: `app`, `core:{designsystem,data,domain}`, `engine:{workspace,agent,runtime,compiler,git,github,voice}`, `feature:{projects,studio,changes,settings}`. One `StudioCoordinator` drives a sealed `PipelineState`. Interfaces only at real boundaries: `CodeAgent`, `PreviewEngine`, `GitRepository`.

**LLM.** For now, the Anthropic Java SDK called directly from `engine:agent`: `claude-opus-5-5`, adaptive thinking, explicit effort, streaming, `fallbacks: "default"`, the Anthropic text editor tool + custom tools, prompt caching. The API key is for development only and never ships in a Play build. Later: own backend (`BackendCodeAgent`) using the Claude Agent SDK or Claude Managed Agents (the sandbox can run real builds). Copilot SDKs would also be backend-only.

**Scope of edits: everything** (UI, logic, data). API contracts are explicit OpenAPI files in `api/` in the wrapped repo. Preview uses fakes generated from them. An optional Firebase backend uses the GitLive KMP SDK, with guided setup.

**GitHub.** GitHub only. Wrapped-app repos are public. Shroud opens PRs under its own identity via a **GitHub App** (`shroud[bot]`); the backend holds the App's private key and mints 1 h installation tokens. Fallback: fork + cross-repo PR. Users sign in with OAuth device flow for identity. Session branches `shroud/<date>-<slug>`, never force-push. Rejected: a machine user with SSH keys bundled in the app (extractable from the APK, which grants push access to everything the key reaches). The owner's personal SSH keys are only for local dev git work. Before the backend exists: a test bot PAT scoped to throwaway repos, entered in a debug-only screen.

**Public repo hygiene.** The template `.gitignore` covers secrets; a pre-commit secret scan runs in `engine:git`; GitHub secret scanning + push protection are on; configs come from CI secrets.

**Conflicts.** User choice. The default for non-developers is an AI merge with preview + confirm; it is never pushed without confirmation.

**Workflow.** Work proceeds phase by phase per `docs/EXECUTION_PLAN.md`. The brain records each task. After every phase the agent stops and the user runs `/clear`.

## 2026-12-19: S1 confirms interpreted preview for Play, compiled preview dev-only

**Decision.** The recommendation in ARCHITECTURE §1 stands. The `play` flavor previews only through the bundled interpreter. Compiled dex preview (kotlinc + D8 + DexClassLoader) never ships in the Play build. The interpreter gets hard policy constraints: whitelist-only call resolution, no reflection, no JNI, no direct Android API access, and no install or launch of other apps (see `brain/topics/play-policy.md`).

**Why.** The Device and Network Abuse policy forbids downloading dex/JAR/.so from outside Play, but "does not apply to code that runs in a virtual machine or an interpreter where either provides indirect access to Android APIs". A whitelist interpreter fits that exception. Compiling downloaded source to dex on the device is a grey area, and the Malware policy treats arbitrary code execution as a vulnerability or backdoor.

**Rejected.** Compiled preview in the Play build (account risk). An interpreter with reflection-based "call anything" fallback (it would give direct API access and break the exception).

**Open.** Play support has not confirmed this yet. The user sends the drafted question (Q9). The answer is needed before B4.

## 2026-12-19: S2 picks a hand-written subset parser for the interpreter

**Decision.** `engine:runtime` parses wrapped-app Kotlin with its own pure-Kotlin lexer + recursive-descent parser that accepts only the supported subset, producing a Shroud AST with a source range on every node. Rendering resolves each node in plain Kotlin under a guard, then calls Shroud-owned composables with validated arguments ("resolve, then render").

**Why.** Measured in S2 (release, emulator): it adds no APK size and parses 1,000 lines in about 0.8 ms. Its rejection of out-of-subset code doubles as the agent's `validate` check, with our own messages. It has no JNI or reflection, which fits the Play interpreter constraints. Its AST was identical to tree-sitter's, ranges included. Kotlin CI stays the source of truth for "does it compile", so the parser doesn't need full Kotlin coverage.

**Rejected.** tree-sitter-kotlin via JNI: the available prebuilt `.so` isn't 16 KB aligned (Play blocker). Building it ourselves needs the NDK, adds about 5 MB per ABI, and was still about 17× slower because of per-node JNI conversion. Kotlin PSI (`kotlin-compiler-embeddable`): it works on ART but adds 16 MB, relies on internal opt-in API that changes every Kotlin release, and needs a blanket R8 keep. It remains the fallback if the subset grows past what a hand parser can maintain.

**Open.** S2 ran on an emulator only (user-approved). Confirm on a physical device when available.

## 2026-12-19: S3 confirms JGit over HTTPS + GitHub REST for push and PRs

**Decision.** `engine:git` uses JGit 8.0 over HTTPS with `UsernamePasswordCredentialsProvider("x-access-token", token)`, and `engine:github` opens PRs with the REST API (`POST /repos/{owner}/{repo}/pulls`). The bot identity comes from the token owner; commits use the bot's `<id>+<login>@users.noreply.github.com` email for author and committer. Until B2 the token is a fine-grained PAT of `shroud-bot` (member of `shroud-labs`, scoped to `shroud-s3-sandbox`), entered at runtime and never persisted in the spike. The `x-access-token` username keeps the same code path for GitHub App installation tokens later.

**Why.** S3 ran clone, branch, commit, fetch, push and PR creation end to end from the emulator in debug and R8 release builds (PRs #1 and #2 by `shroud-bot`). JGit needed only core library desugaring and its resource bundles; no git binary, no SSH, no native code. The token was found nowhere in the repo, its history, either APK, or the app's data directory.

**Rejected.** SSH transport (needs a private key on the device, which must never ship). Putting the token in the remote URL (it would be written to `.git/config` on disk). A GitHub client library for one REST call (platform `HttpURLConnection` + `org.json` were enough for the spike; E3 can revisit with Ktor if it already uses it).

**Open.** JGit 8 is verified on API 37 only; minSdk 26 must be checked in E2. No physical device yet.

**Also decided (2026-12-19, user).** The workspace repo is public at `shroud-labs/Shroud`. Commits and PRs must not list Claude as author or co-author.

## 2026-12-19: S4 makes the dev-flavor compiled preview a go, in a non-isolated `:preview` process

**Decision.** B3 stays in the plan. The `dev` flavor may embed `kotlin-compiler-embeddable` + the Compose compiler plugin + D8 (`com.android.tools:r8`), compile the wrapped app's sources on device, and run the result in a separate `:preview` process (`android:process=":preview"`, **not** `isolatedProcess`). Dex bytes go over binder into `InMemoryDexClassLoader`; no dex file is ever written. The UI is shown in Shroud through `SurfaceControlViewHost` / `SurfacePackage` in a `SurfaceView` (dev minSdk 30). The play flavor is unchanged: interpreter only.

**Why.** S4 ran the whole path on the emulator in debug and R8 release builds: cold compile 0.9–2.0 s, D8 0.1–0.4 s, render ~15 ms, working input, and a crash in compiled code that killed only `:preview` while Shroud showed the stack trace and recovered. An `isolatedProcess` can load the dex but can't create any View, because it gets no window manager service, so it can't render Compose.

**Rejected.** `isolatedProcess` (no UI possible). Writing dex to disk + `DexClassLoader` (Android 14+ needs read-only files, and in-memory loading is simpler). Running compiled code in Shroud's own process (a crash would take Shroud down). Dropping B3 (the spike worked).

**Open.** `:preview` shares Shroud's UID, so compiled code can read Shroud's files and use its Keystore keys. B3 decides whether that's acceptable for a developer-only sideload or whether the preview moves into a companion APK with its own UID. kotlinc should run in its own process too (B3).

## 2026-12-19: F1 application id and build-logic layout

**Decision.** The application id and base namespace are `com.shroudlabs.shroud` (user answer to Q6). The `dev` flavor adds the `.dev` suffix, so both flavors can be installed side by side. Module namespaces are `com.shroudlabs.shroud.<group>.<name>`. `build-logic/convention` has three plugins: `shroud.android.application` (app only), `shroud.android.library`, and `shroud.android.feature` (library + Compose + lifecycle + Koin + coroutines). The flavors (`preview` dimension: `play`, `dev`) are declared in `app/build.gradle.kts`, not in a convention, because only `app` has them. Library modules have no flavors, and dev-only code is wired with `devImplementation`. AGP 9's built-in Kotlin is used, so no module applies `org.jetbrains.kotlin.android`.

**Why.** A Play application id can't change after the first upload, and `shroud-labs` is the GitHub org. An application convention keeps compileSdk, minSdk, Java target and Compose in one place for `app` too, instead of duplicating them in its build file.

**Rejected.** `com.shroud` (a domain nobody on the team owns). Flavors in every library module (they multiply variants and aren't needed when `app` picks implementations through flavor source sets and DI).

## 2026-12-19: F2 visual direction (Q7): Material 3 with a fixed brand palette from the logo

**Decision.** Shroud's UI uses Material 3 components with a fixed light/dark color scheme and no dynamic color. Hues come from the Shroud Labs org avatar: primary = cyan (`#00687A` light / `#7FD3E6` dark), secondary = steel blue, tertiary = violet, surfaces are blue-tinted neutrals, and the dark background is the logo's near-black ink `#0B0E14`. Success and warning roles plus the cyan→steel→violet brand gradient live in `ExtendedColors`. The gradient is reserved for Shroud's own signature control (the mic), so it reads as Shroud, not as part of the wrapped app. Default M3 typography (Roboto), with slightly rounder shapes. Icons are hand-built vectors, not `material-icons-extended`.

**Why.** The user picked "M3 + brand palette" and asked for colors derived from the logo. A fixed scheme keeps overlay contrast predictable over any wrapped app. Every text pair is at least 4.5:1 (checked; values in `topics/design-system.md`).

**Rejected.** Dynamic color (contrast varies by wallpaper). A custom glass overlay (more custom work for v1). A custom font and the icons-extended artifact (new dependencies with no need yet).

## 2026-12-19: F3 domain shape

**Decision.** `core:domain` is a plain `kotlin-jvm` module (convention `shroud.kotlin.library`) whose only dependency is `kotlinx-coroutines-core` (as `api`, for `Flow`). `PipelineState` carries the data each state needs (request, change set, commit, diagnostics). Failures are a sealed `FailureReason` with technical `detail` strings that are never shown to users: features map the subtype to copy. Expected outcomes of git operations are typed results (`CommitResult`, `RemoteStatus`, `PushResult`), so "offline", "remote moved" and "secrets found" become `OfflineQueued`, `Conflict` and `Failed(SecretsDetected)` without parsing exceptions. `PreviewEngine` has no UI type; the render surface stays engine-owned. Timestamps are `kotlin.time.Instant`.

**Why.** Keeps domain free of Android and Compose (acceptance criterion and module rule), gives the coordinator one exhaustive `when` per type, and keeps user copy in string resources (rule 7).

**Rejected.** An Android library for domain (pulls in AGP for no reason). `Result<T>`/exceptions for expected git outcomes (untyped, easy to miss a case). A Compose type in `PreviewEngine` (domain must stay UI-free). `kotlinx-datetime` (stdlib `kotlin.time` covers it, no extra dependency).

## 2026-12-19: F4 secret storage and project namespaces

**Decision.** Secrets are encrypted with an AES-256-GCM key generated inside the Android Keystore (no user-auth requirement) and only the ciphertext is stored, in a dedicated preferences DataStore. Secret names are a closed `Secret` enum. A secret that can no longer be decrypted is deleted and treated as unset, so the user is asked again. Each wrapped project owns `files/projects/<id>/`, including its own preferences DataStore, so deleting the directory deletes the project. `SecretStore`, `ConnectivityMonitor` and `ProjectStorage` are concrete classes (no second implementation).

**Why.** Keys never leave secure hardware and nothing readable lands on disk. Library-free (no new dependency). A per-project root gives storage isolation and trivial cleanup.

**Rejected.** `androidx.security:security-crypto` / `EncryptedSharedPreferences` (deprecated, extra dependency). Proto DataStore (needs a serializer or protobuf for two strings). One shared preferences file keyed by project id (no isolation, hard cleanup). Seeding connectivity from `activeNetwork` (null right after process start on API 37).

## 2026-12-19: F5 app shell shape

**Decision.** The empty Projects start screen lives in a new `feature:projects` module (P1 extends it), not in `app`. It has no Contract yet because it has no user actions; P1 adds `ProjectsContract` with the first action. Flavor DI is a `flavorModule` per flavor source set that binds `AppFlavor` (enum in `core:domain`); `PreviewEngine` bindings join it in E4/B3. Navigation uses plain Nav3 (`rememberNavBackStack` + `entryProvider`), with keys in `app/navigation`. The cold-start window uses a DayNight platform theme whose background matches `ShroudTheme`, not the `core-splashscreen` library.

**Why.** Matches the module map (feature screens outside `app`), keeps flavor differences in DI, and avoids new dependencies. An empty contract interface would be ceremony.

**Rejected.** Screen inside `app` (would have to move in P1). `BuildConfig.FLAVOR` checks in features (features can't see app's BuildConfig, and DI keeps it testable). `koin-compose-navigation3` (not in the catalog, not needed for one screen). `androidx.core:core-splashscreen` (new dependency; window background is enough).

## 2026-12-19: F6 CI shape and Shroud remote

**Decision.** The Shroud repo is the public `github.com/shroud-labs/Shroud` (Q8). One GitHub Actions job assembles both debug flavors and runs Android lint across modules via unqualified task names (`lintDebug lintPlayDebug lintDevDebug`). Lint fails on errors only. The Gradle cache is written only from `main`.

**Why.** A public repo gets free Actions minutes, and the repo was already the remote. Unqualified task names need no module list as modules are added. Failing on warnings would block on version-bump notices that are out of task scope.

**Rejected.** `./gradlew check`/`lint` for every variant (adds release lint and R8 time for no extra signal now). A lint baseline (nothing to baseline at error level). `warningsAsErrors` (version-bump noise).

## 2026-12-19: T1 template shape

**Decision.** The template is a flat two-module Gradle project (`:composeApp` KMP library + `:androidApp`) with a hand-written `iosApp` Xcode project, all versions pinned in one catalog and no build-logic. Shared code is organised by package, not by Gradle module. The interpreted UI lives only in `*Content.kt` files. A screen's `Content` composable is stateless and takes plain values, and `shroud.yaml` points at a parameterless preview entry. `shroudId` is a no-op in every compiled build, not just release. The subset is versioned `0` (what the S2 interpreter actually supports), not the unconfirmed v1 proposal (Q1). Navigation is left out until the subset covers it.

**Why.** AGP 9 needs the separate Android app module. A flat project is easier for the agent to read and for E1 to rename. Keeping interpreted code in dedicated files keeps ViewModels, Koin and Flow outside the subset without making the preview lie. A compiled no-op has zero runtime cost, and nothing compiled needs the ID yet.

**Rejected.** Shroud-style multi-module layout with build-logic (heavy for a Hello World, more for the agent to keep consistent). One module with both KMP and `com.android.application` (not allowed by AGP 9). `testTag` inside `shroudId` (changes the semantics tree of release apps for no current consumer; revisit in B3). Compose resources for strings (outside the subset). Nav3 in the template now (v1.1 subset).

## 2026-12-19: T2 template CI and branch protection

**Decision.** The template has two workflows. `ci.yml` runs on every PR: an Ubuntu `Android` job (debug + release assemble, `:androidApp:lintDebug`) and a `macos-26` `iOS` job (`linkDebugFrameworkIosSimulatorArm64`, then an unsigned `xcodebuild -target iosApp -sdk iphonesimulator ARCHS=arm64` build). A `CI passed` aggregator job (`needs` both, `if: always()`) is the **only** required check. `distribute.yml` runs on pushes to `main`: a `secrets-check` job outputs which secret sets exist, and the Firebase App Distribution and TestFlight jobs run only when theirs are complete (skipped with a notice otherwise). Android release signing and `versionCode` come only from env vars (`ANDROID_KEYSTORE_PATH` etc., `BUILD_NUMBER`). iOS uses cloud-managed automatic signing through an App Store Connect API key (`-allowProvisioningUpdates`). Firebase upload uses `npx firebase-tools@16.0.1`. Branch protection (`scripts/protect-main.sh`): PRs only (0 approvals), strict `CI passed`, `enforce_admins`, linear history, no force push/deletion.

**Why.** One aggregator check lets jobs be added or renamed without touching branch protection on every generated repo. Gating on secrets keeps a fresh project green before any store account exists (the user chose this). Cloud signing means no certificates or profiles to store. First-party CLIs (`xcodebuild`, `firebase-tools`) avoid third-party actions receiving secrets. `enforce_admins` because the agent's commits must not bypass CI either. 0 approvals because who merges is still open (Q4).

**Rejected.** Requiring `Android` and `iOS` checks directly (rename breaks protection). Failing distribution when secrets are missing (red `main` on every new project). fastlane/match (Ruby toolchain, certificate repo to secure). Third-party Firebase/TestFlight actions (supply chain with secrets). Distributing the debug APK (random CI debug key per run blocks in-place updates). Rulesets instead of classic branch protection (classic is simpler to apply from a script and from engine:github later).

## 2026-12-19: T3 secret scan shape

**Decision.** The secret-scan rules are one JSON file (`scripts/secret-patterns.json` in the template), canonical there and later bundled into `engine:git`. The template scans with a stdlib-only Python script used by a local pre-commit hook (opt-in via `scripts/install-hooks.sh`) and by a `Secret scan` CI job that joins `CI passed`. On PRs it scans every commit's added lines (`--range`), not just the final diff, and always scans all tracked files. Forbidden file names are a separate glob list, so `git add -f` past `.gitignore` is still caught. Output redacts matches. No inline allow marker.

**Why.** A data file lets Python (CI) and Kotlin (engine:git) share one rule set without code generation. The repo is public, so history counts, not only the tip. Python ships on GitHub runners and macOS, so it adds no dependency. Without an allow marker the agent can't silence a finding.

**Rejected.** gitleaks/trufflehog action (third-party dependency in every generated repo; needs the user's OK; can't be shared with engine:git). Bash + `grep -E` (no lookaheads, BSD/GNU differences). Rules hard-coded in Kotlin only (CI couldn't use them). Reading the rules from the checkout at runtime in engine:git (the agent can edit them). Committed fake-key fixtures (would trip GitHub push protection and the scan itself; the self-test builds them at runtime).

## 2026-12-19: E1 template bootstrap via source archive

**Decision.** A new project is created by downloading the template's GitHub source archive (`codeload.github.com/<owner>/<repo>/zip/<ref>`, plain HTTPS, no credentials) and extracting it into a staging folder next to `checkout/`. There Shroud renames the package and display name, checks that nothing still references the old package, and validates `shroud.yaml` and the preview entry. Only then is the folder renamed into place. The zip comment gives the template commit SHA. Unix modes come from the zip central directory, which keeps exec bits and rejects symlinks. The package/bundle ID is **entered by the user** (P1 field), validated as lowercase dot segments without underscores or keywords so one value works on Android and iOS. Only user-visible names change (Android `app_name`, iOS `CFBundleDisplayName`, README/CLAUDE.md title, `rootProject.name` = repo name). Internal names (`HelloTheme`, `HelloApplication`, `Hello.app`, `PRODUCT_NAME`) stay. A missing rename anchor fails as `TemplateUnusable` (template drift). `shroud.yaml` is read by a small strict YAML-subset reader that rejects anything it doesn't understand.

**Why.** E1 comes before engine:git (E2) and must not depend on it. The archive gives a fresh tree with no template history, which E2 turns into the project's first commit. Staging + rename means a failed bootstrap leaves nothing behind. Keeping internal identifiers avoids breaking the Xcode project and CI on names with spaces or diacritics. The package scheme is the customer's choice (user answer). A strict reader fails loudly when the agent breaks the file, without adding a YAML dependency.

**Rejected.** JGit clone of the template (E2's job; brings template history). Bundling a template snapshot in the APK (goes stale, ships in every Play update). A fixed scheme such as `com.shroudlabs.apps.<slug>` or `io.github.<owner>.<slug>` (user wants it customer-specifiable). Renaming every `Hello` identifier (pbxproj and CI risk, nothing for the user to see). snakeyaml/kaml (new dependency for a 10-line file). Trusting `java.util.zip` alone (hides modes and symlinks).

## 2026-12-19: Test setup

**Decision.** `shroud.android.library` adds `kotlin-test-junit` to unit and instrumented tests plus `androidx.test:runner` 1.7.0 and `androidx.test.ext:junit` 1.3.0 with `AndroidJUnitRunner`. `shroud.kotlin.library` adds `kotlin-test-junit`. Approved by the user in E1.

**Why.** kotlin-test follows the Kotlin version (no extra pin). E2's acceptance is an instrumented test anyway.

**Rejected.** JUnit 5 (extra Android plugin setup), Robolectric (not needed: engine logic is plain `java.io`), kotlinx-coroutines-test (`runBlocking` is enough so far).

## 2026-12-19: E2 engine:git shape

**Decision.** `JGitRepository` implements `GitRepository` (core:domain), which E2 reshaped: typed results for expected outcomes (`CloneResult`, `CommitResult`, `FetchResult`, `PushResult`, `RevertResult`, `MergeState`, `RemoteFailure` = Offline/Unauthorized/NotFound), exceptions for everything else (callers map to `FailureReason.GitFailed`). Added `initialize` (first commit of a bootstrapped checkout), `currentBranch`, `discardChanges`, `mergeState`. `GitHubTokenSource` (fun interface) lives in core:domain so E3/B2 share it; for now Koin binds it to `SecretStore[Secret.GitHubToken]`. Session branches are `shroud/<yyyyMMdd>-<slug>` (ASCII slug from the request, `-2`, `-3` on collision) and start from `origin/<default>` (local default if never fetched). Commits stage everything, scan the staged diff with the bundled rules and, on a finding, unstage everything and return `BlockedBySecrets(findings)` (path, line, rule id, never the value). Reverts are scanned too, because reverting a secret's removal adds it back. Merge detection: ancestry, or else every path the branch changed since the merge base has the branch's blob on `origin/<default>` (covers squash and rebase). Project metadata (default branch, owner/repo) and the bot identity go into `.git/config`; the token never does. Per-project `Mutex` serializes operations.

**Why.** Typed results let the coordinator show Offline/Conflict/Secrets states without parsing exceptions. Starting sessions from the published default branch keeps unmerged earlier sessions out of new ones. Content-based merge detection works whatever merge method Q4 ends up with; E3 can still use the PR's `merged` flag as the authority. A local bare repo is a throwaway remote that needs no token and no network, so the same scenario runs on the JVM and on the device.

**Rejected.** Throwing for offline/rejected (forces string matching in the coordinator). Branch names with time (`yyyyMMdd-HHmmss` from S3: noisy for users; collision suffix is enough). Reading the rules from the checkout (agent-editable). Running the scenario against real GitHub with the bot PAT in instrumentation args (token would sit in the command line and logcat). Shallow clone (complicates merge detection and push; revisit for big imports).

## 2026-12-19: E3 engine:github on Ktor, typed results, no-scope device flow

**Decision.** engine:github uses Ktor 3.6.2 (OkHttp) + kotlinx.serialization (user's choice). Every call returns `GitHubResult` with a `GitHubError`; merge and repo creation have their own result types. Device flow asks for no scopes (identity only); repo writes use the bot token. Redirects are not followed automatically so the token never reaches the log storage host. New repos are public, squash-only, created in an org passed as `RepoRef.owner` (Q3 open). The OAuth client ID is a constant in code, since device flow has no client secret.

**Why.** Typed results let the coordinator show offline/permission/CI states without parsing. Least privilege for the user token. Squash-only matches the linear-history protection.

**Rejected.** HttpURLConnection + org.json (user preferred Ktor). Following redirects with auth. A `repo` scope on the user token. Client ID as a Gradle property (no secret involved).

## 2026-12-19: E4 engine:runtime shape and subset v1

**Decision.** Q1 resolved: the user confirmed the proposed v1 subset. The implementation adds small, guard-safe extras: `while`, Int ranges, `throw`/`error`/`require`/`check`, simple list/string helpers, plain (non-composable) helper functions, visibility modifiers and default parameter values, `forEach { }` rendering in composition, `Unit`. Deferred: template design-system components (none exist yet), vector images, `null`. `engine:runtime` depends on `engine:workspace` (reads `shroud.yaml` and files). One `Program` + one `RuntimeHost` per load; the previous host is disposed, so interpreted state resets on reload. `InterpretedPreview` is bound as `PreviewEngine` in both flavors until B3. `LaunchedEffect` is re-implemented on `DisposableEffect` + a guarded scope. Budgets: composition 50k steps / 150 ms, lambdas and effect segments 200k / 500 ms, call depth 64, composable nesting 32, lazy items 10k. ErrorNode text is technical until P2.

**Why.** Every extra is cheap to guard and something the agent writes naturally, so fewer edits fall outside the preview. A fresh host per load avoids stale state bound to shifted spans. The real `LaunchedEffect` runs user code in Compose's scope, where an exception kills the process.

**Rejected.** Caching state across reloads by span (spans shift on every edit). Using Compose's `LaunchedEffect` with a try/catch inside (a hang still blocks the main thread without budgets). Catching measure-time crashes (impossible from composition; rejected statically instead).


## 2026-12-19: E5 engine:agent shape

**Decision.** `anthropic-java` 3.17.0 (user-approved; newest release at least two weeks old). Beta Messages endpoint for typed `fallbacksDefault()` and `display: updates`. Manual tool loop, not `BetaToolRunner`. Extra `finish(summary, commit_message)` tool ends a run; Shroud validates again before accepting it. A failed validation counts as a fix attempt; more than `FixLoop.MAX_ATTEMPTS` (3) fails with `ValidationFailed`. Edits stay on disk when a run fails (the coordinator decides discard vs "Fix it"). One OkHttp client is cached per key. Effort `high` for edits.

**Why.** The loop must emit `FileChanged`/`Validated`/`FixAttempt` as they happen and enforce validation, which the runner's hooks would only approximate. `finish` gives a structured summary and commit subject without forced `tool_choice` (400 on Opus 5.5). Re-validating on `finish` guarantees only validated edits reach preview.

**Rejected.** Parsing summary/commit from final text (fragile). Separate low-effort call for the commit message (one more request; `finish` already has it). `BetaToolRunner`. Raw HTTP via Ktor (skill requires the SDK). Showing the model's progress notes to users (can be technical).

## 2026-12-19: E6 engine:voice on the default platform recognizer

**Decision.** `VoiceRecognizer` is a concrete class (no interface) over `SpeechRecognizer.createSpeechRecognizer`, exposing a cold `Flow<VoiceEvent>` per session plus `stop()`. Errors map to a small `VoiceError` enum. An empty final result falls back to the last partial. `cancel()` is sent only for sessions the collector abandons. The engine checks the permission; the request UI lives in Studio (P2). Test speech is fed via `EXTRA_AUDIO_SOURCE` from WAV fixtures.

**Why.** On the target emulator the on-device recognizer rejects Czech, and the default Google service handles cs and en with partials. A cold flow matches how the Studio ViewModel will combine it and gives cancellation for free. Requesting a permission needs an Activity, which engines must not own.

**Rejected.** `createOnDeviceSpeechRecognizer` (no Czech). A cloud speech API (new dependency, key handling, cost). A `VoiceInput` interface in core:domain (only one implementation; add it if P2 tests need a fake). Driving live-mic tests through host audio playback (fragile, needs mic access on the Mac).

## 2026-12-19: Q3 generated repos live in the Shroud org for now

**Decision.** P1 creates generated repos in `shroud-labs` (`ProjectCreator.GENERATED_REPO_OWNER`) with the bot token and invites the signed-in GitHub user as a collaborator with write access. Moving a repo to the user's account comes later (GitHub App or user token). Projects are saved as `SettingUp` after the first local commit, so the GitHub steps (create repo, push, protect `main`) can be retried. A taken name is checked before any download.

**Why.** It works today with the existing bot PAT; the device-flow user token has no scopes and can't create repos. Saving before the remote steps means a network failure never loses a created app.

**Rejected.** User's account now (needs a `public_repo` user token or the GitHub App first). Shroud org permanently (users never own their repo).

## 2026-12-19: P1 project storage, import rules and compatibility report

**Decision.** `ProjectRepository` (core:data) stores one JSON record per project in a Preferences DataStore and deletes the project folder with it; leftover folders older than the process are cleaned when the list opens. Import clones a public repo, then `CompatibilityChecker` (engine:runtime) reports Kotlin Multiplatform / Compose Multiplatform / Android / iOS / `shroud.yaml` from build-file text and the share of `commonMain` composables the subset checker accepts. Only KMP + Compose MP + Android apps can be added; others are shown and discarded. Form fields use `TextFieldState` owned by the ViewModel and observed with `snapshotFlow`. A dev-flavor, debuggable-only `DevSecretsImporter` moves secrets piped into `files/dev_secrets/` into `SecretStore` at start.

**Why.** String fields round-tripped through `combine`/`stateIn` dropped and reordered fast typing on the device. Text heuristics on build files are enough for a yes/no report and need no Gradle. The importer hook is the only way to get the bot token into the Keystore-backed store before the settings screen (P4).

**Rejected.** Room for a handful of records. Running Gradle/tooling API for the report. `onValueChange` + StateFlow text fields. A temporary token field in the create screen (user-visible, P4's job).

## 2026-12-19: Direction change: run full apps by compiling on the device, no Google Play

**Decision (user).** Shroud must create complex apps and import existing ones, run them end to end inside Shroud, and change and recompile them by voice or text. The user chose **on-device compilation without Google Play distribution** over a cloud build + companion SDK and over keeping the interpreter-first Play plan. `docs/ARCHITECTURE.md` and `docs/EXECUTION_PLAN.md` must be rewritten around this before P2.

**Why.** The interpreter only covers a small UI subset (`*Content.kt`); a real CMP template scored 0% (AnimatedVisibility, compose resources, `expect fun`). The S4 spike showed kotlinc + Compose plugin + D8 running on the device in seconds.

**Rejected.** Cloud Gradle builds + a companion SDK in the wrapped app (needs a build backend, 30–90 s per change). Keeping the Play interpreter plan (can't run real apps).

**Open for the plan rewrite.** Arbitrary dependencies of imported apps (resolve and ship classpath jars/AARs to the device), Android resources and compose resources, KSP/annotation processors, incremental compilation, the `:preview` process sharing Shroud's UID (S4), distribution outside Play, and what remains of the interpreter (maybe instant UI preview only).

## 2026-12-19: Plan revision for on-device compilation (resolves the direction-change open points)

**Decision (user, via plan-revision questions).**
- **Run model: embedded only.** The app's root composable runs in the `:preview` process inside Shroud. A real APK is built only on demand from Publish.
- **Libraries: bundled platform + downloads.** Shroud ships a pinned platform (Compose, AndroidX lifecycle/viewmodel/navigation, coroutines, serialization, Ktor, Koin). Other libraries are resolved from Maven Central/Google on the phone, dexed once and cached. The platform version wins on conflicts.
- **LLM access: user's own Anthropic key now**, backend proxy later (optional B1).
- **Interpreter removed** (task C4), along with the play/dev flavors. The compiler is the agent's `validate` tool. Tap-select uses `Modifier.shroudId` as a semantics tag in `:preview`.
- **Isolation: same-UID `:preview` process** (user chose it over a separate runner APK, knowing imported code could reach Shroud's tokens). Mitigation: `:preview` never initialises secrets/Koin/networking, plus an import warning.
- **Publish = user's choice:** "Create APK" (on the phone or by CI) or "Publish to GitHub". GitHub repos belong to the user, who adds `shroud-bot` as a collaborator and pastes the repo link. Supersedes Q3 (the `shroud-labs` org): new projects are local until published.
- **Q4 resolved:** Shroud's Publish squash-merges the PR via the API once CI is green.
- **Distribution:** signed release APK on GitHub Releases (key in CI secrets). Old B4 (Play) dropped.
- **Q2 resolved by the new design:** whatever compiles runs. Code that fails to compile never reaches preview (agent fix loop, then `Failed` with Fix/Undo). Features that need a real install (manifest, `Application`, extra activities) are reported and seen via Create APK.

**Constraint kept (agent, from the no-secrets rule).** The bot token can't ship in any APK: anyone could extract it and push to every repo that added the bot. Until B2 (bot credential backend) exists, only debug builds with `dev_secrets` can publish to GitHub. B2 is required before Shroud goes to other users.

**New phases.** 4 Compiled runtime (P1 done, C1 compiler, C2 platform, C3 preview, C4 remove interpreter, C5 downloaded libraries, C6 Compose resources). 5 Features (P2 Studio, P3 Changes, P4 Settings, P5 Publish, P6 on-phone APK). 6 Robustness. 7 Backend + release (B2 bot backend, B3 GitHub Releases, B1 optional LLM proxy).

**Rejected.** Real APK as the only run model (reinstall + state loss per edit, overlay needs a floating window). Fixed bundled library set only (most real apps wouldn't import). Downloading everything including Compose with a child-first class loader (most complex, version clashes with Shroud's own Compose). Keeping the interpreter as an instant preview (two engines to maintain). Separate runner APK (extra install step; user accepted the same-UID risk). Repos in the `shroud-labs` org (users should own their repos).

## 2026-12-19: C1 compiler shape

**Decision.**
- **K2 fragments** (`-Xfragments`, `-Xfragment-refines`, `-Xfragment-sources`) per KMP module, one kotlinc run per Gradle module in dependency order, dependency classes on the classpath. Same model as the KMP Gradle plugin, so expect/actual inside a module works (verified on the JVM).
- **Android application modules are not compiled.** Shroud embeds the root composable; app modules need `R`/`BuildConfig`/manifest.
- **Dex returned as file paths, not bytes**, over binder (1 MB transaction cap; both processes share the UID). C3 loads bytes into memory from those files.
- **`CodeValidator` interface in core:domain** for the agent's gate, because play and dev bind different implementations until C4. `PreviewEngine` extends it for now.
- **Validator returns errors only**, warnings are dropped so the agent doesn't make unrequested edits. Compiler breakage is not a code error: `ValidatorUnavailableException` → `AgentEvent.Failed(reason)` instead of a fix attempt.
- **Compile classpath = the dev variant's runtime classpath** (androidx, kotlinx, koin, stdlib) as raw AAR `classes.jar`, so compiled code links against exactly what Shroud runs. C2 narrows it to the pinned platform.
- **Device tests live in `app/src/androidTestDev`** and use the app's real Koin graph, because the toolchain assets and the `:compiler` service only exist in the app APK.

**Rejected.** One kotlinc run over all modules (breaks `internal` and module boundaries). `-Xmulti-platform` without fragments (K2 needs the fragment structure for expect/actual in one module). `android-classes-jar` artifacts (drops `.kotlin_module`). Returning dex bytes in the Bundle (1 MB cap). Compiler self-test via a library androidTest (no assets there).


## 2026-12-19: C2 platform library set

**Decision.**
- **Platform contents (user):** Navigation 3 only (no Navigation Compose 2.x); extras material-icons-core, kotlinx-datetime, ktor-client-logging; Koin compose + compose-viewmodel; new runtime libraries in the `dev` flavor only until C4. **kotlinx-serialization compiler plugin bundled** (user approved) so `@Serializable` compiles on the phone.
- **Platform = a second version catalog `shroudPlatform` (`gradle/platform.versions.toml`) with the coordinates wrapped apps declare.** Shroud depends on exactly those coordinates, so the template's declarations, Shroud's runtime and the compile jars can't drift. The template copies the catalog verbatim.
- **Compile jars = resolved closure of the platform roots** in the variant's runtime graph, not a group filter over everything Shroud has. Shroud-only libraries (datastore, JGit…) stay out of the wrapped app's classpath.
- **kotlinx-datetime 0.8.0**, not 0.9.0 (one day old at the time).
- **R8 keeps stay hand-written** with a build-time coverage check, because AGP 9's variant API can't add generated ProGuard files.

**Rejected.** Group-prefix filter (leaks Shroud-only libraries, missed Ktor). Duplicating versions in `libs.versions.toml` with AndroidX coordinates only (template and Shroud could drift silently). Generated keep rules via `buildTypes.proguardFiles` on a task output (no task wiring). Pinning kotlinx-datetime 0.6.2 to match Ktor (Ktor doesn't use its `Instant`). ABI-stripping jars (bigger job; noted in `topics/libraries.md`).


## 2026-12-19: C3 embedded preview

**Decision.**
- **Template starts Koin in `App()`** (`KoinApplication(configuration = koinConfiguration { … })`) and drops its `Application` class (user). Shroud runs only the entry composable, so everything the app needs must start inside it.
- **`shroudId` is a semantics property named `ShroudId`** in the template (user), matched by key name in `:preview`'s hit test.
- **Verification host = dev-only Preview lab activity** (user) until Studio (P2); the template stays minimal and the counter lives in a test fixture (user).
- **A fresh `:preview` process per build.** Static state of the previous class loader (Koin global context, library singletons) otherwise breaks the next build.
- **Last good build = first frame drawn + 2 s still running.** Simple and needs no user action; a build that only fails on a tap counts as good.
- **`:preview` crash handler kills the process itself** and doesn't chain to Android's default handler (it blocked the main thread, so crashes looked like hangs, and it can show the system crash dialog).
- **Rebind after each death** instead of Android's automatic service restart (backs off for crash loops).
- **Dev flavor minSdk 30** now (SurfaceControlViewHost); C4 makes it app-wide.
- **`PreviewLoadResult.Failed(reason)`** added for compiled code that can't run (compiler broke, no entry, crash/hang on start).

**Rejected.** Running `Application.onCreate` of the app in `:preview` (needs the app module's `R`/`BuildConfig`/manifest). `testTag("shroud:…")` for IDs (collides with apps' own test tags). Reusing one process with a new class loader per build (static state leaks). Removing the SurfaceView while the crash card shows (the re-added view never got a surface on API 37).

## 2026-12-19: C4 remove interpreter and flavors

**Decision.**
- **No product flavors, no debug `applicationIdSuffix`.** Debug-only code lives in `app/src/debug`; `buildTypeModule` exists in both debug and release source sets so `ShroudApplication` stays build-type agnostic.
- **The import check lives in `engine:libraries`** (it needs `PlatformManifest`); `EntryFinder` moved to `engine:workspace` so both the checker and the preview use it without a libraries → preview dependency.
- **Build files are read as text**, never by running Gradle. Test, debug-only and non-Android source sets/configurations and BOMs are ignored.
- **A supported app with blockers can still be added** (Add is gated by KMP + CMP + Android, as before); blockers explain why it can't run yet.
- **Agent real-API scenarios run in `app` androidTest** through the Koin graph (compiler validation); `engine:agent`'s loop test uses a scripted validator.
- **`AppFlavor` deleted** (no consumers).

**Rejected.** Keeping `PlatformManifestSource.load()` nullable (every build has the asset now). Parsing Gradle files with a real Kotlin script parser (heavy; the regex reader covers catalogs, string notation and CMP accessors).

## 2026-12-19: C5 downloaded libraries

**Decision.**
- **Resolve and download in the main process, dex in `:compiler`.** Networking must never run in `:compiler`/`:preview` (same-UID isolation rule); D8 is heavy and belongs with kotlinc.
- **Platform always wins.** A transitive request for a newer *patch* of a platform library is accepted (runs against the platform version); a newer minor/major, or any newer direct request, is a `NeedsNewerPlatform` problem shown as "newer than the ones Shroud has".
- **Highest requested version wins** among downloaded libraries (Gradle's default), via a fixpoint; only what is reachable with the selected versions counts.
- **Cache layout:** `noBackupFilesDir/libraries/maven/<maven path>` (files never refetched), AAR jars in `<aar>-aar/`, dex in `<jar>.dex/d8-<toolchain stamp hash>/`, all written via temp + rename. Per project `build/libraries.json` (`{key, jars}`) so a compile needs no network or metadata parsing.
- **The import check downloads** when a supported, KSP/kapt-free app has non-platform libraries, so the report is real (not-found, newer platform, native code).
- **Coil 3.6.3 as the acceptance library** (3.7.0 needs Kotlin 2.5).

**Rejected.** Dexing in the main process (OOM/crash risk in Shroud). One merged dex for all libraries per project (no reuse across projects, re-dex on every change). Running Gradle/Maven resolver libraries on the phone (too heavy, needs JVM-only APIs). Blocking every newer transitive request (Coil's profileinstaller 1.4.1 vs platform 1.4.0 would block common libraries).


## 2026-12-19: C6 Compose resources

**Decision.**
- **Support both resource APIs** (user: "support everything, old or new; it shall be embedded"). The C6 acceptance repo is archived and uses CMP 1.5's `painterResource(String)` over Java resources; modern apps use generated `Res` over `composeResources/`. Both run embedded.
- **components-resources is downloaded per app** (user decision), not added to the platform. Its `AndroidContextProvider` is started by a generic mechanism: `<provider>` classes from downloaded AARs' manifests are instantiated and `attachInfo`'d in `:preview` with the project Context (only classes from the app's loader; failures skipped).
- **`Res` is generated on the phone in `:compiler`** with the plugin's public shape (package rule, extension properties, `.cvr` byte ranges), so app code is identical to a Gradle build.
- **Files reach the app through public APIs:** `ResourcesLoader` + `ResourcesProvider.empty(AssetsProvider)` on the display context's Resources (AssetManager reads, fonts), plus a parent class loader for Java-resource reads; one merged folder, copied into the dex snapshot.
- **Old templates:** versions from `gradle.properties` and inline plugin versions; `kotlin-stdlib-jdk7/jdk8/common` treated as the stdlib; Material 2 and appcompat etc. are just downloads.

**Rejected.** Adding components-resources to the platform (user chose download). Setting its context by reflection on a known field (works only for one library). Building an APK/zip of the assets to add via `ResourcesProvider.loadFromApk` (needs packing on every run). Hidden `AssetManager.addAssetPath` (non-SDK API). Changing the acceptance to a modern-only fixture (user wants old apps embedded too).

## 2026-12-19: P2 Studio

**Decision.**
- **Studio's "overlay" is a panel below the app, not drawn over it.** The embedded surface is Z-ordered above Shroud's window (needed for touches, S4), so anything Compose draws over it is hidden. The app gets the area between the top bar and a bottom panel (input, progress, review card); the crash/problem card replaces the app (surface set INVISIBLE). The selection outline is drawn inside `:preview` (`SelectFrame`).
- **`StudioCoordinator` lives in `feature:studio`**, one per open project (Koin factory), with its own scope on the main thread; it is the only writer of `PipelineState`. It takes voice as a `Flow<VoiceEvent>` argument (`listen(events)`), so it needs no voice abstraction and stays JVM-testable.
- **`PreviewEngine` gained `restart()` and `snapshot()`** so the coordinator depends on the interface (fake in tests); surface hosting and select mode stay on `CompiledPreview` (Android types, ViewModel only).
- **`load()` is Ready only after the first frame.** Before, "Shown" (SurfacePackage created) counted as started and the heartbeat began while the first composition was still running; on a loaded emulator that took >5 s and was reported as a hang. Render timeout 15 → 30 s, covering process start to first frame.
- **Before/after = two small JPEGs from `:preview`** (`snapshot(maxWidth=360)`, software draw of the app's view, hardware bitmaps → null). Taken before the agent runs and 1 s after the new build drew.
- **Opening Studio discards uncommitted edits** (an unaccepted change left when Shroud closed mid-change) and starts a `shroud/<date>-changes` session branch when on the default branch; an existing session branch is reused.
- **Go back = discard + `load()`**, not `restart()`: a rejected build that ran 2 s is already the "last good" dex snapshot, so restart would show the rejected change. Recompiling the unchanged sources is a cache hit.
- **Voice fills the text field; the user sends.** Speech recognition gets words wrong and ARCHITECTURE §3 asks for edit-before-send; `InputMode.Voice` is kept when the text came from voice.
- **Try again re-runs the same words** after discarding; Fix it re-runs the pending request with the failure (or a fixed "the app stopped working" instruction when the crash is in saved code).

**Rejected.** Compose `Popup` windows for a floating mic over the app (separate window above the surface would work, but IME focus and touch pass-through need more work; can revisit). Moving `SurfaceView` to Z-below (embedded app gets no touches, S4). Screenshots via `PixelCopy` in Shroud (not tried: unclear whether it captures the embedded SurfaceControl child; drawing in `:preview` is certain). Auto-sending the voice transcript.

## 2026-12-19: P3 Changes

**Decision.**
- **History and conflicts live in `feature:studio`, not a separate `feature:changes`.** Go back and conflict resolution must reload the embedded app and go through `StudioCoordinator` (only writer of `PipelineState`); a separate screen would need a second coordinator or cross-feature calls. The history replaces the app area (surface hidden), like the problem card.
- **Go back = `git revert` (new commit), only for changes saved on this phone** (not published, not merges, not the root, not already gone back, not itself a go-back). If the reverted code doesn't run, Shroud `resetTo`s the previous head and says the change can't be undone on its own.
- **Published changes are taken in on Studio open:** fetch, compare HEAD with `origin/<default>`. Behind → fast-forward with a notice. Diverged → conflict screen, unless the session was already published (`mergeState == Merged`, e.g. squash), which starts a new session. Offline/no access → skip silently.
- **Conflict choices are whole-version:** Combine = recursive merge, conflict markers handed to the agent with `COMBINE_INSTRUCTION` (no conflicts → straight to review); Keep mine = `ours` strategy (their commits recorded, files unchanged); Keep theirs = `theirs` strategy. All three are left uncommitted, previewed and reviewed; Keep it commits the merge commit (JGit reads `MERGE_HEAD`), Go back aborts the merge and returns to the conflict screen. Nothing is pushed.
- `commitAll` commits while `MERGE_HEAD` exists even with no file changes (Keep mine).

**Rejected.** `-X ours/theirs` (per-hunk) for Keep mine/theirs: half-merged apps can fail to compile and the words promise a whole version. Auto-committing a clean textual merge (it can still break the build; ARCHITECTURE says never without a preview). Allowing Go back on published template/infra commits (seen on device: "Pin the Shroud platform library set" offered Go back). Reset-based undo of saved changes (destroys history; revert keeps it).

## 2026-12-19: P4 Settings + dev mode

**Decision.**
- **Models offered: Opus 5.5 (default), Sonnet 5.5, Fable 5.2** (user's choice). All three accept the agent's request unchanged (adaptive thinking, `display: updates`, effort high, `fallbacks: "default"`). Haiku 5.5 left out: weaker at edits and no server-side refusal fallback.
- **Usage = estimated cost this month** (user's choice), computed on the phone from token counts × list prices in `AgentModel`, labelled an estimate with a link to the Anthropic console. Tokens only in developer mode.
- **Delete lives in Settings → Your apps** (user's choice) with a confirmation that names what is lost (unpublished changes) and what isn't (GitHub repo).
- **Key is checked before it is stored** with `GET /v1/models/claude-opus-5-5` (free). The settings screen never shows any part of a saved key.
- **Missing/rejected key is its own `FailureReason.ApiKeyNeeded`**, so Studio can send the user to Settings and retry the same request instead of offering "Let Shroud fix it".
- **Developer mode is debug-only by construction:** UI behind `BuildConfig.DEBUG` (R8 strips it, resource shrinking drops its strings), plus a stored switch so debug builds can look like release. Raw diff is computed only when the switch is on.
- **GitHub sign-in copies the code and opens the browser in one tap**; polling continues in the ViewModel until approve/deny/expire/cancel.

**Rejected.** A dev section supplied by `app/src/debug` through a slot (more plumbing for the same result as the constant guard). Validating the key with a real Messages call (costs tokens). Storing per-request usage history (a monthly total per model is all the screen needs). Showing tokens to all users (meaningless to non-developers).

## 2026-12-19: P5 Publish

**Decision.**
- **Test repo is the user's own private `koubicl/Nivali`** (user's choice, after being told it is private, real code, default branch `develop`, no CI, no branch protection on a free plan). The P5 test PR merges into its `develop`.
- **Bot reaches user repos with a classic PAT** (`repo` + `workflow`; user's choice). Fine-grained PATs can't reach a personal repo where the bot is only a collaborator, and can't list or accept its invitations (seen: 404 on Nivali, empty invitation list). Still dev-only (`dev_secrets`/Settings → Developer); B2 replaces it.
- **Private repos are allowed** for import and publishing once `shroud-bot` can see them (user's choice). Import accepts a pending invitation and looks again when GitHub answers 404.
- **Shroud adds `.github/workflows/ci.yml` when a repo has none** (user's choice): Android-only (`./gradlew assembleDebug`, JDK 21), `workflow_dispatch`, artifact `android-apk`, aggregator job `CI passed`. It is committed on the session branch ("Add build checks for Shroud") and arrives with the first PR. An existing `ci.yml` is never touched.
- **Creating is local-only:** `Project.repo` is nullable (null = "Only on this phone"); no remote until `GitRepository.connect`. `ProjectStatus`/"Not finished"/resume are gone; old `SettingUp` records load as phone-only. The create form lost the GitHub name field (the Gradle root name is derived from the app name).
- **Connecting a phone-only app requires an empty repo** (no branches), so nothing of the user's is overwritten; the first publish pushes the default branch, then the session branch.
- **Publish = Publisher in a process-wide scope** (`feature:publish`): access check (accept invitation, `permissions.push`) → add checks → fetch → nothing new / someone else changed → push → find or open PR (title = the single change or "Update <app> (n changes)", body credits the signed-in login) → poll `ci.yml` runs for the pushed sha (3 min to start) → squash-merge with the expected head (5 tries for GitHub's mergeability lag) → fetch + new session branch. Leaving the screen doesn't stop it; Publish again resumes (push no-op, PR found).
- **Diverged with the published branch → "close and reopen to combine"**, not an automatic merge: ARCHITECTURE forbids pushing a merge without preview, and Studio's P3 conflict flow runs on open.
- **Publish does not drive `PipelineState`** (`Pushing`/`Synced(build)` stay unused): it runs on its own screen with its own `PublishRun` state, and the coordinator stays the only writer of the Studio pipeline.
- **Create APK (CI)** dispatches `ci.yml` on the default branch (the published version), finds the run created after the dispatch (30 s clock skew), polls it and links the `android-apk` artifact on github.com (browser sign-in needed for downloads). Phone-only apps are told to publish first (P6 builds on the phone).

- **Generated `ci.yml` writes `local.properties` from an optional `LOCAL_PROPERTIES` Actions secret** (user's choice after Nivali's CI failed for missing chain config): generic for apps whose build needs config kept out of the repo. Nivali's secret holds the public Sepolia RPC, chainId 11155111 and a placeholder contract (user said the RPC is public).
- **Publish is reachable from Studio's problem card**: apps that can't run embedded (Nivali) can still publish, CI decides. The publisher refuses while `git.diff` shows unsaved edits, because committing the checks stages everything.
- **A PR merged on GitHub meanwhile counts as Published** (seen on Nivali PR #9).

**Rejected.** Fine-grained PAT per user repo (impossible for collaborator repos). Merging without CI when a repo has none (breaks "only compilable code gets published"). Publishing into a non-empty repo (would need unrelated-history merges). Auto-merging the published branch before pushing. Tying the publish job to the screen's ViewModel (CI takes minutes; leaving would cancel it).

## 2026-12-20: Who handles which credential (user rule)

**Decision.**
- **Users never enter, choose or manage Shroud's tokens.** The bot credential (and whether it is a classic PAT, fine-grained PAT or App token) is entirely ours: debug builds use the developer token entry, release builds get it from the B2 backend. No user-facing screen ever mentions a bot token.
- **The user's only GitHub step for Shroud is adding `shroud-bot` as a collaborator**: needed to import a private repo, and to publish to any repo (pushing and merging need write access). Importing a public repo needs nothing. Shroud asks for the collaborator step when it is needed (first publish, or a private import).
- **App secrets are the user's** (e.g. the `LOCAL_PROPERTIES` Actions secret for config kept out of the repo, signing keys, API keys of their app): unavoidable, set in their repo's settings.

**Rejected.** Fork-based PRs for public repos without collaborator access (the user would merge by hand and fork CI may wait for approval). A GitHub App install as the user step (different from the collaborator step the user wants; B2 may still use App-style tokens internally).

## 2026-12-20: P6 On-phone APK build

**Decision.**
- **Resources: prebuilt static aapt2 for Android** (user's choice): `lzhiyong/android-sdk-tools` 37.0.0 (Apache-2.0, built from AOSP), arm64-v8a + x86_64 only, downloaded at build time with pinned SHA-256 into jniLibs as `libaapt2.so` (the only executable location since W^X). Not committed to git.
- **Platform AAR resources are compiled on the host** (build-tools aapt2 → `.flata` per AAR in the toolchain) and only linked on the phone; the framework table ships as `android-res.jar`.
- **Signing: apksig 9.5.3** (user's choice) with a per-project RSA key in the Android Keystore, v2+v3 only; signing runs in the main process (keys never touch `:compiler`).
- **Platform dex: on the phone, cached** (user's choice): first build ~1 min on the emulator, Shroud's APK unchanged in size.
- **R and BuildConfig are written as class files with ASM** (shaded inside kotlinc), because there is no Java compiler on the phone.
- **The phone build uses the phone's saved state** (same checkout and cache as the preview), unlike the CI build of the published version. It installs right after building ("Build and install") and offers "Open app".
- **The APK build shares the `:compiler` process and thread** (`CompilerThread`) through its own `ApkBuildService`, so a preview compile and an APK build never run kotlinc concurrently.
- **Publish screen:** the phone build is the main APK action for every app; the CI build sits below as "Or let GitHub build it" for connected apps.
- Template PR shroud-labs/shroud-template-hello#10 squash-merged with `--admin` (user's choice).

**Rejected.** ARSCLib pure-Java resource compiler (reimplementation risk for AndroidX styleables/themes). Building aapt2 from AOSP in our CI (large extra task). Pre-dexing the platform into Shroud's assets (+15–25 MB APK). BouncyCastle for a self-made certificate (Keystore generates one). Merging separately dexed DEBUG outputs (duplicate synthetic classes).

## 2026-12-20: R1 Crash isolation

**Decision.**
- **Compiler out of memory is a compiler failure, not a code error.** kotlinc's own OOM report is rethrown; a heap that stays ≥ 90 % full for 10 s during a compile counts as OOM too (`MemoryWatchdog`). Both end as `CompileOutcome.Failed` ("Something went wrong", Fix + Go back), and the client restarts `:compiler` so the next compile has a clean heap.
- **While a new build compiles, the outgoing build's failures are ignored** (heartbeat paused, crash reports dropped, restored if the load ends early). Crashes of the new build while starting are still reported.
- **A superseded render reports the newer render's outcome** instead of timing out and killing the current process.
- **R1 fixtures run through the real Studio UI with a scripted agent** (offline, deterministic), not through the engines alone, so "Fix/Go back offered" is checked on screen.

**Rejected.** Raising the client's 3-min compile timeout handling only (users would wait minutes on GC thrash). Killing `:compiler` from the service itself right after the oneway reply (races the reply; the client kills it after receiving). Compose UI test rule / UiAutomator (new dependencies; `UiAutomation` accessibility is enough).

## 2026-12-20: R2 Offline queue

**Decision.**
- **WorkManager 2.12.0 + `koin-androidx-workmanager` 4.2.2** (user's choice): `PublishWorker` gets the `Publisher` by constructor injection (`workerOf`), `startKoin { workManagerFactory() }` in the main process only, WorkManager's default App Startup initializer removed in the manifest (`:compiler`/`:preview` never touch WorkManager).
- **What is queued is the whole publish, not just the push.** A publish that ends `Offline` or `GitHubBusy` (at any step) is enqueued as unique work per project (`KEEP`, network `CONNECTED`, exponential backoff 30 s). The worker runs the same `Publisher` flow, which resumes (push no-op, open PR found, checks awaited, squash-merge). Local commits made after queueing are included.
- **From the queue, `ChangeInProgress` is a retry too** (a change under review when the network returns shouldn't fail unseen). Started from the screen it is still a plain failure.
- **`PublishRun.Queued` is derived, not stored:** `run(id)` combines the in-memory runs with WorkManager's unfinished work (by tag `publish-project:<id>`); a running publish shows its steps, the final outcome shows once the work is finished. "Don't publish" cancels the work.
- **Studio offline:** `ConnectivityMonitor` in the ViewModel's `combine`; offline hides everything that needs the agent (Send disabled, mic hidden, Fix / Try again / Combine hidden) and shows one explanatory line. Keep it, Go back, Keep mine/theirs and running the app stay. `PipelineState.OfflineQueued` stays unused: publishing doesn't drive the Studio pipeline (P5 decision).

**Rejected.** In-process retry on `ConnectivityMonitor` only (lost on process death). A hand-written `WorkerFactory` (user preferred Koin's). Queueing only the push (the PR, CI wait and merge would still need the user to come back). A foreground worker (publish incl. CI fits the 10-min window; if stopped, the rescheduled worker joins the still-running job).

## 2026-12-20: R3 AI conflict resolution

**Decision.**
- **The agent gets both sides' intent, not just markers:** the Combine request lists "Changes made on this phone" and "Changes published by others" (non-merge commit subjects since the split, max 10 each, read before merging) plus the conflicted files. Rule: keep both; when a detail truly can't be both, keep this phone's and say so in the summary.
- **`finish` is refused while any text file still has a complete conflict-marker sequence** (`<<<<<<< ` … `=======` … `>>>>>>> `), so the user never reviews half-resolved code. Lone `=======` lines (Markdown) don't count.
- **The review of a combined version has a real "before" picture:** the user's version is run (or is already running) before the conflict card shows, and its snapshot is the "before" for every resolution's review.
- **Studio checks for published changes when it comes back from Publish** (`checkPublished`), so "someone else published" leads straight to the conflict card instead of needing Studio to be reopened. Publish's copy says to go back to the app.
- **A re-shown Studio re-renders the app on its new SurfaceView** (fresh preview process). Found during R3 verification: after Publish → back the app area stayed blank.

**Rejected.** Letting the agent see the full diff of each side (token cost; subjects plus the conflicted files were enough in both real runs). Auto-resolving trivial conflicts without review (rule: the user sees every result before it's saved). Polling for published changes while Studio is open (network and battery; coming back from Publish is the moment it matters). Reparenting the running preview's SurfaceControlViewHost onto the new surface instead of restarting it (more protocol, same visible result).

## 2026-12-20: R4 CI-red auto-fix loop

**Decision.**
- **The fix loop lives in Publisher, not Studio:** a red run during Publish goes straight to `CiFixer` (agent + commit), then push and wait again. The user doesn't have to come back to Studio, and the queued publish (WorkManager) gets it too.
- **Up to 2 fixes per publish** (user choice 2026-12-20): each try costs a full CI run and API tokens.
- **The agent gets an excerpt, not the raw log:** failed jobs except the "CI passed" aggregator, error lines (`e: `, `error:`, `What went wrong`, `FAILURE:`) first, then the end of the log. Timestamps, colours and `/home|Users/runner/work/<repo>/<repo>/` are stripped so paths match the repo's files. 7,500 characters fits the prompt's failure detail.
- **No fix while Studio has unsaved edits**, and cancelled runs aren't fixed. An agent run that changes nothing ends the loop (an outage or a missing secret isn't the code's fault).
- **The fix is its own commit on the session branch**, with the agent's commit message, so the PR shows what Shroud changed.

**Rejected.** Fixing from Studio as a `PipelineState` (the user would have to be in Studio while CI runs, minutes after leaving it). Giving the agent the full raw log (iOS logs run to hundreds of KB). Retrying until green (unbounded cost). Amending or force-pushing the broken commit (rule: never force-push).

## 2026-12-20: R5 Agent eval set

**Decision.**
- **40 cases, ~$25 budget** (user's choice 2026-12-20). Spent ≈ $7 (shakedown, 1 full run, 1 run cut short by the credit).
- **Evals run on the device through the app's Koin graph**, with the real `AnthropicCodeAgent` and the on-device compiler as validator: the same path users get, so the baseline includes the compiler's diagnostics and the agent's tool loop.
- **Fixed snapshots = pinned template commit + overlay files**, built once per run and copied per case. Each snapshot is checked to build (`broken`: to fail) before use. Bumping `templateRef` means re-baselining.
- **Grading is deterministic and loose:** completion, change/no change, final checkout compiles, a summary without developer jargon, and per-case regexes that any reasonable implementation passes. No LLM judge (cost, noise, and a second model to trust).
- **The runner never fails on a case**: it writes results after every case and stops only on account errors (no credit / rejected key), marking the run incomplete.
- **Baseline: 38/40 = 95 % on Opus 5.5 (effort high), template `6f8b107`**, $3.80 and 15 min per full run. Second run: 30/31 on the cases it reached, the one difference a grader bug (fixed). B1's gate: ≥ 95 % on the same set and `templateRef`.

**Rejected.** Host-side (JVM) eval with a desktop kotlinc (not the path users get, and validation differs). An LLM judge or screenshot comparison for grading (cost and flakiness; the render check stays a later idea). Running each case several times for a pass@k (doubles the cost; one rerun of the failures is enough to separate noise). Recording API responses for replay (the point is to measure the live model and prompt).

## 2026-12-20: B2 Bot credential backend: GitHub App on Cloudflare Workers

**Decision** (user's choices 2026-12-20, before any B2 code).
- **A GitHub App ("Shroud", owned by `shroud-labs`) replaces the `shroud-bot` classic PAT** for user repos. The backend mints **installation tokens scoped to one repo, 1 hour**, with only the permissions publish needs, and hands them to the device, which keeps pushing (JGit) and calling the REST API directly. The App's private key never leaves the backend. A 1-hour token for one repo the user can already write to is acceptable on the device. A long-lived, multi-repo bot credential is not.
- **User-visible change:** onboarding becomes "install the Shroud app on your repo" instead of "invite `shroud-bot` as a collaborator". Commits and PRs show as `shroud[bot]`. Invitation accept is no longer needed. ARCHITECTURE §5 and `topics/publish.md` are updated when B2 lands.
- **Hosting: Cloudflare Workers** (TypeScript, free tier, `*.workers.dev`, no custom domain). Secrets (App private key, App ID) live in Worker secrets, never in the repo.
- **Device auth: GitHub OAuth device flow** through the App's own user authorization (client ID is public and may ship in the APK; the client secret is not needed for device flow). The Worker resolves the user from their token and mints a token only if that user has write/admin on the repo **and** the App is installed on it. No Shroud accounts.
- **Accounts:** the user creates the Cloudflare account and the GitHub App from a checklist; IDs and the private key are entered at deploy time (`wrangler secret put`), never committed. Budget: free tier.
- Dev builds keep the `dev_secrets` token path for local testing.

**Rejected.** Keeping the classic PAT on the backend behind a git smart-HTTP + REST proxy (more backend code, every push through our server, PAT gives access to every repo that invited the bot). Shipping both (two onboarding paths to maintain). Cloud Run / Fly.io (billing setup or a server to maintain for a small stateless service). A per-install device key on top of OAuth (later, if abuse appears). No device auth (anyone with the APK could get tokens for any repo the App is on).
- **Amendment (2026-12-20, during B2):** sign-in stays on the existing OAuth App (`Ov23liqMYbLr7wxUJz79`, device flow) instead of the GitHub App's own user authorization. OAuth App tokens don't expire; GitHub App user tokens expire after 8 h and need refresh-token handling. The Worker only needs `GET /user`, which either token answers. Commits and PRs are by `shroud-app[bot]`. The token endpoint checks the user's role with a read-only, immediately revoked installation token, so users without write access never cause a writable token to be minted.

## 2026-12-20: B3 Release distribution and in-app update

**Decision** (user's choices 2026-12-20).
- **Claude generated the release keystore** (PKCS12, RSA 4096, alias `shroud`, valid until 2054) at `~/.config/shroud/release.keystore`, with its passwords in `~/.config/shroud/release-keystore.env` (0600, never printed). It exists only there, in the user's offline backup and as Actions secrets `SHROUD_KEYSTORE_BASE64`, `SHROUD_KEYSTORE_PASSWORD`, `SHROUD_KEY_ALIAS`, `SHROUD_KEY_PASSWORD`. The repo variable `SHROUD_CERT_SHA256` (`e5930d24…fb49`) lets the workflow refuse an APK signed with any other key. Losing the key means no user can update in place.
- **Release = a `vX.Y.Z` tag on a commit of `main`.** The workflow derives `versionName`/`versionCode` from the tag (`X*1_000_000 + Y*1_000 + Z`), builds `:app:assembleRelease` with the key from env vars, verifies the v2 signature and certificate, keeps the R8 mapping as a 90-day artifact, and runs `gh release create --notes-from-tag --verify-tag`. The annotated tag message is the release notes users see.
- **Update check: GitHub API, anonymous, with in-app install.** `releases/latest` runs on start (release builds, once per process) and from Settings. Newer → banner on Projects (opens Settings) and an "Update now" card in Settings. The APK is downloaded to the cache, checked against the asset's size and `digest` (SHA-256), and installed with the existing `AppInstaller` (PackageInstaller). Only `browser_download_url`s under `github.com/shroud-labs/Shroud/releases/download/` are accepted, and no token is ever sent (repo is public; the download redirects to another host).
- **Debug builds skip the start check** (different key, so they can't update in place). A manual check still works there and ends in "can't update itself, open the download page".
- **Lives in `engine:apk` (`ShroudUpdater`) + `engine:github` (`ShroudReleases`)**: process-wide state shared by Projects and Settings, and a download survives leaving Settings.

**Rejected.** Checking at most once a day with a persisted timestamp (it would need the found release persisted too, or the banner would disappear on the next launch. One anonymous call per cold start is far below the 60 requests/hour limit). Proxying through the Worker (extra backend deploy for no gain while the repo is public). Opening the browser to download (non-developers would have to find the file and allow installs by hand). Third-party release actions (supply chain risk in a job that holds the signing key; `gh` is preinstalled). Version from a committed file (a tag alone can't drift from the build).

## 2026-12-20: B1 LLM proxy dropped

**Decision** (user's choice 2026-12-20). B1 (LLM proxy backend + `BackendCodeAgent`) is not built. Users keep entering their own Anthropic key in Settings; `AnthropicCodeAgent` calling the API directly stays the only path. Q5 (per-user budget/pricing) is parked with it. Phase 7 closes with B2 and B3.

**Rejected.** Building the proxy now (needs hosting, per-user auth and a paid budget decision that the user doesn't want yet). Deferring it as an open TODO in phase 7 (would keep the phase open with nothing actionable).

## 2026-12-20: Phase 8 scope

**Decision** (user's choices 2026-12-20). Phase 8 "Agent quality + hardening" covers every candidate from the phase 7 summary plus a new requirement:
- **Project rules first, always.** The agent follows the wrapped repo's own conventions (`CLAUDE.md`, `AGENTS.md`, `.claude/skills/*/SKILL.md`) and reuses its design system (theme, colors, typography, shared components) whenever one exists. Where the repo has no rules, it falls back to Shroud's default app patterns (Contract + sealed UiState + UiEvent + ViewModel, one `combine` + `stateIn`, Koin, Nav3), which also ship in the template as a skill. It never hardcodes colors when a theme exists. It writes code like an expert Android/Compose engineer. (A2)
- **On-phone storage: DataStore Preferences KMP** (A3). kotlinx-datetime is already in the catalog; the agent declined dates only because it isn't told which libraries exist.
- Also in scope: `shroud.yaml` v2 (A1), backend CI + deploy on tag + rate limiting (H1), Studio refresh / APK watchdog / update retry (H2).

**Rejected.** multiplatform-settings (third party; DataStore is Google's own and Flow-based). Room (needs KSP, which can't run on the phone). Shipping both storage libraries (two ways to do the same thing confuse the agent).

## 2026-12-20: shroud.yaml v2 (A1)

**Decision.** `shroud.yaml` version 2 has one optional top-level `entry:`: a section with `file` (repo-relative) + `function` (simple name), or a single fully qualified name (the form `EntryFinder` already read since C3). `subset` and `preview` are gone; v1 files are still read and those keys ignored. The file itself is optional: a repo without it gets `ShroudConfig.Default` and the entry comes from `setContent { … }`. `CheckoutValidator` (template bootstrap + the agent's `validate`) now checks the entry through `EntryFinder` instead of the old `*Content.kt` preview rules. The template moved to v2 (`entry` → `App.kt`/`App`) and its `CLAUDE.md` describes on-device compilation instead of the interpreter subset (template PR #11).

**Why.** The interpreter is gone (C4); its subset text made the agent decline `Switch` and `CircularProgressIndicator` (both R5 eval failures), and requiring `shroud.yaml` made the agent refuse every imported repo without one (JetBrains' template got "check your internet"). `file` + `function` lets the validator point at the exact file and survives package renames by the template customizer; the qualified-name form keeps C3-era files working.

**Rejected.** Making v2 mandatory (imported repos rarely have the file). Keeping `preview.entry` as an alias (it named an interpreter preview function, not the app's entry). Validating the entry only at import (the agent could rename `App()` and break the preview silently).

## 2026-12-20: Project conventions + design system in the agent context (A2)

**Decision.** The cached project block carries the repo's own rules (root and module `CLAUDE.md`/`AGENTS.md`, `.claude/skills/*/SKILL.md`), a scan of its design system, and, only when the repo has no rules at all, Shroud's default app patterns (bundled in engine:agent, identical to the template's new `.claude/skills/app-architecture/SKILL.md`). `AgentPrompt.ROLE` states the precedence: project rules > patterns of the existing code > Shroud's default patterns > generic Compose, and asks for expert Compose code (theme tokens and shared components, hoisting, `modifier` first optional parameter, accessibility). Budgets: 48k chars for rules + skills (16k per file; skills over budget as their description only), 20k for the design system (small files whole without imports, large ones as an outline). Reading goes through `SecretRedactor` (engine:git's bundled secret rules): forbidden files are skipped, secret-looking lines hidden.

**Why.** The user's rule "project rules first, always" (Phase 8 scope). Put in the cached system block, the rules cost cache reads only after the first turn; a description-only fallback keeps repos with many vendored skills (Shroud itself: ~67k chars) within budget while still telling the agent the skill exists. "Existing code's patterns" sits above the defaults so an imported repo with its own style and no written rules isn't pushed towards Contract/UiState.

**Rejected.** A `read_project_rules` tool (the agent would have to remember to call it; rules must be there from the first token). Sending whole design-system files regardless of size (one big `Color.kt` can eat the budget). Injecting the default patterns into every project (they'd fight a repo's own skill: `own-rules-new-screen` checks that the project's skill wins). A second copy of the secret rules in engine:agent (one bundled file, one parser).

## 2026-12-20: Platform catalog: DataStore + library awareness (A3)

**Decision.** DataStore Preferences 1.3.0 (`androidx.datastore:datastore-preferences` + `datastore-preferences-core`, KMP) joins `gradle/platform.versions.toml` and the template catalog; Shroud's own DataStore moved 1.1.7 → 1.3.0 so both resolve to one version. `platform.json` gains a `catalog` list (accessor alias + `group:module:version` as the catalog declares it), read by `PlatformManifest.catalog`. The agent's project block gets `<platform_libraries>`: every entry as `libs.<accessor>: coordinate`, plus short usage notes for dates (`clock.todayIn(TimeZone.currentSystemDefault())`) and DataStore (one instance per file, `createWithPath`, path via expect/actual with `filesDir` / NSDocumentDirectory). ROLE: the agent may add any platform library, never another one. Template rule 6 (PR #13) says the same.

**Why.** The agent declined "today's date" and "remember the count" because the template said "never add a dependency" and nothing said which libraries the phone has. Generated from the build, the list can't drift from what actually ships; the notes cover the two APIs people ask for in plain words where the model's default (java.time, SharedPreferences, `Context` in commonMain) wouldn't build for iOS or wouldn't fit KMP.

**Rejected.** Exposing the list through `read_api_spec` or a new tool (the agent has to know to ask; the block is cached anyway, ~2k chars). Listing the whole ~265-module closure (noise; apps declare the catalog entries). Keeping Shroud's own DataStore at 1.1.7 (conflict resolution would ship 1.3.0 anyway; the catalog should say what ships).

## 2026-12-20: Android import (I1–I4)

**Decision** (user's choices 2026-12-20). Every Android app becomes importable, not only KMP/CMP ones. At import the user chooses the output: **keep it Android-only** or **convert it to Compose Multiplatform** (Android + iPhone). Jetpack Compose apps are the default case; XML/View apps are supported too, but the import screen warns that they cost more (every screen is rewritten in Compose) and shows an estimate. A conversion happens **once, at import**, as one PR, and runs on **GitHub Actions** (real Gradle, KSP and the Android SDK available, iOS build on macOS) rather than on the phone. Android-only Compose apps run in the preview directly (I2). The work is inserted into phase 8 now, after A3 and before H1/H2.

**Why.** The user wants Shroud to work on apps people already have. A real Gradle build is the only reliable check for a whole-project conversion; the on-device compiler can't run KSP/kapt or build iOS. One conversion PR keeps `main` compilable and gives a single place to review and undo.

**Rejected.** Gradual migration screen by screen (no iPhone app until done, two styles in one codebase for a long time). Generating a new repo next to the original (the user loses history and the original stays the "real" app). Running the conversion on the phone (long, costly, no KSP, no iOS check).

**Open:** Q10 (conversion runner), Q11 (Hilt/Room/KSP and Java sources), Q12 (Android `res/` scope in the preview) in `docs/OPEN_QUESTIONS.md`.


# Compiled preview (dev flavor)

Created by S4 (2026-12-19). Spike code: `spikes/s4/` (throwaway, run `gradle :app:installDebug` from that folder).

## Verdict

**GO, with one design change:** the compiled preview runs in a separate **non-isolated** `:preview` process, not an `android:isolatedProcess` service. An isolated process can't create Views (details below).

Pipeline that works on the emulator (`Pixel_10_Pro`, API 37, arm64), debug and R8 release:

```
Kotlin source -> K2JVMCompiler (kotlin-compiler-embeddable 2.4.21 + Compose plugin) -> .class
  -> D8 (com.android.tools:r8 9.6.3, minApi 30) -> classes.dex bytes
  -> binder -> :preview process -> InMemoryDexClassLoader (parent = app class loader)
  -> reflection call Preview(Composer, int) inside a ComposeView
  -> SurfaceControlViewHost -> SurfacePackage -> host SurfaceView.setChildSurfacePackage
```

## Measurements (emulator, not a phone)

| | Debug APK | R8 release APK |
|---|---|---|
| kotlinc cold (first compile in process) | 2.0 s | 0.88 s |
| kotlinc warm | 1.4 s | not measured |
| kotlinc with a type error | 0.85 s, `Preview.kt:24:21: error: return type mismatch…` | |
| D8 | 0.24–0.39 s | 0.12 s |
| Render in preview process | 13–56 ms | 12 ms |
| Host PSS during compile | ~180 MB | ~115 MB |
| APK size | 165 MB | 124 MB (dex 74 MB, assets 103 MB uncompressed) |

Sample: 24-line composable with `remember`/`mutableStateOf`, `Column`/`Row`, two `Button`s, `Spacer`, and a `Canvas` (outside the interpreter subset). Output: 2 classes, 18.8 KB dex. Asset extraction (102 MB, once per install) takes ~0.35 s.

## What was verified

- The counter button in the compiled code works through the embedded surface; one tap adds 1.
- A throwing `onClick` kills only `:preview`. The host pid is unchanged, the per-process uncaught-exception handler delivers the stack trace (with `Preview.kt:19`) over a oneway binder callback before the process dies, `linkToDeath` fires, the host shows a card. Android restarts the bound service; "Reload" re-renders the last good dex in the new process.
- Same behaviour in the R8 release build.

## Gotchas

1. **`isolatedProcess` can't host UI.** `View.<init>` → `ViewConfiguration.get` → `IWindowManager.hasNavigationBar` NPE: isolated processes get no window manager service. So no ComposeView, no SurfaceControlViewHost. InMemoryDexClassLoader itself works there.
   - Consequence: preview code runs with **Shroud's UID**. It can read Shroud's private files and use its Keystore keys. Acceptable only for the sideloaded dev flavor, where the user is the developer. B3 must keep tokens out of the `:preview` process's reach as far as possible, or use a second "preview host" APK with its own UID (see follow-ups).
2. **Read-only dex:** no dex files at all. Bytes go over binder into `InMemoryDexClassLoader` (API 26+), so the Android 14 "writable dex" rule never applies.
3. **Missing JDK APIs on ART** (static scan: ~140 classes; most are javac/Swing paths that a `.kt`-only compile never hits). Needed for a compile:
   - `java.lang.management.*` + `javax.management.*`: `PerformanceManager` calls `ManagementFactory.getThreadMXBean()` unconditionally. Fixed with small Java stubs in the app (ART lets an app define `java.lang.management` classes because the boot class path doesn't have them).
   - `javax.xml.stream.*`: IntelliJ core reads `META-INF/extensions/*.xml` with StAX. Fixed by adding `javax.xml.stream:stax-api:1.0-2`.
   - `gnu.trove.TObjectHashingStrategy`: `FileUtil.<clinit>` probes it with `Class.forName` and casts `null`. HotSpot doesn't resolve `checkcast` on null; ART does and throws `NoClassDefFoundError`. Fixed with a one-interface stub.
4. **`-kotlin-home <dir>` is required.** Without it the CLI looks for its own jar on disk (`PathUtil.getResourcePathForClass`) and fails inside an APK.
5. **Compose plugin loading:** `-Xplugin=<jar on disk>` works. The compiler's ServiceLoader reads `META-INF/services` from the jar file, and the `URLClassLoader` it creates delegates to the app class loader, where the plugin classes already are (they're dexed into the APK). The jar is shipped as an asset only for its service file.
6. **Compile classpath:** `-no-jdk -no-stdlib -no-reflect` with `android.jar` (provides `java.*`) + AAR `classes.jar`s + `kotlin-stdlib.jar` as files. A Gradle task copies the `debugCompileClasspath` artifacts with `artifactType=android-classes-jar` (filtered to `androidx.*`, `org.jetbrains.kotlinx`, kotlin-stdlib) into generated assets. Compile-time jars must be the exact versions the app runs, because compiled code links against the app's Compose at runtime.
7. **Packaging:** the compiler needs its java resources (`META-INF/extensions/*.xml`, `kotlin/**/*.kotlin_builtins`). `pickFirsts += "**/*"` kept them in. R8 needs blanket keeps for `org.jetbrains.kotlin.**`, `com.android.tools.r8.**`, `kotlin(x).**` and **all of `androidx.**`** (preview code calls Compose by name).
8. **Input to the embedded surface** needs `SurfaceView.setZOrderOnTop(true)`. With the default Z order, taps went to the host window and the preview ignored them.
9. kotlinc runs on a thread with a 64 MB stack. The CLI prints `warning: your JDK doesn't seem to support mapped buffer unmapping…` (harmless; filter it out).
10. minSdk 30 for the dev flavor (`SurfaceControlViewHost`, `SurfaceView.hostToken`).

## Follow-ups (B3)

- Run kotlinc + D8 in their own `:compiler` process: an OOM or compiler crash must not take Shroud down (the spike ran them in the host).
- Decide the trust boundary: keep `:preview` (same UID) or move it into a separate companion "preview host" APK with its own UID and no permissions.
- Hang watchdog: heartbeat from `:preview`, kill and report on timeout (render currently waits up to 10 s on a latch).
- Shrink assets: strip `android.jar` (43 MB) to the classes Compose signatures need, or use a stub jar; drop unused AndroidX jars.
- Multi-file compile of the wrapped app's `composeApp` sources + `expect/actual` (the spike compiled one file). KMP `commonMain` + `androidMain` source sets need `-Xmulti-platform` and the right source roots.
- Map kotlinc diagnostics (`file:line:col: error: …`) into the agent's `validate` tool for the dev flavor.
- Physical device timings (none connected yet).

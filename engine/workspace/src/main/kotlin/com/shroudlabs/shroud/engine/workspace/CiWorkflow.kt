package com.shroudlabs.shroud.engine.workspace

import java.io.File

/**
 * The build check Shroud adds to a connected repo that has no `ci.yml`, so a pull request only
 * merges when the app builds and Create APK has an artifact to link. Android only: macOS runners
 * cost private repos ten times the minutes. An optional `LOCAL_PROPERTIES` secret becomes
 * `local.properties`, for apps whose build needs config kept out of the repo. Names match the template's CI: the workflow file
 * `ci.yml`, the aggregator job "CI passed" and the artifact "android-apk".
 */
internal object CiWorkflow {
    const val PATH = ".github/workflows/ci.yml"

    /** Writes [PATH] unless it exists; returns whether it was written. */
    fun addIfMissing(checkout: File): Boolean {
        val file = File(checkout, PATH)
        if (file.exists()) return false
        file.parentFile?.mkdirs()
        file.writeText(CONTENT)
        return true
    }

    val CONTENT = """
        |name: CI
        |
        |# Added by Shroud. Pull requests from Shroud merge only when "CI passed" is green,
        |# and Shroud's "Create APK" downloads the android-apk artifact of a manual run.
        |
        |on:
        |  push:
        |    branches: [main, master, develop]
        |  pull_request:
        |  workflow_dispatch:
        |
        |permissions:
        |  contents: read
        |
        |concurrency:
        |  group: ci-${'$'}{{ github.ref }}
        |  cancel-in-progress: true
        |
        |jobs:
        |  android:
        |    name: Android
        |    runs-on: ubuntu-latest
        |    timeout-minutes: 45
        |    steps:
        |      - uses: actions/checkout@v7
        |
        |      - uses: actions/setup-java@v6
        |        with:
        |          distribution: temurin
        |          java-version: 21
        |
        |      - uses: gradle/actions/setup-gradle@v6
        |
        |      # Config that stays out of the repo (API URLs, keys): put the whole local.properties
        |      # into an Actions secret named LOCAL_PROPERTIES.
        |      - name: Write local.properties from the LOCAL_PROPERTIES secret
        |        env:
        |          LOCAL_PROPERTIES: ${'$'}{{ secrets.LOCAL_PROPERTIES }}
        |        run: |
        |          if [ -n "${'$'}LOCAL_PROPERTIES" ]; then printf '%s\n' "${'$'}LOCAL_PROPERTIES" > local.properties; fi
        |
        |      - name: Build debug APK
        |        run: ./gradlew assembleDebug --stacktrace
        |
        |      - name: Upload APK
        |        uses: actions/upload-artifact@v7
        |        with:
        |          name: android-apk
        |          path: '**/build/outputs/apk/debug/*.apk'
        |          if-no-files-found: error
        |          retention-days: 14
        |
        |  ci-passed:
        |    name: CI passed
        |    if: always()
        |    needs: [android]
        |    runs-on: ubuntu-latest
        |    steps:
        |      - name: Check all jobs succeeded
        |        run: test "${'$'}{{ needs.android.result }}" = "success"
        |
    """.trimMargin()
}

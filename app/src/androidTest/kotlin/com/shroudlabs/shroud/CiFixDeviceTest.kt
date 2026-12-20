package com.shroudlabs.shroud

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.shroudlabs.shroud.core.data.ProjectRepository
import com.shroudlabs.shroud.core.data.ProjectStorage
import com.shroudlabs.shroud.core.domain.CommitResult
import com.shroudlabs.shroud.core.domain.FetchResult
import com.shroudlabs.shroud.core.domain.GitRepository
import com.shroudlabs.shroud.core.domain.SESSION_SLUG
import com.shroudlabs.shroud.feature.publish.PublishRun
import com.shroudlabs.shroud.feature.publish.PublishStep
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/**
 * R4 acceptance against real GitHub: commits a change that compiles for Android (the phone's
 * compiler) but breaks the iOS build, publishes it, and expects Shroud to read the red CI log, let
 * the agent fix it, push the fix and merge once CI is green. Writes to `shroud-labs/shroud-p1-demo`
 * and calls the Anthropic API, so it runs only when that project is on the device with the bot
 * token and API key saved, and only by name: `-e class com.shroudlabs.shroud.CiFixDeviceTest`.
 */
@RunWith(AndroidJUnit4::class)
class CiFixDeviceTest {
    private val koin = GlobalContext.get()
    private val projects = koin.get<ProjectRepository>()
    private val storage = koin.get<ProjectStorage>()
    private val git = koin.get<GitRepository>()
    private val publisher = koin.get<com.shroudlabs.shroud.feature.publish.Publisher>()

    @Test
    fun aBrokenIosBuildIsFixedAndPublished() = runBlocking<Unit> {
        val project = projects.projects.first().firstOrNull { it.repo?.fullName == REPO }
        assumeTrue("$REPO is not on this device", project != null)
        project!!
        assertTrue(git.diff(project.id, 1).isEmpty(), "the project has unsaved edits")
        // Start from the published version, like Studio does after a publish.
        assertIs<FetchResult.Fetched>(git.fetch(project.id))
        git.startSession(project.id, SESSION_SLUG)

        val file = File(storage.checkoutDir(project.id), IOS_FILE)
        val original = file.readText()
        assertTrue(BROKEN_FROM in original, "unexpected $IOS_FILE:\n$original")
        file.writeText(original.replace(BROKEN_FROM, BROKEN_TO))
        assertIs<CommitResult.Committed>(git.commit(project.id, "Show the app's name as the title on iPhone"))

        publisher.clear(project.id)
        publisher.publish(project.id)
        val steps = mutableListOf<PublishStep>()
        val result = withTimeout(40.minutes) {
            publisher.run(project.id)
                .onEach { run ->
                    Log.i(TAG, "publish: $run")
                    if (run is PublishRun.Working && steps.lastOrNull() != run.step) steps += run.step
                }
                .first { it is PublishRun.Published || it is PublishRun.Failed }
        }
        Log.i(TAG, "steps: $steps")
        assertIs<PublishRun.Published>(result, "publish ended with $result")
        assertTrue(PublishStep.FixingChecks in steps, "CI was never red: $steps")
        assertEquals(1, steps.count { it == PublishStep.FixingChecks }, "needed more than one fix: $steps")
        val history = git.history(project.id, 5).map { it.subject }
        Log.i(TAG, "history: $history")
    }

    private companion object {
        const val TAG = "CiFixDeviceTest"
        const val REPO = "shroud-labs/shroud-p1-demo"
        const val IOS_FILE = "composeApp/src/iosMain/kotlin/com/shroudlabs/hello/MainViewController.kt"

        // `App` takes no parameters; only the iOS compile in CI sees this file.
        const val BROKEN_FROM = "ComposeUIViewController { App() }"
        const val BROKEN_TO = "ComposeUIViewController { App(title = \"Hello\") }"
    }
}

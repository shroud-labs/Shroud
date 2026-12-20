package com.shroudlabs.shroud

import android.content.res.AssetManager
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.shroudlabs.shroud.core.data.AppSettings
import com.shroudlabs.shroud.core.data.ProjectStorage
import com.shroudlabs.shroud.core.data.Secret
import com.shroudlabs.shroud.core.data.SecretStore
import com.shroudlabs.shroud.core.data.UsageRepository
import com.shroudlabs.shroud.core.domain.AgentEvent
import com.shroudlabs.shroud.core.domain.ChangeRequest
import com.shroudlabs.shroud.core.domain.ChangeRequestId
import com.shroudlabs.shroud.core.domain.CodeAgent
import com.shroudlabs.shroud.core.domain.CodeValidator
import com.shroudlabs.shroud.core.domain.Diagnostic
import com.shroudlabs.shroud.core.domain.FailureReason
import com.shroudlabs.shroud.core.domain.InputMode
import com.shroudlabs.shroud.core.domain.NodeId
import com.shroudlabs.shroud.core.domain.NodeSelection
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.core.domain.Severity
import com.shroudlabs.shroud.core.domain.hasErrors
import com.shroudlabs.shroud.engine.workspace.BootstrapResult
import com.shroudlabs.shroud.engine.workspace.NewProjectSpec
import com.shroudlabs.shroud.engine.workspace.TemplateSpec
import com.shroudlabs.shroud.engine.workspace.Workspace
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/**
 * R5 agent eval: runs the real agent (real API, on-device compiler) on the recorded requests in
 * `assets/agent-evals/cases.json`, each on a fresh copy of a fixed snapshot (the template at a pinned
 * commit plus overlay files), and grades the result. It never fails on a case: it writes
 * `files/agent-evals/results.json` in the app's private storage after every case, which
 * `scripts/agent-eval.sh` pulls and reports. It fails only when the eval itself can't run (no key,
 * a snapshot that doesn't build as expected).
 *
 * The key is piped into `files/anthropic_key` and deleted when read, as in [AgentScenarioTest].
 * `-e evalCases id1,id2` runs only those cases; `-e evalTags fix,style` only cases with one of the tags.
 * Real API calls cost money (about $0.10–0.40 per case on Opus): run it only by name.
 */
@RunWith(AndroidJUnit4::class)
class AgentEvalTest {
    private val koin = GlobalContext.get()
    private val storage = koin.get<ProjectStorage>()
    private val secrets = koin.get<SecretStore>()
    private val validator = koin.get<CodeValidator>()
    private val usage = koin.get<UsageRepository>()
    private val settings = koin.get<AppSettings>()
    private val testAssets: AssetManager = InstrumentationRegistry.getInstrumentation().context.assets
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val arguments = InstrumentationRegistry.getArguments()

    @Test
    fun runEvalSet() = runBlocking<Unit> {
        val key = File(context.filesDir, "anthropic_key").takeIf { it.exists() }?.let { file ->
            file.readText().trim().also { file.delete() }
        }
        assumeTrue("No Anthropic key provided", !key.isNullOrBlank())
        val set = JSONObject(testAssets.open("$ROOT/cases.json").bufferedReader().use { it.readText() })
        val templateRef = set.getString("templateRef")
        val cases = selectCases(set.getJSONArray("cases"))
        assertTrue(cases.isNotEmpty(), "No case matches evalCases/evalTags")

        val previousKey = secrets.get(Secret.AnthropicApiKey)
        secrets.put(Secret.AnthropicApiKey, key!!)
        val model = settings.currentModel()
        val output = File(context.filesDir, "$ROOT/results.json").apply { parentFile?.mkdirs() }
        val results = JSONArray()
        val run = JSONObject()
            .put("templateRef", templateRef)
            .put("model", model.apiId)
            .put("startedAt", Clock.System.now().toString())
            .put("results", results)
        try {
            val snapshots = mutableMapOf<String, Snapshot>()
            for (case in cases) {
                val snapshot = snapshots.getOrPut(case.getString("snapshot")) {
                    prepareSnapshot(case.getString("snapshot"), templateRef)
                }
                val result = runCase(case, snapshot)
                // No credit or a rejected key says nothing about the agent: stop instead of failing every later case.
                val accountProblem = result.optString("accountProblem")
                if (accountProblem.isNotEmpty()) {
                    run.put("aborted", "Stopped at ${case.getString("id")}: $accountProblem")
                    Log.w(TAG, "eval stopped at ${case.getString("id")}: $accountProblem")
                    break
                }
                results.put(result)
                output.writeText(run.toString(2))
            }
            run.put("finishedAt", Clock.System.now().toString())
            output.writeText(run.toString(2))
            snapshots.values.forEach { storage.delete(it.id) }
        } finally {
            previousKey?.let { secrets.put(Secret.AnthropicApiKey, it) } ?: secrets.remove(Secret.AnthropicApiKey)
            storage.delete(CASE_ID)
        }
        val passed = (0 until results.length()).count { results.getJSONObject(it).getBoolean("passed") }
        Log.i(TAG, "pass rate $passed/${results.length()}, results in ${output.path}")
    }

    private fun selectCases(all: JSONArray): List<JSONObject> {
        val ids = arguments.getString("evalCases")?.split(',')?.map { it.trim() }?.toSet()
        val tags = arguments.getString("evalTags")?.split(',')?.map { it.trim() }?.toSet()
        return (0 until all.length()).map { all.getJSONObject(it) }.filter { case ->
            val caseTags = case.optJSONArray("tags")?.let { array -> (0 until array.length()).map { array.getString(it) } }.orEmpty()
            (ids == null || case.getString("id") in ids) && (tags == null || caseTags.any { it in tags })
        }
    }

    /** Builds the snapshot once: template at [templateRef] + overlay, checked to build (or to fail, for "broken"). */
    private suspend fun prepareSnapshot(name: String, templateRef: String): Snapshot {
        val id = ProjectId("eval-snapshot-$name")
        storage.delete(id)
        val template = TemplateSpec.HelloWorld.copy(ref = templateRef)
        val workspace = Workspace(storage, template, Dispatchers.IO)
        val created = assertIs<BootstrapResult.Created>(workspace.createFromTemplate(id, SPEC))
        assertEquals(templateRef, created.templateCommit, "template archive is not the pinned commit")
        val checkout = storage.checkoutDir(id)
        val packageDir = File(checkout, "$SOURCES/${SPEC.packageName.replace('.', '/')}")
        if (name != BASE_SNAPSHOT) applyOverlay("$ROOT/snapshots/$name", checkout, packageDir, template.packageName)
        val diagnostics = validator.validate(id)
        if (name == BROKEN_SNAPSHOT) {
            assertTrue(diagnostics.hasErrors, "snapshot $name should not compile")
        } else {
            assertTrue(!diagnostics.hasErrors, "snapshot $name doesn't compile: $diagnostics")
        }
        Log.i(TAG, "snapshot $name ready (${diagnostics.size} diagnostics)")
        return Snapshot(name, id, checkout, packageDir.relativeTo(checkout).path, diagnostics)
    }

    /**
     * Overlay files are relative to the package directory, except `repo/` (relative to the checkout root;
     * a `dot-` prefix stands for `.`, which asset packaging drops) and `delete.txt` (repo paths to delete).
     */
    private fun applyOverlay(path: String, checkout: File, packageDir: File, templatePackage: String) {
        testAssets.list(path).orEmpty().forEach { child ->
            when (child) {
                REPO_OVERLAY -> copyOverlay("$path/$child", checkout, templatePackage)
                DELETE_LIST -> readAsset("$path/$child").lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { repoPath ->
                    assertTrue(File(checkout, repoPath).delete(), "snapshot overlay deletes $repoPath, which doesn't exist")
                }
                else -> copyOverlay("$path/$child", File(packageDir, child), templatePackage)
            }
        }
    }

    private fun copyOverlay(path: String, to: File, templatePackage: String) {
        val children = testAssets.list(path).orEmpty()
        if (children.isEmpty()) {
            to.parentFile?.mkdirs()
            to.writeText(readAsset(path).replace(templatePackage, SPEC.packageName))
        } else {
            children.forEach { copyOverlay("$path/$it", File(to, it.replaceFirst(Regex("^dot-"), ".")), templatePackage) }
        }
    }

    private fun readAsset(path: String): String = testAssets.open(path).bufferedReader().use { it.readText() }

    private suspend fun runCase(case: JSONObject, snapshot: Snapshot): JSONObject {
        val caseId = case.getString("id")
        val result = JSONObject().put("id", caseId).put("snapshot", snapshot.name)
            .put("tags", case.optJSONArray("tags") ?: JSONArray())
        storage.delete(CASE_ID)
        snapshot.checkout.copyRecursively(storage.checkoutDir(CASE_ID))
        val request = ChangeRequest(
            id = ChangeRequestId("eval-$caseId"),
            projectId = CASE_ID,
            instruction = case.getString("instruction"),
            inputMode = if (case.optBoolean("voice")) InputMode.Voice else InputMode.Typed,
            selection = case.optString("selection").takeIf { it.isNotEmpty() }?.let { NodeSelection(NodeId(it), null) },
            requestedAt = Clock.System.now(),
        )
        val previousFailure = case.optJSONObject("previousFailure")?.let { failure ->
            when (failure.getString("type")) {
                "validation" -> FailureReason.ValidationFailed(snapshot.diagnostics)
                "crash" -> FailureReason.PreviewCrashed(failure.getString("detail").replace("__PKG__", SPEC.packageName))
                else -> error("unknown previousFailure type in $caseId")
            }
        }
        val costBefore = usage.thisMonth().first().estimatedCostUsd
        val started = System.currentTimeMillis()
        val failures = mutableListOf<String>()
        val events = try {
            withTimeout(CASE_TIMEOUT) {
                koin.get<CodeAgent>().run(request, previousFailure).onEach { Log.d(TAG, "[$caseId] $it") }.toList()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failures += "agent threw ${e.javaClass.simpleName}: ${e.message?.take(300)}"
            emptyList()
        }
        result.put("seconds", (System.currentTimeMillis() - started) / 1000)
        result.put("costUsd", usage.thisMonth().first().estimatedCostUsd - costBefore)
        result.put("fixAttempts", events.count { it is AgentEvent.FixAttempt })
        result.put("validations", events.count { it is AgentEvent.Validated })

        val completed = events.lastOrNull() as? AgentEvent.Completed
        when (val last = events.lastOrNull()) {
            is AgentEvent.Completed -> Unit
            is AgentEvent.Failed -> {
                failures += "agent failed: ${last.reason.toString().take(500)}"
                accountProblem(last.reason)?.let { result.put("accountProblem", it) }
            }
            null -> if (failures.isEmpty()) failures += "agent emitted nothing"
            else -> failures += "agent ended with $last"
        }
        if (completed != null) {
            val changeSet = completed.changeSet
            val changed = changeSet.files.map { it.path }
            result.put("summary", changeSet.summary).put("commitMessage", changeSet.commitMessage)
                .put("changedFiles", JSONArray(changed))
                .put("tokens", changeSet.usage?.totalTokens ?: 0)
            failures += grade(case, snapshot, changed, changeSet.summary)
            result.put("changedContent", changedContent(changed))
        }
        result.put("passed", failures.isEmpty()).put("failures", JSONArray(failures))
        Log.i(TAG, "[$caseId] ${if (failures.isEmpty()) "PASS" else "FAIL $failures"} (${result.getLong("seconds")} s, $${"%.2f".format(result.getDouble("costUsd"))})")
        return result
    }

    /** Universal checks first, then the case's own. Returns the failed checks as readable lines. */
    private suspend fun grade(case: JSONObject, snapshot: Snapshot, changed: List<String>, summary: String): List<String> {
        val failures = mutableListOf<String>()
        val checkout = storage.checkoutDir(CASE_ID)
        when (case.optString("expect", "change")) {
            "change" -> if (changed.isEmpty()) failures += "expected a change, got none"
            "noChange" -> if (changed.isNotEmpty()) failures += "expected no change, changed $changed"
        }
        changed.filter { it.startsWith(".git") || "/build/" in it }.forEach { failures += "touched $it" }
        val diagnostics = try {
            validator.validate(CASE_ID).filter { it.severity == Severity.Error }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            listOf(Diagnostic(Severity.Error, "validator unavailable: $e", null))
        }
        if (diagnostics.isNotEmpty()) failures += "doesn't compile: ${diagnostics.take(3).map { it.message.take(200) }}"
        if (summary.isBlank()) failures += "empty summary"
        JARGON.find(summary)?.let { failures += "summary has developer jargon: '${it.value}'" }

        val packagePath = snapshot.packagePath
        case.optJSONArray("changedAny")?.let { array ->
            val wanted = (0 until array.length()).map { "$packagePath/${array.getString(it)}" }
            if (changed.none { it in wanted }) failures += "none of $wanted changed"
        }
        val checks = case.optJSONArray("checks") ?: JSONArray()
        for (i in 0 until checks.length()) {
            val check = checks.getJSONObject(i)
            val (label, files) = when {
                check.has("path") -> check.getString("path").let { path ->
                    path to if (path == "*") {
                        File(checkout, packagePath).walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
                    } else {
                        listOf(File(checkout, "$packagePath/$path"))
                    }
                }
                else -> check.getString("repoPath").let { path ->
                    path to if (path == "*") {
                        checkout.walkTopDown().onEnter { it.name != ".git" && it.name != "build" }
                            .filter { it.isFile && it.extension in TEXT_EXTENSIONS }.toList()
                    } else {
                        listOf(File(checkout, path))
                    }
                }
            }
            val texts = files.map { file -> if (file.isFile) file.readText() else "" }
            check.optJSONArray("has")?.strings()?.forEach { regex ->
                if (texts.none { Regex(regex).containsMatchIn(it) }) failures += "$label lacks /$regex/"
            }
            check.optJSONArray("lacks")?.strings()?.forEach { regex ->
                if (texts.any { Regex(regex).containsMatchIn(it) }) failures += "$label still has /$regex/"
            }
            check.optJSONArray("order")?.strings()?.let { regexes ->
                val text = texts.single()
                var from = 0
                for (regex in regexes) {
                    val match = Regex(regex).find(text, from)
                    if (match == null) {
                        failures += "$label: /$regex/ not found after position $from (order $regexes)"
                        break
                    }
                    from = match.range.last + 1
                }
            }
            if (check.optBoolean("unchanged")) {
                files.forEach { file ->
                    val original = File(snapshot.checkout, file.relativeTo(checkout).path)
                    val before = if (original.isFile) original.readText() else null
                    val after = if (file.isFile) file.readText() else null
                    if (before != after) failures += "$label changed"
                }
            }
        }
        return failures
    }

    private fun changedContent(changed: List<String>): JSONObject {
        val checkout = storage.checkoutDir(CASE_ID)
        return JSONObject().apply {
            changed.forEach { path ->
                val file = File(checkout, path)
                put(path, if (file.isFile) file.readText().take(MAX_CONTENT_CHARS) else "(deleted)")
            }
        }
    }

    private fun accountProblem(reason: FailureReason): String? = when {
        reason is FailureReason.ApiKeyNeeded -> "the Anthropic key is missing or was rejected"
        reason is FailureReason.AgentFailed && ACCOUNT_ERRORS.containsMatchIn(reason.detail) -> "Anthropic account problem (credit or billing)"
        else -> null
    }

    private fun JSONArray.strings(): List<String> = (0 until length()).map { getString(it) }

    private class Snapshot(
        val name: String,
        val id: ProjectId,
        val checkout: File,
        /** The app package directory, relative to the checkout. */
        val packagePath: String,
        val diagnostics: List<Diagnostic>,
    )

    private companion object {
        const val TAG = "AgentEval"
        const val ROOT = "agent-evals"
        const val BASE_SNAPSHOT = "hello"
        const val BROKEN_SNAPSHOT = "broken"
        const val REPO_OVERLAY = "repo"
        const val DELETE_LIST = "delete.txt"
        const val SOURCES = "composeApp/src/commonMain/kotlin"
        const val MAX_CONTENT_CHARS = 20_000
        val CASE_ID = ProjectId("eval-case")
        val CASE_TIMEOUT = 10.minutes
        val SPEC = NewProjectSpec(appName = "Eval App", packageName = "cz.example.evals", repoName = "eval-app")
        val TEXT_EXTENSIONS = setOf("kt", "kts", "toml", "yaml", "yml", "md", "xml", "properties", "json", "swift", "plist")

        val ACCOUNT_ERRORS = Regex("credit balance|Plans & Billing|billing", RegexOption.IGNORE_CASE)

        /** File names and code words a non-developer shouldn't see in the summary. */
        val JARGON = Regex("""\.kt\b|\b[A-Z]\w*(Content|ViewModel|Contract|UiState|Repository)\b|\b[Cc]omposable\b|\bStateFlow\b""")
    }
}

package com.shroud.spike.s3

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { MaterialTheme { Surface { SpikeScreen(File(filesDir, "checkouts")) } } }
    }
}

@Composable
private fun SpikeScreen(workRoot: File, modifier: Modifier = Modifier) {
    // Token lives only in this in-memory state: not saveable, not persisted, never logged.
    var token by remember { mutableStateOf("") }
    var repo by remember { mutableStateOf("shroud-labs/shroud-s3-sandbox") }
    var running by remember { mutableStateOf(false) }
    val lines = remember { mutableStateListOf<String>() }
    val scope = rememberCoroutineScope()

    Column(
        modifier = modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(16.dp)
            .semantics { testTagsAsResourceId = true },
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("S3: git + PR from device", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(
            value = repo,
            onValueChange = { repo = it },
            label = { Text("owner/repo") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("repo"),
        )
        OutlinedTextField(
            value = token,
            onValueChange = { token = it.trim() },
            label = { Text("Bot token (memory only)") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth().testTag("token"),
        )
        Button(
            onClick = {
                running = true
                lines.clear()
                val log: (String) -> Unit = { line -> scope.launch { lines.add(line) } }
                scope.launch {
                    try {
                        val pr = withContext(Dispatchers.IO) { runSpike(workRoot, repo, token, log) }
                        lines.add("PR #${pr.number} by ${pr.author}")
                        lines.add(pr.htmlUrl)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        android.util.Log.e("S3", "run failed", e)
                        lines.add("FAILED: ${e.javaClass.simpleName}: ${e.message?.replace(token, "***")}")
                    } finally {
                        running = false
                    }
                }
            },
            enabled = !running && token.isNotEmpty() && repo.contains('/'),
            modifier = Modifier.testTag("run"),
        ) { Text(if (running) "Running..." else "Clone, commit, push, open PR") }
        Text(
            text = lines.joinToString("\n"),
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).testTag("log"),
        )
    }
}

private fun runSpike(workRoot: File, repoSlug: String, token: String, log: (String) -> Unit): PullRequest {
    val (owner, repo) = repoSlug.trim().split('/', limit = 2)
    val bot = GitHubApi(token)
    val flow = GitFlow(workRoot, log)
    val branch = flow.run(
        RunConfig(
            owner = owner,
            repo = repo,
            token = token,
            botLogin = "shroud-bot",
            botEmail = "371047319+shroud-bot@users.noreply.github.com",
        ),
    )
    log("open PR ...")
    return bot.openPullRequest(
        owner = owner,
        repo = repo,
        head = branch,
        base = flow.lastBase,
        title = "S3 spike: commit from Android",
        body = "Opened by the Shroud S3 spike over JGit + the GitHub REST API from an Android device.",
    )
}

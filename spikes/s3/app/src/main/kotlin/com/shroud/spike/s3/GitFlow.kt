package com.shroud.spike.s3

import org.eclipse.jgit.api.Git
import org.eclipse.jgit.lib.PersonIdent
import org.eclipse.jgit.transport.RefSpec
import org.eclipse.jgit.transport.RemoteRefUpdate
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.time.measureTimedValue

data class RunConfig(
    val owner: String,
    val repo: String,
    val token: String,
    val botLogin: String,
    val botEmail: String,
)

class GitFlow(private val workRoot: File, private val log: (String) -> Unit) {

    fun run(config: RunConfig): String {
        // GitHub accepts any username with a PAT; x-access-token also works for App installation tokens later.
        val credentials = UsernamePasswordCredentialsProvider("x-access-token", config.token)
        val dir = File(workRoot, "${config.owner}__${config.repo}")
        dir.deleteRecursively()

        val git = step("clone") {
            Git.cloneRepository()
                .setURI("https://github.com/${config.owner}/${config.repo}.git")
                .setDirectory(dir)
                .setCredentialsProvider(credentials)
                .call()
        }

        git.use {
            val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
            val branch = "shroud/$stamp-s3-spike"
            val base = git.repository.branch

            step("branch $branch from $base") {
                git.checkout().setCreateBranch(true).setName(branch).call()
            }

            val relative = "spike/s3-$stamp.md"
            step("commit $relative") {
                File(dir, relative).apply {
                    parentFile?.mkdirs()
                    writeText("Written by Shroud spike S3 from an Android device at $stamp.\n")
                }
                git.add().addFilepattern(relative).call()
                val bot = PersonIdent(config.botLogin, config.botEmail)
                git.commit()
                    .setMessage("Add S3 spike marker $stamp")
                    .setAuthor(bot)
                    .setCommitter(bot)
                    .call()
                    .also { log("  commit ${it.name.take(7)}") }
            }

            step("fetch") {
                git.fetch().setCredentialsProvider(credentials).call()
            }

            step("push") {
                val results = git.push()
                    .setCredentialsProvider(credentials)
                    .setRefSpecs(RefSpec("refs/heads/$branch:refs/heads/$branch"))
                    .setForce(false)
                    .call()
                val updates = results.flatMap { it.remoteUpdates }
                updates.forEach { log("  ${it.remoteName}: ${it.status}") }
                check(updates.isNotEmpty() && updates.all { it.status == RemoteRefUpdate.Status.OK }) {
                    "push rejected: ${updates.map { it.status }}"
                }
            }
            return branch.also { lastBase = base }
        }
    }

    var lastBase: String = "main"
        private set

    private inline fun <T> step(name: String, block: () -> T): T {
        log("$name ...")
        val (value, took) = measureTimedValue(block)
        log("  ok in ${took.inWholeMilliseconds} ms")
        return value
    }
}

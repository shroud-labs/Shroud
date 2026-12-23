package com.shroudlabs.shroud.engine.agent

import co.touchlab.kermit.Logger
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaCacheControlEphemeral
import com.anthropic.models.beta.messages.BetaContentBlockParam
import com.anthropic.models.beta.messages.BetaMessage
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.BetaTextBlockParam
import com.anthropic.models.beta.messages.BetaThinkingConfigAdaptive
import com.anthropic.models.beta.messages.BetaToolResultBlockParam
import com.anthropic.models.beta.messages.BetaToolUseBlock
import com.anthropic.models.beta.messages.MessageCreateParams
import com.shroudlabs.shroud.core.data.AppSettings
import com.shroudlabs.shroud.core.data.Secret
import com.shroudlabs.shroud.core.data.SecretStore
import com.shroudlabs.shroud.core.data.UsageRepository
import com.shroudlabs.shroud.core.domain.AgentModel
import com.shroudlabs.shroud.core.domain.AgentEvent
import com.shroudlabs.shroud.core.domain.ChangeRequest
import com.shroudlabs.shroud.core.domain.ChangeSet
import com.shroudlabs.shroud.core.domain.CodeAgent
import com.shroudlabs.shroud.core.domain.CodeValidator
import com.shroudlabs.shroud.core.domain.Diagnostic
import com.shroudlabs.shroud.core.domain.FailureReason
import com.shroudlabs.shroud.core.domain.PipelineState
import com.shroudlabs.shroud.core.domain.TokenUsage
import com.shroudlabs.shroud.core.domain.ValidatorUnavailableException
import com.shroudlabs.shroud.core.domain.hasErrors
import com.shroudlabs.shroud.engine.git.SecretRedactor
import com.shroudlabs.shroud.engine.libraries.PlatformLibrary
import com.shroudlabs.shroud.engine.workspace.ConfigResult
import com.shroudlabs.shroud.engine.workspace.ShroudConfig
import com.shroudlabs.shroud.engine.workspace.Workspace
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/**
 * Direct-SDK agent with the user's own API key from Settings, on the model chosen there. Runs a
 * manual tool loop so each edit and validation surfaces as an [AgentEvent] while it happens.
 */
class AnthropicCodeAgent internal constructor(
    private val workspace: Workspace,
    private val validator: CodeValidator,
    private val secrets: SecretStore,
    private val settings: AppSettings,
    private val usage: UsageRepository,
    private val redactor: SecretRedactor,
    private val platformLibraries: () -> List<PlatformLibrary>,
    private val gateway: ClaudeGateway,
    private val ioDispatcher: CoroutineDispatcher,
) : CodeAgent {
    constructor(
        workspace: Workspace,
        validator: CodeValidator,
        secrets: SecretStore,
        settings: AppSettings,
        usage: UsageRepository,
        redactor: SecretRedactor,
        platformLibraries: () -> List<PlatformLibrary>,
        ioDispatcher: CoroutineDispatcher,
    ) : this(workspace, validator, secrets, settings, usage, redactor, platformLibraries, StreamingClaudeGateway(ioDispatcher), ioDispatcher)

    private val log = Logger.withTag("AnthropicCodeAgent")

    override fun run(request: ChangeRequest, previousFailure: FailureReason?): Flow<AgentEvent> = flow {
        val apiKey = secrets.get(Secret.AnthropicApiKey)
        if (apiKey.isNullOrBlank()) {
            emit(AgentEvent.Failed(FailureReason.ApiKeyNeeded(rejected = false)))
            return@flow
        }
        val root = workspace.checkoutDir(request.projectId)
        val config = (workspace.config(request.projectId) as? ConfigResult.Valid)?.config
        if (!root.isDirectory || config == null) {
            emit(failed("The project checkout is missing or its shroud.yaml is invalid"))
            return@flow
        }
        emit(AgentEvent.Progress("Reading your app"))
        val index = workspace.index(request.projectId)
        val files = ProjectFiles(root)
        val tools = ToolExecutor(request, files, { workspace.index(request.projectId) }, config.apiSpecs, validator)
        val paths = index.files.map { it.path }
        val context = AgentPrompt.projectContext(
            guide = ProjectGuideReader(redactor).read(root, paths),
            platform = platformLibraries(),
            shroudYaml = File(root, ShroudConfig.FILE_NAME).takeIf { it.isFile }?.readText(),
            files = paths,
            truncated = index.truncated,
        )
        val model = settings.currentModel()
        usage.recordRequest()
        val params = baseParams(model, context, AgentPrompt.request(request, previousFailure))
        Loop(apiKey, model, request, files, tools, params).run(this)
    }.catch { e ->
        if (e is CancellationException) throw e
        emit(
            when (e) {
                is ValidatorUnavailableException -> AgentEvent.Failed(e.reason)
                is UnauthorizedException -> AgentEvent.Failed(FailureReason.ApiKeyNeeded(rejected = true))
                else -> failed(describe(e))
            },
        )
    }.flowOn(ioDispatcher)

    private inner class Loop(
        private val apiKey: String,
        private val model: AgentModel,
        private val request: ChangeRequest,
        private val files: ProjectFiles,
        private val tools: ToolExecutor,
        private val params: MessageCreateParams.Builder,
    ) {
        private var failedValidations = 0
        private var nudged = false
        private var spent = TokenUsage()

        suspend fun run(out: FlowCollector<AgentEvent>) {
            repeat(MAX_TURNS) {
                val message = gateway.turn(apiKey, params.build())
                params.addMessage(message)
                recordUsage(message)
                // Progress notes can be technical, so they go to the log; users see the tool-based Progress events.
                message.content().forEach { block ->
                    block.thinking().map { it.thinking() }.filter { it.isNotBlank() }.ifPresent { note -> log.d { note } }
                }
                when (message.stopReason().orElse(null)) {
                    BetaStopReason.TOOL_USE -> if (handleTools(message, out)) return
                    BetaStopReason.END_TURN, BetaStopReason.STOP_SEQUENCE -> {
                        if (nudged) {
                            out.emit(failed("The agent stopped without finishing the change"))
                            return
                        }
                        nudged = true
                        params.addUserMessage("Continue: make the change, run validate, then call finish.")
                    }
                    BetaStopReason.PAUSE_TURN -> Unit
                    BetaStopReason.REFUSAL -> {
                        val category = message.stopDetails().flatMap { it.category() }.map { it.toString() }.orElse("unknown")
                        out.emit(failed("The model declined the request (category: $category)"))
                        return
                    }
                    BetaStopReason.MAX_TOKENS -> {
                        out.emit(failed("The model's reply was cut off at the token limit"))
                        return
                    }
                    else -> {
                        out.emit(failed("Unexpected stop reason ${message.stopReason()}"))
                        return
                    }
                }
            }
            out.emit(failed("The agent needed more than $MAX_TURNS steps"))
        }

        /** Runs every tool call of the turn and answers them in one message. True when the run is over. */
        private suspend fun handleTools(message: BetaMessage, out: FlowCollector<AgentEvent>): Boolean {
            val calls = message.content().mapNotNull { it.toolUse().orElse(null) }
            if (calls.isEmpty()) {
                out.emit(failed("The model asked for tools but sent none"))
                return true
            }
            val results = mutableListOf<BetaContentBlockParam>()
            for (call in calls) {
                out.emit(AgentEvent.Progress(progressFor(call)))
                val before = files.changes().toSet()
                val (text, isError) = when (val outcome = tools.execute(call.name(), call._input())) {
                    is ToolExecutor.Outcome.Output -> outcome.text to outcome.isError
                    is ToolExecutor.Outcome.Validated -> {
                        if (!recordValidation(outcome.diagnostics, out)) return true
                        AgentPrompt.diagnostics(outcome.diagnostics) to false
                    }
                    is ToolExecutor.Outcome.Finish -> {
                        val diagnostics = validator.validate(request.projectId)
                        if (!recordValidation(diagnostics, out)) return true
                        if (!diagnostics.hasErrors) {
                            out.emit(AgentEvent.Completed(changeSet(outcome)))
                            return true
                        }
                        "Not finished: validation still fails.\n${AgentPrompt.diagnostics(diagnostics)}" to true
                    }
                }
                (files.changes().toSet() - before).forEach { out.emit(AgentEvent.FileChanged(it)) }
                results += toolResult(call, text, isError)
            }
            params.addUserMessageOfContentBlockParams(results)
            return false
        }

        /** Emits the validation and counts fix attempts. False when the fix budget is spent. */
        private suspend fun recordValidation(diagnostics: List<Diagnostic>, out: FlowCollector<AgentEvent>): Boolean {
            out.emit(AgentEvent.Validated(diagnostics))
            if (!diagnostics.hasErrors) return true
            failedValidations++
            if (failedValidations > PipelineState.FixLoop.MAX_ATTEMPTS) {
                out.emit(AgentEvent.Failed(FailureReason.ValidationFailed(diagnostics)))
                return false
            }
            out.emit(AgentEvent.FixAttempt(failedValidations))
            return true
        }

        private fun changeSet(finish: ToolExecutor.Outcome.Finish) = ChangeSet(
            requestId = request.id,
            summary = finish.summary,
            commitMessage = finish.commitMessage,
            files = files.changes(),
            commit = null,
            usage = spent,
        )

        private suspend fun recordUsage(message: BetaMessage) {
            val turn = message.usage().let {
                TokenUsage(
                    inputTokens = it.inputTokens(),
                    outputTokens = it.outputTokens(),
                    cacheReadTokens = it.cacheReadInputTokens().orElse(0),
                    cacheWriteTokens = it.cacheCreationInputTokens().orElse(0),
                )
            }
            spent += turn
            // A refusal fallback can answer with another model; price it as that model when Shroud knows it.
            usage.recordTokens(AgentModel.fromApiId(message.model().asString()) ?: model, turn)
            log.i { "turn stop=${message.stopReason().orElse(null)} model=${message.model().asString()} $turn" }
        }
    }

    private fun baseParams(model: AgentModel, projectContext: String, requestText: String): MessageCreateParams.Builder =
        MessageCreateParams.builder()
            .model(model.apiId)
            .maxTokens(MAX_TOKENS)
            .thinking(BetaThinkingConfigAdaptive.builder().display(BetaThinkingConfigAdaptive.Display.UPDATES).build())
            .outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.HIGH).build())
            .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
            .addBeta(AnthropicBeta.THINKING_DISPLAY_UPDATES_2026_08_18)
            .fallbacksDefault()
            .addTool(AgentTools.editor)
            .apply { AgentTools.custom.forEach { addTool(it) } }
            .systemOfBetaTextBlockParams(
                listOf(
                    BetaTextBlockParam.builder().text(AgentPrompt.ROLE).build(),
                    BetaTextBlockParam.builder()
                        .text(projectContext)
                        .cacheControl(BetaCacheControlEphemeral.builder().build())
                        .build(),
                ),
            )
            // Automatic breakpoint on the growing transcript, so each loop turn re-reads the previous one from cache.
            .cacheControl(BetaCacheControlEphemeral.builder().build())
            .addUserMessage(requestText)

    private fun toolResult(call: BetaToolUseBlock, text: String, isError: Boolean) = BetaContentBlockParam.ofToolResult(
        BetaToolResultBlockParam.builder().toolUseId(call.id()).content(text).isError(isError).build(),
    )

    private fun progressFor(call: BetaToolUseBlock): String {
        val path = runCatching { ToolInput.parse(call._input()).optionalString("path") }.getOrNull()
        val name = path?.substringAfterLast('/')
        return when (call.name()) {
            AgentTools.EDITOR -> if (name.isNullOrBlank()) "Looking around" else "Working on $name"
            AgentTools.VALIDATE, AgentTools.FINISH -> "Checking the change"
            AgentTools.SELECTED_NODE -> "Finding what you selected"
            else -> "Looking around"
        }
    }

    private fun describe(e: Throwable): String = when (e) {
        is PermissionDeniedException -> "The Anthropic API key may not use this model"
        is RateLimitException -> "Anthropic rate limit reached"
        // The API's error text names the offending parameter; it never echoes the key.
        is AnthropicServiceException -> "Anthropic API error ${e.statusCode()}: ${e.message.orEmpty().take(500)}"
            .also { log.w { it } }
        is AnthropicIoException -> "Network error talking to Anthropic".also { log.w(e) { it } }
        else -> "Agent error: ${e.javaClass.simpleName}".also { log.e(e) { "Agent run failed" } }
    }

    private fun failed(detail: String) = AgentEvent.Failed(FailureReason.AgentFailed(detail))

    internal companion object {
        const val MAX_TOKENS = 64_000L
        const val MAX_TURNS = 30
    }
}

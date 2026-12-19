package com.shroudlabs.shroud.engine.runtime

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.asImageBitmap
import com.shroudlabs.shroud.core.domain.Diagnostic
import com.shroudlabs.shroud.core.domain.FailureReason
import com.shroudlabs.shroud.core.domain.PreviewEngine
import com.shroudlabs.shroud.core.domain.PreviewLoadResult
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.core.domain.Severity
import com.shroudlabs.shroud.engine.runtime.render.ImageLoader
import com.shroudlabs.shroud.engine.runtime.render.RuntimeFailure
import com.shroudlabs.shroud.engine.runtime.render.RuntimeHost
import com.shroudlabs.shroud.engine.workspace.ConfigResult
import com.shroudlabs.shroud.engine.workspace.Workspace
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File

/** The program currently shown for a project; draw it with `InterpretedPreviewContent(session.host)`. */
class PreviewSession(val projectId: ProjectId, val program: Program, val host: RuntimeHost)

/** Play-flavor preview: parses the wrapped app's `*Content.kt` files and interprets them in-process. */
class InterpretedPreview(
    private val workspace: Workspace,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : PreviewEngine {
    private val _session = MutableStateFlow<PreviewSession?>(null)
    val session: StateFlow<PreviewSession?> = _session.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    override val runtimeFailures: Flow<FailureReason> = _session.flatMapLatest { s ->
        s?.host?.failures?.map(::toReason) ?: emptyFlow()
    }

    override suspend fun validate(projectId: ProjectId): List<Diagnostic> = when (val r = compile(projectId)) {
        is Compiled.Ok -> r.program.diagnostics
        is Compiled.Failed -> r.diagnostics
    }

    override suspend fun load(projectId: ProjectId): PreviewLoadResult {
        val compiled = compile(projectId)
        val program = (compiled as? Compiled.Ok)?.program?.takeIf { it.canRender }
            ?: return PreviewLoadResult.Invalid(
                (compiled as? Compiled.Ok)?.program?.diagnostics ?: (compiled as Compiled.Failed).diagnostics,
            )
        val host = RuntimeHost(program, compiled.images)
        _session.getAndUpdate { PreviewSession(projectId, program, host) }?.host?.dispose()
        return PreviewLoadResult.Ready
    }

    fun close() {
        _session.getAndUpdate { null }?.host?.dispose()
    }

    private sealed interface Compiled {
        class Ok(val program: Program, val images: ImageLoader) : Compiled
        class Failed(val diagnostics: List<Diagnostic>) : Compiled
    }

    private suspend fun compile(projectId: ProjectId): Compiled = withContext(ioDispatcher) {
        val config = when (val c = workspace.config(projectId)) {
            is ConfigResult.Invalid -> return@withContext Compiled.Failed(c.diagnostics)
            is ConfigResult.Valid -> c.config
        }
        if (config.subset > Program.SUBSET_VERSION) {
            return@withContext Compiled.Failed(
                listOf(error("This app needs preview subset ${config.subset}; this Shroud supports up to ${Program.SUBSET_VERSION}")),
            )
        }
        val root = workspace.checkoutDir(projectId).canonicalFile
        val index = workspace.index(projectId)
        val paths = (index.interpreted.map { it.path } + config.preview.file).distinct()
        val problems = mutableListOf<Diagnostic>()
        val sources = paths.mapNotNull { path ->
            val file = File(root, path).canonicalFile
            when {
                !file.path.startsWith(root.path + File.separator) -> null.also { problems += error("$path is outside the project") }
                !file.isFile -> null.also { problems += error("$path wasn't found") }
                file.length() > MAX_SOURCE_BYTES -> null.also { problems += error("$path is too large to preview") }
                else -> SourceFile(path, file.readText())
            }
        }
        val program = Program.compile(sources, config.preview.entry, config.subset)
        val images = DrawableImages(index.files.map { it.path }.filter { DRAWABLE.matches(it) }.map { File(root, it) })
        Compiled.Ok(program.withExtra(problems), images)
    }

    private fun error(message: String) = Diagnostic(Severity.Error, message, null)

    private fun toReason(f: RuntimeFailure): FailureReason =
        if (f.hung) FailureReason.PreviewHung(f.message) else FailureReason.PreviewCrashed(f.message)

    companion object {
        private const val MAX_SOURCE_BYTES = 512 * 1024
        private val DRAWABLE = Regex(".*composeResources/drawable[^/]*/[^/]+\\.(png|jpe?g|webp)")
    }
}

/** Decodes `composeResources/drawable*` rasters by file name, downsampled to at most [MAX_SIDE] pixels. */
private class DrawableImages(files: List<File>) : ImageLoader {
    private val byName = files.associateBy { it.nameWithoutExtension }

    override fun load(name: String) = byName[name]?.let { file ->
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE) sample *= 2
        BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
    }

    companion object {
        const val MAX_SIDE = 2048
    }
}

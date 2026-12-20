package com.shroudlabs.shroud.engine.workspace

import co.touchlab.kermit.Logger
import com.shroudlabs.shroud.core.data.ProjectStorage
import com.shroudlabs.shroud.core.domain.Diagnostic
import com.shroudlabs.shroud.core.domain.ProjectId
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Per-project checkouts: creating them from the template, reading `shroud.yaml`, listing files. */
class Workspace internal constructor(
    private val storage: ProjectStorage,
    private val template: TemplateSpec,
    private val downloader: ArchiveDownloader,
    private val ioDispatcher: CoroutineDispatcher,
) {
    constructor(storage: ProjectStorage, template: TemplateSpec, ioDispatcher: CoroutineDispatcher) :
        this(storage, template, ArchiveDownloader(), ioDispatcher)

    private val log = Logger.withTag("Workspace")

    fun checkoutDir(id: ProjectId): File = storage.checkoutDir(id)

    suspend fun createFromTemplate(id: ProjectId, spec: NewProjectSpec): BootstrapResult = withContext(ioDispatcher) {
        val problems = spec.problems()
        if (problems.isNotEmpty()) return@withContext BootstrapResult.InvalidSpec(problems)
        val checkout = storage.checkoutDir(id)
        if (checkout.list()?.isNotEmpty() == true) return@withContext BootstrapResult.AlreadyExists
        val workDir = storage.workDir(id).apply { mkdirs() }
        val archive = File(workDir, "template.zip")
        try {
            downloader.download(template.archiveUrl, archive)
            ensureActive()
            TemplateInstaller(template).install(archive, checkout, spec)
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpStatusException) {
            BootstrapResult.TemplateUnusable("Template download failed with HTTP ${e.status}")
        } catch (e: ArchiveException) {
            BootstrapResult.TemplateUnusable(e.message.orEmpty())
        } catch (e: IOException) {
            log.w { "Template download failed: ${e.javaClass.simpleName}" }
            BootstrapResult.Offline
        } catch (e: Exception) {
            log.e(e) { "Template bootstrap failed" }
            BootstrapResult.TemplateUnusable(e.javaClass.simpleName)
        } finally {
            archive.delete()
        }
    }

    suspend fun config(id: ProjectId): ConfigResult = withContext(ioDispatcher) {
        CheckoutValidator.readConfig(storage.checkoutDir(id))
    }

    /** Empty when the checkout is usable; otherwise problems the agent or the user can act on. */
    suspend fun validate(id: ProjectId): List<Diagnostic> = withContext(ioDispatcher) {
        CheckoutValidator.validate(storage.checkoutDir(id))
    }

    suspend fun index(id: ProjectId): FileIndex = withContext(ioDispatcher) {
        FileIndexer.index(storage.checkoutDir(id))
    }

    suspend fun inspect(id: ProjectId): ProjectShape = withContext(ioDispatcher) {
        val root = storage.checkoutDir(id)
        ProjectShapeReader.read(root, FileIndexer.index(root))
    }

    /** Adds Shroud's build check (`ci.yml`) when the checkout has none; returns whether it was added. */
    suspend fun addCiWorkflowIfMissing(id: ProjectId): Boolean = withContext(ioDispatcher) {
        CiWorkflow.addIfMissing(storage.checkoutDir(id))
    }
}

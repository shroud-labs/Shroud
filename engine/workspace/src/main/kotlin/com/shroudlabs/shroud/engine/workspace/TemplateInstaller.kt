package com.shroudlabs.shroud.engine.workspace

import java.io.File
import java.io.IOException

sealed interface BootstrapResult {
    /** [templateCommit] is the template commit the app was made from, when GitHub reported it. */
    data class Created(
        val checkout: File,
        val config: ShroudConfig,
        val templateCommit: String?,
    ) : BootstrapResult

    data class InvalidSpec(val problems: Set<SpecProblem>) : BootstrapResult

    data object AlreadyExists : BootstrapResult

    data object Offline : BootstrapResult

    /** The template could not be downloaded or no longer matches what Shroud expects. */
    data class TemplateUnusable(val detail: String) : BootstrapResult
}

/**
 * Builds the checkout in a staging folder next to it and renames it into place only when it is
 * valid, so a failed bootstrap never leaves a half-made project behind.
 */
internal class TemplateInstaller(private val template: TemplateSpec) {
    fun install(archive: File, checkout: File, spec: NewProjectSpec): BootstrapResult {
        val staging = File(checkout.parentFile, "${checkout.name}.staging")
        staging.deleteRecursively()
        try {
            check(staging.mkdirs()) { "Could not create $staging" }
            val commit = TemplateArchive.extract(archive, staging)
            val customizer = TemplateCustomizer(template)
            customizer.apply(staging, spec)
            val leftovers = customizer.leftovers(staging, spec.packageName)
            if (leftovers.isNotEmpty()) {
                return BootstrapResult.TemplateUnusable("Template package still referenced in ${leftovers.take(5)}")
            }
            val problems = CheckoutValidator.validate(staging)
            if (problems.isNotEmpty()) {
                return BootstrapResult.TemplateUnusable(problems.joinToString { it.message })
            }
            val config = (CheckoutValidator.readConfig(staging) as ConfigResult.Valid).config
            if (checkout.exists() && !checkout.delete()) return BootstrapResult.AlreadyExists
            if (!staging.renameTo(checkout)) return BootstrapResult.TemplateUnusable("Could not move checkout into place")
            return BootstrapResult.Created(checkout, config, commit)
        } catch (e: TemplateDriftException) {
            return BootstrapResult.TemplateUnusable(e.message.orEmpty())
        } catch (e: IOException) {
            return BootstrapResult.TemplateUnusable(e.message ?: e.javaClass.simpleName)
        } finally {
            staging.deleteRecursively()
        }
    }
}

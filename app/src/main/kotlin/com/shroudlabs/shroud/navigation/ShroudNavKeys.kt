package com.shroudlabs.shroud.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
data object Projects : NavKey

/** [resumeProjectId] reopens a project whose GitHub setup didn't finish. */
@Serializable
data class CreateProject(val resumeProjectId: String? = null) : NavKey

@Serializable
data object ImportProject : NavKey

@Serializable
data class Studio(val projectId: String) : NavKey

@Serializable
data object Settings : NavKey

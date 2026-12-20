package com.shroudlabs.shroud.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
data object Projects : NavKey

@Serializable
data object CreateProject : NavKey

@Serializable
data object ImportProject : NavKey

@Serializable
data class Studio(val projectId: String) : NavKey

@Serializable
data class Publish(val projectId: String) : NavKey

@Serializable
data object Settings : NavKey

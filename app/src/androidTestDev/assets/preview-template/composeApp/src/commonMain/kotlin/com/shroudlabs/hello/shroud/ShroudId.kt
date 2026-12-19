package com.shroudlabs.hello.shroud

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.semantics

/**
 * Stable ID that lets Shroud map a tap in its preview to this node's source. Shroud finds it in the
 * semantics tree by the key name "ShroudId"; it changes nothing visible or accessible in the app.
 */
fun Modifier.shroudId(id: String): Modifier = semantics { shroudId = id }

private val ShroudIdKey = SemanticsPropertyKey<String>("ShroudId")

private var SemanticsPropertyReceiver.shroudId by ShroudIdKey

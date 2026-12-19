package com.shroudlabs.shroud.engine.runtime.render

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.shroudlabs.shroud.engine.runtime.ast.Span
import com.shroudlabs.shroud.engine.runtime.eval.LambdaValue

/** Test tag of every failure placeholder. */
const val ERROR_NODE_TAG = "shroud-error-node"

private val ErrorColor = Color(0xFFB3261E)

@Composable
internal fun Draw(ctx: RenderCtx, r: Resolved, span: Span, shroudId: String?) {
    when (r) {
        Resolved.Empty -> Unit
        is Resolved.Block -> RenderLambda(ctx, r.content, r.args)
        is Resolved.UserFunction -> RenderBlock(ctx.copy(depth = ctx.depth + 1), r.fn.body, r.env)
        is Resolved.Effect -> DisposableEffect(r.keys) {
            val job = ctx.host.launchEffect(r.body.lambda, r.body.env, span)
            onDispose { job.cancel() }
        }
        else -> DrawNode(ctx, r, Modifier.tracked(ctx, span, shroudId))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DrawNode(ctx: RenderCtx, r: Resolved, tracked: Modifier) {
    @Composable
    fun Content(fn: LambdaValue?, c: RenderCtx = ctx, args: List<Any?> = emptyList()) {
        fn?.let { RenderLambda(c, it, args) }
    }
    when (r) {
        is Resolved.Text -> Text(
            r.text, r.modifier.then(tracked), color = r.color, fontSize = r.fontSize, fontWeight = r.fontWeight,
            textAlign = r.textAlign, style = r.style ?: LocalTextStyle.current,
        )
        is Resolved.Button -> {
            val m = r.modifier.then(tracked)
            when (r.kind) {
                "OutlinedButton" -> OutlinedButton(r.onClick, m, r.enabled) { Content(r.content, ctx.copy(parent = this)) }
                "TextButton" -> TextButton(r.onClick, m, r.enabled) { Content(r.content, ctx.copy(parent = this)) }
                else -> Button(r.onClick, m, r.enabled) { Content(r.content, ctx.copy(parent = this)) }
            }
        }
        is Resolved.Column -> Column(r.modifier.then(tracked), r.arrangement, r.alignment) { Content(r.content, ctx.copy(parent = this)) }
        is Resolved.Row -> Row(r.modifier.then(tracked), r.arrangement, r.alignment) { Content(r.content, ctx.copy(parent = this)) }
        is Resolved.Box -> Box(r.modifier.then(tracked), r.alignment) { Content(r.content, ctx.copy(parent = this)) }
        is Resolved.Spacer -> Spacer(r.modifier.then(tracked))
        is Resolved.Card -> if (r.onClick != null) {
            Card(r.onClick, r.modifier.then(tracked)) { Content(r.content, ctx.copy(parent = this)) }
        } else {
            Card(r.modifier.then(tracked)) { Content(r.content, ctx.copy(parent = this)) }
        }
        is Resolved.TextField -> DrawTextField(ctx, r, tracked)
        is Resolved.Lazy -> DrawLazy(ctx, r, tracked)
        is Resolved.Image -> Image(r.bitmap, r.description, r.modifier.then(tracked))
        is Resolved.Scaffold -> Scaffold(
            r.modifier.then(tracked),
            topBar = { Content(r.topBar) },
            bottomBar = { Content(r.bottomBar) },
        ) { padding -> Content(r.content, args = listOf(padding)) }
        is Resolved.TopAppBar -> TopAppBar(title = { Content(r.title) }, modifier = r.modifier.then(tracked))
        else -> Unit
    }
}

@Composable
private fun DrawTextField(ctx: RenderCtx, r: Resolved.TextField, tracked: Modifier) {
    val label: (@Composable () -> Unit)? = r.label?.let { { RenderLambda(ctx, it, emptyList()) } }
    val placeholder: (@Composable () -> Unit)? = r.placeholder?.let { { RenderLambda(ctx, it, emptyList()) } }
    val m = r.modifier.then(tracked)
    if (r.outlined) {
        OutlinedTextField(r.value, r.onValueChange, m, r.enabled, singleLine = r.singleLine, label = label, placeholder = placeholder)
    } else {
        TextField(r.value, r.onValueChange, m, r.enabled, singleLine = r.singleLine, label = label, placeholder = placeholder)
    }
}

@Composable
private fun DrawLazy(ctx: RenderCtx, r: Resolved.Lazy, tracked: Modifier) {
    val itemCtx = ctx.copy(
        parent = null,
        insideVerticalLazy = ctx.insideVerticalLazy || r.vertical,
        insideHorizontalLazy = ctx.insideHorizontalLazy || !r.vertical,
    )
    if (r.vertical) {
        LazyColumn(r.modifier.then(tracked), verticalArrangement = r.verticalArrangement) {
            items(r.entries.size) { i -> RenderLambda(itemCtx, r.entries[i].content, r.entries[i].args) }
        }
    } else {
        LazyRow(r.modifier.then(tracked), horizontalArrangement = r.horizontalArrangement) {
            items(r.entries.size) { i -> RenderLambda(itemCtx, r.entries[i].content, r.entries[i].args) }
        }
    }
}

/** Reports the node's bounds to the tracker while it is on screen. */
@Composable
private fun Modifier.tracked(ctx: RenderCtx, span: Span, shroudId: String?): Modifier {
    val token = remember { Any() }
    DisposableEffect(token) { onDispose { ctx.host.tracker.remove(token) } }
    return onGloballyPositioned { ctx.host.tracker.update(token, span, shroudId, it) }
}

/** Placeholder for a node that failed; drawn only with Shroud's own composables. */
@Composable
internal fun ErrorNode(ctx: RenderCtx, message: String, span: Span?, hung: Boolean = false, report: Boolean = true) {
    if (report) SideEffect { ctx.host.report(message, span, hung) }
    val base = if (span != null) Modifier.tracked(ctx, span, null) else Modifier
    Box(
        base
            .testTag(ERROR_NODE_TAG)
            .border(1.dp, ErrorColor, RoundedCornerShape(4.dp))
            .background(ErrorColor.copy(alpha = 0.08f), RoundedCornerShape(4.dp))
            .padding(8.dp),
    ) {
        Text("⚠ $message", color = ErrorColor, style = MaterialTheme.typography.bodySmall)
    }
}

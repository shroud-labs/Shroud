package com.shroudlabs.shroud.engine.runtime.render

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Typography
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.shroudlabs.shroud.engine.runtime.ast.Span
import com.shroudlabs.shroud.engine.runtime.eval.AlignmentValue
import com.shroudlabs.shroud.engine.runtime.eval.ArrangementValue
import com.shroudlabs.shroud.engine.runtime.eval.ColorValue
import com.shroudlabs.shroud.engine.runtime.eval.DpValue
import com.shroudlabs.shroud.engine.runtime.eval.EvalException
import com.shroudlabs.shroud.engine.runtime.eval.ModOp
import com.shroudlabs.shroud.engine.runtime.eval.ModifierValue
import com.shroudlabs.shroud.engine.runtime.eval.ShapeValue
import com.shroudlabs.shroud.engine.runtime.eval.TextAlignValue

/** Builds the Compose modifier while still inside the guard, so invalid values fail the node only. */
internal fun ModifierValue.toCompose(ctx: RenderCtx, owner: Span): Modifier = ops.fold(Modifier as Modifier) { m, op ->
    m.then(
        when (op) {
            is ModOp.Padding -> Modifier.padding(op.start.dp(), op.top.dp(), op.end.dp(), op.bottom.dp())
            is ModOp.PaddingFrom -> Modifier.padding(
                op.values as? PaddingValues ?: throw EvalException("padding needs a size or PaddingValues", owner),
            )
            is ModOp.FillMaxWidth -> Modifier.fillMaxWidth(op.fraction)
            is ModOp.FillMaxHeight -> Modifier.fillMaxHeight(op.fraction)
            is ModOp.FillMaxSize -> Modifier.fillMaxSize(op.fraction)
            is ModOp.Size -> Modifier.size(op.width.dp(), op.height.dp())
            is ModOp.Width -> Modifier.width(op.width.dp())
            is ModOp.Height -> Modifier.height(op.height.dp())
            is ModOp.Background -> Modifier.background(ctx.color(op.color), op.shape?.toCompose() ?: RectangleShape)
            is ModOp.Clickable -> Modifier.clickable { ctx.host.runLambda(op.onClick, emptyList(), owner) }
            is ModOp.Weight -> when (val parent = ctx.parent) {
                is RowScope -> with(parent) { Modifier.weight(op.weight) }
                is ColumnScope -> with(parent) { Modifier.weight(op.weight) }
                else -> throw EvalException("weight only works directly inside a Row or Column", owner)
            }
            is ModOp.ShroudId -> Modifier
        },
    )
}

internal fun DpValue.dp(): Dp = value.dp

internal fun ShapeValue.toCompose(): Shape = when (this) {
    is ShapeValue.Rounded -> RoundedCornerShape(radius.dp())
    ShapeValue.Circle -> CircleShape
}

internal fun RenderCtx.color(c: ColorValue): Color = when (c) {
    is ColorValue.Argb -> Color(c.argb.toInt())
    is ColorValue.Theme -> colors.role(c.role)
}

@Suppress("CyclomaticComplexMethod")
private fun ColorScheme.role(name: String): Color = when (name) {
    "primary" -> primary
    "onPrimary" -> onPrimary
    "primaryContainer" -> primaryContainer
    "onPrimaryContainer" -> onPrimaryContainer
    "secondary" -> secondary
    "onSecondary" -> onSecondary
    "secondaryContainer" -> secondaryContainer
    "onSecondaryContainer" -> onSecondaryContainer
    "tertiary" -> tertiary
    "onTertiary" -> onTertiary
    "tertiaryContainer" -> tertiaryContainer
    "onTertiaryContainer" -> onTertiaryContainer
    "background" -> background
    "onBackground" -> onBackground
    "surface" -> surface
    "onSurface" -> onSurface
    "surfaceVariant" -> surfaceVariant
    "onSurfaceVariant" -> onSurfaceVariant
    "error" -> error
    "onError" -> onError
    "errorContainer" -> errorContainer
    "onErrorContainer" -> onErrorContainer
    "outline" -> outline
    else -> throw EvalException("Unknown theme color '$name'", null)
}

internal fun Typography.style(name: String): TextStyle = when (name) {
    "displayLarge" -> displayLarge
    "displayMedium" -> displayMedium
    "displaySmall" -> displaySmall
    "headlineLarge" -> headlineLarge
    "headlineMedium" -> headlineMedium
    "headlineSmall" -> headlineSmall
    "titleLarge" -> titleLarge
    "titleMedium" -> titleMedium
    "titleSmall" -> titleSmall
    "bodyLarge" -> bodyLarge
    "bodyMedium" -> bodyMedium
    "bodySmall" -> bodySmall
    "labelLarge" -> labelLarge
    "labelMedium" -> labelMedium
    "labelSmall" -> labelSmall
    else -> throw EvalException("Unknown text style '$name'", null)
}

internal fun TextAlignValue.toCompose(): TextAlign = when (name) {
    "Start" -> TextAlign.Start
    "Center" -> TextAlign.Center
    "End" -> TextAlign.End
    else -> TextAlign.Justify
}

internal fun ArrangementValue.vertical(span: Span): Arrangement.Vertical = when (kind) {
    "Top" -> Arrangement.Top
    "Bottom" -> Arrangement.Bottom
    "Center" -> Arrangement.Center
    "SpaceBetween" -> Arrangement.SpaceBetween
    "SpaceAround" -> Arrangement.SpaceAround
    "SpaceEvenly" -> Arrangement.SpaceEvenly
    "spacedBy" -> Arrangement.spacedBy(spacing!!.dp())
    else -> throw EvalException("Arrangement.$kind doesn't work vertically; use Top, Bottom or Center", span)
}

internal fun ArrangementValue.horizontal(span: Span): Arrangement.Horizontal = when (kind) {
    "Start" -> Arrangement.Start
    "End" -> Arrangement.End
    "Center" -> Arrangement.Center
    "SpaceBetween" -> Arrangement.SpaceBetween
    "SpaceAround" -> Arrangement.SpaceAround
    "SpaceEvenly" -> Arrangement.SpaceEvenly
    "spacedBy" -> Arrangement.spacedBy(spacing!!.dp())
    else -> throw EvalException("Arrangement.$kind doesn't work horizontally; use Start, End or Center", span)
}

internal fun AlignmentValue.horizontal(span: Span): Alignment.Horizontal = when (name) {
    "Start" -> Alignment.Start
    "End" -> Alignment.End
    "CenterHorizontally" -> Alignment.CenterHorizontally
    else -> throw EvalException("Alignment.$name doesn't work here; use Start, End or CenterHorizontally", span)
}

internal fun AlignmentValue.vertical(span: Span): Alignment.Vertical = when (name) {
    "Top" -> Alignment.Top
    "Bottom" -> Alignment.Bottom
    "CenterVertically" -> Alignment.CenterVertically
    else -> throw EvalException("Alignment.$name doesn't work here; use Top, Bottom or CenterVertically", span)
}

internal fun AlignmentValue.box(span: Span): Alignment = when (name) {
    "TopStart" -> Alignment.TopStart
    "TopCenter" -> Alignment.TopCenter
    "TopEnd" -> Alignment.TopEnd
    "CenterStart" -> Alignment.CenterStart
    "Center" -> Alignment.Center
    "CenterEnd" -> Alignment.CenterEnd
    "BottomStart" -> Alignment.BottomStart
    "BottomCenter" -> Alignment.BottomCenter
    "BottomEnd" -> Alignment.BottomEnd
    else -> throw EvalException("Alignment.$name doesn't work in a Box; use Center, TopStart, ...", span)
}

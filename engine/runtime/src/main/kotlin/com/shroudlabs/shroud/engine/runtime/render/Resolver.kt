package com.shroudlabs.shroud.engine.runtime.render

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Typography
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.shroudlabs.shroud.engine.runtime.ast.Call
import com.shroudlabs.shroud.engine.runtime.ast.Expr
import com.shroudlabs.shroud.engine.runtime.ast.ExprStmt
import com.shroudlabs.shroud.engine.runtime.ast.FunDecl
import com.shroudlabs.shroud.engine.runtime.ast.Name
import com.shroudlabs.shroud.engine.runtime.ast.Span
import com.shroudlabs.shroud.engine.runtime.check.Builtins
import com.shroudlabs.shroud.engine.runtime.eval.AlignmentValue
import com.shroudlabs.shroud.engine.runtime.eval.ArrangementValue
import com.shroudlabs.shroud.engine.runtime.eval.Budget
import com.shroudlabs.shroud.engine.runtime.eval.ColorValue
import com.shroudlabs.shroud.engine.runtime.eval.Env
import com.shroudlabs.shroud.engine.runtime.eval.EvalException
import com.shroudlabs.shroud.engine.runtime.eval.Evaluator
import com.shroudlabs.shroud.engine.runtime.eval.FontWeightValue
import com.shroudlabs.shroud.engine.runtime.eval.LambdaValue
import com.shroudlabs.shroud.engine.runtime.eval.ModifierValue
import com.shroudlabs.shroud.engine.runtime.eval.PainterValue
import com.shroudlabs.shroud.engine.runtime.eval.SpValue
import com.shroudlabs.shroud.engine.runtime.eval.TextAlignValue
import com.shroudlabs.shroud.engine.runtime.eval.TypographyValue
import com.shroudlabs.shroud.engine.runtime.eval.bindExprs

/** What a composable body needs from its surroundings. [parent] is the RowScope/ColumnScope/BoxScope, if any. */
internal data class RenderCtx(
    val host: RuntimeHost,
    val colors: ColorScheme,
    val typography: Typography,
    val parent: Any? = null,
    val depth: Int = 0,
    val insideVerticalLazy: Boolean = false,
    val insideHorizontalLazy: Boolean = false,
)

/** A call resolved outside composition, where try/catch is allowed; drawn by Shroud-owned composables. */
internal sealed interface Resolved {
    data object Empty : Resolved
    class Text(
        val text: String, val modifier: Modifier, val color: Color, val fontSize: TextUnit,
        val fontWeight: FontWeight?, val textAlign: TextAlign?, val style: TextStyle?,
    ) : Resolved
    class Button(val kind: String, val onClick: () -> Unit, val modifier: Modifier, val enabled: Boolean, val content: LambdaValue) : Resolved
    class Column(val modifier: Modifier, val arrangement: Arrangement.Vertical, val alignment: Alignment.Horizontal, val content: LambdaValue) : Resolved
    class Row(val modifier: Modifier, val arrangement: Arrangement.Horizontal, val alignment: Alignment.Vertical, val content: LambdaValue) : Resolved
    class Box(val modifier: Modifier, val alignment: Alignment, val content: LambdaValue?) : Resolved
    class Spacer(val modifier: Modifier) : Resolved
    class Card(val modifier: Modifier, val onClick: (() -> Unit)?, val content: LambdaValue) : Resolved
    class TextField(
        val outlined: Boolean, val value: String, val onValueChange: (String) -> Unit, val modifier: Modifier,
        val enabled: Boolean, val singleLine: Boolean, val label: LambdaValue?, val placeholder: LambdaValue?,
    ) : Resolved
    class Lazy(
        val vertical: Boolean, val modifier: Modifier, val verticalArrangement: Arrangement.Vertical,
        val horizontalArrangement: Arrangement.Horizontal, val entries: List<LazyEntry>,
    ) : Resolved
    class Image(val bitmap: ImageBitmap, val description: String?, val modifier: Modifier) : Resolved
    class Scaffold(val modifier: Modifier, val topBar: LambdaValue?, val bottomBar: LambdaValue?, val content: LambdaValue) : Resolved
    class TopAppBar(val title: LambdaValue, val modifier: Modifier) : Resolved
    class Block(val content: LambdaValue, val args: List<Any?>) : Resolved
    class UserFunction(val fn: FunDecl, val env: Env) : Resolved
    class Effect(val keys: List<Any?>, val body: LambdaValue) : Resolved
}

internal class LazyEntry(val content: LambdaValue, val args: List<Any?>)

internal class Resolver(private val ctx: RenderCtx, private val env: Env) {
    private val ev = Evaluator(ctx.host.program, Budget.COMPOSITION.budget(), allowStateWrites = false)

    /** The `Modifier.shroudId` of the resolved node, read by the tracker. */
    var shroudId: String? = null
        private set

    fun resolve(c: Call): Resolved {
        val name = (c.callee as? Name)?.id ?: run {
            ev.call(c, env)
            return Resolved.Empty
        }
        if (env.has(name)) {
            val fn = env.get(name, c.span) as? LambdaValue ?: throw EvalException("'$name' isn't a function", c.span)
            return Resolved.Block(fn, ev.positional(c, env))
        }
        ctx.host.program.function(name)?.let { fn ->
            if (!fn.isComposable) return Resolved.Empty.also { ev.call(c, env) }
            if (ctx.depth >= MAX_DEPTH) throw EvalException("Too many nested composables", c.span)
            return Resolved.UserFunction(fn, ev.bindFunction(fn, c, env))
        }
        if (name == Builtins.LAUNCHED_EFFECT) {
            val body = c.trailing ?: throw EvalException("LaunchedEffect needs a { } block", c.span)
            return Resolved.Effect(c.args.map { ev.eval(it.value, env) }, LambdaValue(body, env))
        }
        val params = Builtins.COMPOSABLES[name] ?: return Resolved.Empty.also { ev.call(c, env) }
        return builtin(name, Args(name, bindExprs(params, c.args, c.trailing, c.span, name), c.span))
    }

    private fun builtin(name: String, a: Args): Resolved = when (name) {
        "Text" -> Resolved.Text(
            text = a.required<String>("text", "text"),
            modifier = a.modifier(),
            color = a.typed<ColorValue>("color", "a color")?.let(ctx::color) ?: Color.Unspecified,
            fontSize = a.typed<SpValue>("fontSize", "a size like 16.sp")?.let { it.value.sp } ?: TextUnit.Unspecified,
            fontWeight = a.typed<FontWeightValue>("fontWeight", "a FontWeight")?.let { FontWeight(it.weight) },
            textAlign = a.typed<TextAlignValue>("textAlign", "a TextAlign")?.toCompose(),
            style = a.typed<TypographyValue>("style", "a text style")?.let { ctx.typography.style(it.name) },
        )
        "Button", "OutlinedButton", "TextButton" -> Resolved.Button(
            name, a.handler("onClick"), a.modifier(), a.typed<Boolean>("enabled", "true or false") ?: true, a.content(),
        )
        "Column" -> Resolved.Column(
            a.modifier(),
            a.typed<ArrangementValue>("verticalArrangement", ARR)?.vertical(a.span) ?: Arrangement.Top,
            a.typed<AlignmentValue>("horizontalAlignment", ALIGN)?.horizontal(a.span) ?: Alignment.Start,
            a.content(),
        )
        "Row" -> Resolved.Row(
            a.modifier(),
            a.typed<ArrangementValue>("horizontalArrangement", ARR)?.horizontal(a.span) ?: Arrangement.Start,
            a.typed<AlignmentValue>("verticalAlignment", ALIGN)?.vertical(a.span) ?: Alignment.Top,
            a.content(),
        )
        "Box" -> Resolved.Box(
            a.modifier(),
            a.typed<AlignmentValue>("contentAlignment", ALIGN)?.box(a.span) ?: Alignment.TopStart,
            a.typed("content", FN),
        )
        "Spacer" -> Resolved.Spacer(a.modifier())
        "Card" -> Resolved.Card(a.modifier(), if (a.has("onClick")) a.handler("onClick") else null, a.content())
        "TextField", "OutlinedTextField" -> {
            val onChange = a.required<LambdaValue>("onValueChange", FN)
            Resolved.TextField(
                outlined = name == "OutlinedTextField",
                value = a.required("value", "text"),
                onValueChange = { ctx.host.runLambda(onChange, listOf(it), a.span) },
                modifier = a.modifier(),
                enabled = a.typed<Boolean>("enabled", "true or false") ?: true,
                singleLine = a.typed<Boolean>("singleLine", "true or false") ?: false,
                label = a.typed("label", FN),
                placeholder = a.typed("placeholder", FN),
            )
        }
        "LazyColumn", "LazyRow" -> lazy(name == "LazyColumn", a)
        "Image" -> {
            val painter = a.required<PainterValue>("painter", "painterResource(Res.drawable.<name>)")
            val bitmap = ctx.host.image(painter.resource)
                ?: throw EvalException("Image '${painter.resource}' couldn't be loaded (only PNG, JPG and WebP for now)", a.span)
            Resolved.Image(bitmap, a.typed("contentDescription", "text"), a.modifier())
        }
        "Scaffold" -> Resolved.Scaffold(a.modifier(), a.typed("topBar", FN), a.typed("bottomBar", FN), a.content())
        "TopAppBar" -> Resolved.TopAppBar(a.required("title", FN), a.modifier())
        "MaterialTheme" -> Resolved.Block(a.content(), emptyList())
        else -> throw EvalException("Shroud can't preview '$name' yet", a.span)
    }

    private fun lazy(vertical: Boolean, a: Args): Resolved {
        if (if (vertical) ctx.insideVerticalLazy else ctx.insideHorizontalLazy) {
            throw EvalException("A scrolling list can't be inside another one scrolling the same way", a.span)
        }
        val content = a.content()
        val entries = mutableListOf<LazyEntry>()
        for (s in content.lambda.body) {
            val c = (s as? ExprStmt)?.expr as? Call
            val dsl = (c?.callee as? Name)?.id
            when {
                c == null || dsl !in Builtins.LAZY_DSL ->
                    throw EvalException("Only items(...) { } and item { } are allowed in a lazy list", s.span)
                dsl == "item" -> entries += LazyEntry(block(c), emptyList())
                else -> {
                    val block = block(c)
                    when (val source = c.args.singleOrNull()?.let { ev.eval(it.value, content.env) }) {
                        is Int -> repeat(source.coerceAtMost(MAX_LAZY_ITEMS + 1)) { entries += LazyEntry(block, listOf(it)) }
                        is List<*> -> source.forEach { entries += LazyEntry(block, listOf(it)) }
                        else -> throw EvalException("items needs a list or a count", c.span)
                    }
                    if (entries.size > MAX_LAZY_ITEMS) throw EvalException("Lists over $MAX_LAZY_ITEMS items can't be previewed", c.span)
                }
            }
        }
        val arrangement = a.typed<ArrangementValue>(if (vertical) "verticalArrangement" else "horizontalArrangement", ARR)
        return Resolved.Lazy(
            vertical,
            a.modifier(),
            if (vertical) arrangement?.vertical(a.span) ?: Arrangement.Top else Arrangement.Top,
            if (vertical) Arrangement.Start else arrangement?.horizontal(a.span) ?: Arrangement.Start,
            entries,
        )
    }

    private fun block(c: Call): LambdaValue {
        val body = c.trailing ?: throw EvalException("Needs a { } block", c.span)
        return LambdaValue(body, env)
    }

    private inner class Args(val name: String, private val exprs: Map<String, Expr>, val span: Span) {
        fun has(param: String) = param in exprs

        inline fun <reified T> typed(param: String, what: String): T? {
            val e = exprs[param] ?: return null
            return ev.eval(e, env) as? T ?: throw EvalException("'$param' of $name must be $what", e.span)
        }

        inline fun <reified T> required(param: String, what: String): T =
            typed<T>(param, what) ?: throw EvalException("$name needs '$param'", span)

        fun modifier(): Modifier {
            val m = typed<ModifierValue>("modifier", "a Modifier") ?: return Modifier
            shroudId = m.shroudId
            return m.toCompose(ctx, span)
        }

        fun content(): LambdaValue = required("content", "a { } block")

        fun handler(param: String): () -> Unit {
            val fn = required<LambdaValue>(param, FN)
            return { ctx.host.runLambda(fn, emptyList(), span) }
        }
    }

    companion object {
        const val MAX_DEPTH = 32
        const val MAX_LAZY_ITEMS = 10_000
        private const val FN = "a { } block"
        private const val ARR = "an Arrangement"
        private const val ALIGN = "an Alignment"
    }
}

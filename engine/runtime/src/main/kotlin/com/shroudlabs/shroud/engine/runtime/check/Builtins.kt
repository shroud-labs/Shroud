package com.shroudlabs.shroud.engine.runtime.check

/**
 * The preview subset's whitelist. The checker validates against it and the resolver implements
 * exactly these names; there is no reflection or dynamic lookup behind it (see play-policy.md).
 */
object Builtins {
    /** Composable name to its parameter names in positional order. */
    val COMPOSABLES: Map<String, List<String>> = mapOf(
        "Text" to listOf("text", "modifier", "color", "fontSize", "fontWeight", "textAlign", "style"),
        "Button" to listOf("onClick", "modifier", "enabled", "content"),
        "OutlinedButton" to listOf("onClick", "modifier", "enabled", "content"),
        "TextButton" to listOf("onClick", "modifier", "enabled", "content"),
        "Column" to listOf("modifier", "verticalArrangement", "horizontalAlignment", "content"),
        "Row" to listOf("modifier", "horizontalArrangement", "verticalAlignment", "content"),
        "Box" to listOf("modifier", "contentAlignment", "content"),
        "Spacer" to listOf("modifier"),
        "Card" to listOf("modifier", "onClick", "content"),
        "TextField" to listOf("value", "onValueChange", "modifier", "enabled", "singleLine", "label", "placeholder"),
        "OutlinedTextField" to listOf("value", "onValueChange", "modifier", "enabled", "singleLine", "label", "placeholder"),
        "LazyColumn" to listOf("modifier", "verticalArrangement", "content"),
        "LazyRow" to listOf("modifier", "horizontalArrangement", "content"),
        "Image" to listOf("painter", "contentDescription", "modifier"),
        "Scaffold" to listOf("modifier", "topBar", "bottomBar", "content"),
        "TopAppBar" to listOf("title", "modifier"),
        "MaterialTheme" to listOf("content"),
    )

    /** Composables whose arguments are any number of keys plus a trailing block. */
    const val LAUNCHED_EFFECT = "LaunchedEffect"

    /** Statements allowed inside `LazyColumn { }` / `LazyRow { }`. */
    val LAZY_DSL: Set<String> = setOf("items", "item")

    val FUNCTIONS: Set<String> = setOf(
        "listOf", "emptyList", "mutableStateOf", "remember", "error", "require", "check", "maxOf", "minOf",
        "Color", "RoundedCornerShape", "PaddingValues", "painterResource", "delay",
        "Exception", "RuntimeException", "IllegalStateException", "IllegalArgumentException",
    )

    val NAMESPACES: Set<String> = setOf(
        "Modifier", "Color", "MaterialTheme", "Arrangement", "Alignment", "FontWeight", "TextAlign", "Res",
        "CircleShape",
    )

    val MODIFIERS: Set<String> = setOf(
        "padding", "fillMaxWidth", "fillMaxHeight", "fillMaxSize", "size", "width", "height", "background",
        "clickable", "weight", "shroudId",
    )

    val COLORS: Map<String, Long> = mapOf(
        "Black" to 0xFF000000, "White" to 0xFFFFFFFF, "Red" to 0xFFFF0000, "Green" to 0xFF00FF00,
        "Blue" to 0xFF0000FF, "Yellow" to 0xFFFFFF00, "Cyan" to 0xFF00FFFF, "Magenta" to 0xFFFF00FF,
        "Gray" to 0xFF888888, "LightGray" to 0xFFCCCCCC, "DarkGray" to 0xFF444444, "Transparent" to 0x00000000,
    )

    val COLOR_ROLES: Set<String> = setOf(
        "primary", "onPrimary", "primaryContainer", "onPrimaryContainer", "secondary", "onSecondary",
        "secondaryContainer", "onSecondaryContainer", "tertiary", "onTertiary", "tertiaryContainer",
        "onTertiaryContainer", "background", "onBackground", "surface", "onSurface", "surfaceVariant",
        "onSurfaceVariant", "error", "onError", "errorContainer", "onErrorContainer", "outline",
    )

    val TYPOGRAPHY: Set<String> = setOf(
        "displayLarge", "displayMedium", "displaySmall", "headlineLarge", "headlineMedium", "headlineSmall",
        "titleLarge", "titleMedium", "titleSmall", "bodyLarge", "bodyMedium", "bodySmall", "labelLarge",
        "labelMedium", "labelSmall",
    )

    val FONT_WEIGHTS: Map<String, Int> = mapOf(
        "Thin" to 100, "Light" to 300, "Normal" to 400, "Medium" to 500, "SemiBold" to 600, "Bold" to 700,
        "Black" to 900,
    )

    val TEXT_ALIGNS: Set<String> = setOf("Start", "Center", "End", "Justify")

    val ARRANGEMENTS: Set<String> = setOf("Top", "Bottom", "Start", "End", "Center", "SpaceBetween", "SpaceAround", "SpaceEvenly")

    val ALIGNMENTS: Set<String> = setOf(
        "Start", "End", "CenterHorizontally", "Top", "Bottom", "CenterVertically", "TopStart", "TopCenter",
        "TopEnd", "CenterStart", "Center", "CenterEnd", "BottomStart", "BottomCenter", "BottomEnd",
    )
}

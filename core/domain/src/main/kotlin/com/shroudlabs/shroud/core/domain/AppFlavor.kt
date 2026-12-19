package com.shroudlabs.shroud.core.domain

// Bound per product flavor in app DI so features can gate dev-only behaviour without BuildConfig.
enum class AppFlavor { Play, Dev }

package com.shroudlabs.shroud.di

import org.koin.dsl.module

// Release builds carry no dev tools and no dev_secrets importer.
val buildTypeModule = module { }

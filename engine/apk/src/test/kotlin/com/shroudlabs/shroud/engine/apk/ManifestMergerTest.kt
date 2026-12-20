package com.shroudlabs.shroud.engine.apk

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ManifestMergerTest {
    private val values = ManifestValues("com.example.hello", "com.example.app", 26, 36, 7, "1.0")

    private val app = """
        <manifest xmlns:android="http://schemas.android.com/apk/res/android" xmlns:tools="http://schemas.android.com/tools">
            <uses-sdk android:minSdkVersion="21"/>
            <application android:label="@string/app_name">
                <activity android:name=".MainActivity" android:exported="true"/>
                <provider android:name="androidx.profileinstaller.ProfileInstallerInitializer" tools:node="remove"/>
            </application>
        </manifest>
    """.trimIndent()

    private val startup = """
        <manifest xmlns:android="http://schemas.android.com/apk/res/android" package="androidx.startup">
            <application>
                <provider android:name="androidx.startup.InitializationProvider" android:authorities="${'$'}{applicationId}.androidx-startup" android:exported="false">
                    <meta-data android:name="androidx.emoji2.text.EmojiCompatInitializer" android:value="androidx.startup"/>
                </provider>
            </application>
        </manifest>
    """.trimIndent()

    private val lifecycle = """
        <manifest xmlns:android="http://schemas.android.com/apk/res/android" xmlns:tools="http://schemas.android.com/tools" package="androidx.lifecycle.process">
            <uses-permission android:name="android.permission.INTERNET"/>
            <application>
                <provider android:name="androidx.startup.InitializationProvider" android:authorities="${'$'}{applicationId}.androidx-startup" tools:node="merge">
                    <meta-data android:name="androidx.lifecycle.ProcessLifecycleInitializer" android:value="androidx.startup"/>
                </provider>
                <receiver android:name=".Local"/>
                <provider android:name="androidx.profileinstaller.ProfileInstallerInitializer"/>
            </application>
        </manifest>
    """.trimIndent()

    @Test
    fun mergesLibraryComponentsAndFillsValues() {
        val merged = ManifestMerger.merge(app, listOf(startup, lifecycle), values)
        assertTrue("package=\"com.example.hello\"" in merged)
        assertTrue("android:versionCode=\"7\"" in merged)
        assertTrue("android:minSdkVersion=\"26\"" in merged)
        assertFalse("minSdkVersion=\"21\"" in merged)
        assertEquals(1, Regex("androidx.startup.InitializationProvider").findAll(merged).count())
        assertTrue("EmojiCompatInitializer" in merged && "ProcessLifecycleInitializer" in merged)
        assertTrue("com.example.app.androidx-startup" in merged)
        assertTrue("android:name=\"androidx.lifecycle.process.Local\"" in merged)
        assertTrue("android.permission.INTERNET" in merged)
    }

    @Test
    fun appRemovesLibraryComponentAndToolsAttributesAreDropped() {
        val merged = ManifestMerger.merge(app, listOf(lifecycle), values)
        assertFalse("ProfileInstallerInitializer" in merged)
        assertFalse("tools:" in merged)
    }
}

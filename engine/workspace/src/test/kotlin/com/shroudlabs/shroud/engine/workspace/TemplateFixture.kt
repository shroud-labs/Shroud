package com.shroudlabs.shroud.engine.workspace

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A minimal copy of the Hello World template's files that bootstrap touches. */
object TemplateFixture {
    const val PREFIX = "shroud-template-hello-main/"
    const val COMMIT = "55407d1e04099070825fb37999580abd377a7e88"

    val SHROUD_YAML = """
        # Read by the Shroud app. Keep this file at the repository root.
        version: 1

        # Interpreter subset the previewed files must stay inside.
        subset: 0

        preview:
          file: composeApp/src/commonMain/kotlin/com/shroudlabs/hello/home/HomeContent.kt
          entry: HomePreview

        api:
          specs:
            - api/*.yaml
    """.trimIndent()

    val files: Map<String, String> = mapOf(
        "README.md" to "# Hello\n\nMade with Shroud.\n",
        "CLAUDE.md" to "# Hello (made with Shroud)\n\ncomposeApp/src/commonMain/kotlin/com/shroudlabs/hello/\n",
        "shroud.yaml" to SHROUD_YAML,
        "settings.gradle.kts" to "rootProject.name = \"shroud-template-hello\"\ninclude(\":composeApp\")\n",
        "gradlew" to "#!/bin/sh\necho gradle\n",
        "composeApp/build.gradle.kts" to "kotlin { android { namespace = \"com.shroudlabs.hello.shared\" } }\n",
        "composeApp/src/commonMain/kotlin/com/shroudlabs/hello/App.kt" to
            "package com.shroudlabs.hello\n\nimport com.shroudlabs.hello.designsystem.HelloTheme\n",
        "composeApp/src/commonMain/kotlin/com/shroudlabs/hello/home/HomeContent.kt" to
            "package com.shroudlabs.hello.home\n\n@Composable\nfun HomePreview() {\n    HomeContent(title = \"Hello, World!\")\n}\n",
        "composeApp/src/iosMain/kotlin/com/shroudlabs/hello/MainViewController.kt" to "package com.shroudlabs.hello\n",
        "androidApp/build.gradle.kts" to
            "android {\n    namespace = \"com.shroudlabs.hello\"\n    defaultConfig { applicationId = \"com.shroudlabs.hello\" }\n}\n",
        "androidApp/src/main/kotlin/com/shroudlabs/hello/MainActivity.kt" to "package com.shroudlabs.hello\n",
        "androidApp/src/main/res/values/strings.xml" to
            "<resources>\n    <string name=\"app_name\">Hello</string>\n</resources>\n",
        "iosApp/Configuration/Config.xcconfig" to "PRODUCT_NAME=Hello\nPRODUCT_BUNDLE_IDENTIFIER=com.shroudlabs.hello\n",
        "iosApp/iosApp/Info.plist" to
            "<dict>\n\t<key>CFBundleDisplayName</key>\n\t<string>\$(PRODUCT_NAME)</string>\n</dict>\n",
        "api/README.md" to "Specs go here.\n",
    )

    fun zip(
        target: File,
        entries: Map<String, String> = files.mapKeys { PREFIX + it.key },
        modes: Map<String, Int> = mapOf(PREFIX + "gradlew" to 0b111_101_101),
        comment: String? = COMMIT,
    ): File {
        ZipOutputStream(target.outputStream()).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
            comment?.let(zip::setComment)
        }
        if (modes.isNotEmpty()) setUnixModes(target, modes)
        return target
    }

    /** ZipOutputStream can't write Unix modes, so patch the central directory headers. */
    private fun setUnixModes(file: File, modes: Map<String, Int>) {
        val bytes = file.readBytes()
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var i = 0
        while (i + 46 <= bytes.size) {
            if (buffer.getInt(i) == 0x02014b50) {
                val nameLength = buffer.getShort(i + 28).toInt() and 0xFFFF
                val name = String(bytes, i + 46, nameLength)
                bytes[i + 5] = 3
                val type = if (name.endsWith("/")) 0x4000 else 0x8000
                val mode = modes[name]?.let { if (it and 0xF000 == 0) it or type else it } ?: (type or 0b110_100_100)
                buffer.putInt(i + 38, mode shl 16)
                i += 46 + nameLength
            } else {
                i++
            }
        }
        file.writeBytes(bytes)
    }
}

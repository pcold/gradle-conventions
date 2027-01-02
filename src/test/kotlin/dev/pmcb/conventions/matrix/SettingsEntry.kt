package dev.pmcb.conventions.matrix

import dev.pmcb.conventions.harness.MatrixEntry
import dev.pmcb.conventions.harness.PluginUnderTest

class SettingsEntry : MatrixEntry {
    private val belowFloor = listOf(
        "com.google.guava:guava:31.1-jre",
        "org.freemarker:freemarker:2.3.32",
        "com.fasterxml.jackson.core:jackson-databind:2.11.4",
        "com.fasterxml.jackson.core:jackson-databind:2.14.2",
    )
    private val forced = belowFloor + listOf(
        "com.fasterxml.jackson.core:jackson-annotations:2.21",
        "ch.qos.logback:logback-classic:1.3.14",
        "ch.qos.logback:logback-core:1.3.14",
    )

    override val plugin = PluginUnderTest(
        "dev.pmcb.conventions.settings",
        appliesToSettings = true,
        dependencyScripts = listOf(
            "plugins { alias(conventions.plugins.node.gradle) }",
            """
            plugins { alias(conventions.plugins.kotlin.jvm) }
            dependencies {
                implementation(conventions.kotlinx.coroutines.debug)
                implementation("org.slf4j:slf4j-api:2.0.17")
            }
            """.trimIndent(),
            forced.withIndex().joinToString("\n") { (index, module) ->
                "dependencies.add(configurations.create(\"forced$index\").name, \"$module\")"
            },
        ) + (belowFloor + "com.fasterxml.jackson.core:jackson-databind:2.23.0").map {
            "buildscript {\n    repositories { mavenCentral() }\n    dependencies { classpath(\"$it\") }\n}"
        },
    )
}

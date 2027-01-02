package dev.pmcb.conventions

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import kotlin.io.path.appendText

class TestingSharedConfigTest : TestingFixture() {
    @Test
    fun rejectsAnotherProjectConfig() {
        writeModule()
        write("src/test/kotlin/OtherConfig.kt", "package sample\nclass OtherConfig : io.kotest.core.config.AbstractProjectConfig()\n")
        assertFails("The shared Kotest configuration is enabled, so remove [sample.OtherConfig]", "test")
        writeModule("testConventions { sharedKotestConfigEnabled = false }")
        assertFalse(build("test").output.contains("KOTEST_ORDER_SEED"))
    }

    @Test
    fun rejectsAProjectConfigFromADependency() {
        writeModule("dependencies { testImplementation(project(\":support\")) }")
        projectDir.resolve("settings.gradle.kts").appendText("include(\"support\")\n")
        val support = "plugins { id(\"dev.pmcb.conventions.kotlin-jvm\") }\nkotlinJvm { javaVersion = 21 }\n"
        write("support/build.gradle.kts", support + "dependencies { api(conventions.kotest.runner.junit5) }\n")
        val base = "abstract class BaseConfig : io.kotest.core.config.AbstractProjectConfig()"
        write("support/src/main/kotlin/SupportConfig.kt", "package support\n$base\nclass SupportConfig : BaseConfig()\n")
        assertFails("The shared Kotest configuration is enabled, so remove [support.SupportConfig]", "test")
        write("support/src/main/resources/kotest.properties", "kotest.framework.config.fqn=support.SupportConfig\n")
        assertFails("support.jar!/kotest.properties or set sharedKotestConfigEnabled to false.", "test")
    }

    @Test
    fun rejectsAConfigNamedInKotestProperties() {
        writeModule()
        write("src/test/resources/kotest.properties", "#kotest.framework.config.fqn=sample.OtherConfig\n")
        build("test")
        write("src/test/resources/kotest.properties", "kotest.framework.config.fqn=sample.OtherConfig\n")
        assertFails("Remove kotest.framework.config.fqn from ", "test")
    }
}

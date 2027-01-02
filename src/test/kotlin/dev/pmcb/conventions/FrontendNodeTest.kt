package dev.pmcb.conventions

import dev.pmcb.conventions.harness.ConsumerBuild
import dev.pmcb.conventions.harness.PinnedCheckout
import dev.pmcb.conventions.harness.catalogVersion
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.io.path.deleteIfExists

class FrontendNodeTest : FrontendFixture() {
    @Test
    fun keepsSettingsRepositoriesInKotlinModule() {
        write("gradle.properties", "conventions.version=${PinnedCheckout.VERSION}\n")
        write("src/main/kotlin/Greeting.kt", "val greeting = listOf(1).map { it + 1 }\n")
        write(
            "build.gradle.kts",
            """
            plugins {
                alias(conventions.plugins.kotlin.jvm)
                alias(conventions.plugins.node.gradle)
                id("dev.pmcb.conventions.kotlin-jvm")
                id("dev.pmcb.conventions.frontend")
            }
            kotlinJvm { javaVersion = 21 }
            """.trimIndent(),
        )
        listOf("PREFER_PROJECT", "PREFER_SETTINGS", "FAIL_ON_PROJECT_REPOS").forEach { mode ->
            write(
                "settings.gradle.kts",
                """
                pluginManagement {
                    includeBuild("${PinnedCheckout.path}")
                    repositories { gradlePluginPortal() }
                }
                plugins { id("dev.pmcb.conventions.settings") }
                dependencyResolutionManagement {
                    repositoriesMode = RepositoriesMode.$mode
                    repositories { mavenCentral() }
                }
                """.trimIndent(),
            )
            listOf(".gradle", "build").forEach { projectDir.resolve(it).toFile().deleteRecursively() }
            val result = ConsumerBuild(projectDir).succeedsOnce("compileKotlin", "uiLint")
            listOf("nodeSetup", "compileKotlin", "uiLint").forEach { result.assertOutcome(it, TaskOutcome.SUCCESS) }
        }
    }

    @Test
    fun downloadsNodeBesideProjectRepositories() {
        declareSettingsRepositories("repositories { mavenCentral() }")
        writeBuild("repositories { mavenCentral() }")
        build("uiInstall").assertOutcome("nodeSetup", TaskOutcome.SUCCESS)
    }

    @Test
    fun downloadsNodeWhenOnlySettingsMayDeclareRepositories() {
        declareSettingsRepositories("repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS")
        build("uiInstall").assertOutcome("nodeSetup", TaskOutcome.SUCCESS)
    }

    @Test
    fun rejectsNodeMirrorOutsideSettingsRepositories() {
        declareSettingsRepositories("repositories { mavenCentral() }")
        val mirror = "node { distBaseUrl = \"https://example.com/node\" }"
        writeBuild(mirror)
        consumer.fails("cannot be changed any further", "help")

        write(
            "build.gradle.kts",
            """
            plugins {
                alias(conventions.plugins.node.gradle)
                id("dev.pmcb.conventions.frontend") apply false
            }
            $mirror
            apply(plugin = "dev.pmcb.conventions.frontend")
            """.trimIndent(),
        )
        consumer.fails("Declare the Node mirror as a repository in the settings file", "help")
    }

    @Test
    fun sharesNodeAndInstallWithOtherTasks() {
        val version = catalogVersion("node-v22-floor")
        writeBuild(
            """
            frontend { nodeVersion = "$version" }
            node { npmVersion = "11.0.0" }
            tasks.register<Exec>("printVersion") {
                val node = frontend.nodeExecutable
                inputs.property("node", node)
                commandLine("echo")
                doFirst { commandLine(node.get(), "--version") }
            }
            """.trimIndent(),
        )
        val manifest = read("ui/package.json")
        write("ui/package.json", manifest.replace("checks lint", "node --version && npm --version"))
        val versions = build("uiLint").output
        assertTrue(versions.contains(Regex("(?m)^v${Regex.escape(version)}\n11\\.0\\.0$")), versions)

        val result = build("printVersion")
        assertTrue(result.output.contains("v$version"), result.output)
        assertEquals(1, result.tasks.count { it.path == ":nodeSetup" })
        assertEquals(1, result.tasks.count { it.path == ":uiInstall" })
        assertNull(result.task(":npmInstall"))
    }

    @Test
    fun passesGradleProxyAndExtraArgumentsToNpm() {
        writeBuild("tasks.named<Exec>(\"uiLint\") { args(\"--\", \"extra\") }")
        val print = "node -p \\\"[process.env.HTTPS_PROXY, process.env.NO_PROXY, process.argv[1]].join(' ')\\\""
        write("ui/package.json", read("ui/package.json").replace("checks lint", print))
        val proxy = listOf("proxyHost=proxy.example", "proxyPort=3128", "proxyUser=user", "proxyPassword=p@ss ").map { "-Dhttps.$it" }
        val inherited = System.getenv().keys.filter { it.contains("proxy", ignoreCase = true) }.toSet()
        mapOf(
            mapOf("GOPROXY" to "direct") to "http://user:p%40ss@proxy.example:3128 localhost,.example.com,127.0.0.1,[::1] extra",
            mapOf("NO_PROXY" to "internal.example") to "http://user:p%40ss@proxy.example:3128 internal.example extra",
            mapOf("HTTPS_PROXY" to "http://own.example") to "http://own.example  extra",
        ).forEach { (environment, expected) ->
            val output = ConsumerBuild(projectDir, injectPlugins = true, environment = environment, unsetVariables = inherited)
                .succeedsOnce("uiLint", "--rerun", "-Dhttp.nonProxyHosts=localhost|*.Example.com", *proxy.toTypedArray()).output
            assertTrue(output.contains(expected), output)
        }
    }

    @Test
    fun followsGradleProxyRules() {
        val print = "node -p \\\"[process.env.HTTP_PROXY ?? 'direct', process.env.HTTPS_PROXY ?? 'direct'].join(' ')\\\""
        write("ui/package.json", read("ui/package.json").replace("checks lint", print))
        val inherited = System.getenv().keys.filter { it.contains("proxy", ignoreCase = true) }.toSet()
        listOf(
            listOf("http.proxyHost=plain.example", "https.proxyHost=secure.example")
                to "http://plain.example:80 http://secure.example:443",
            listOf("http.proxyHost=plain.example", "http.proxyPort=", "https.proxyHost=secure.example", "https.proxyPort=none")
                to "http://plain.example:80 http://secure.example:443",
            listOf("http.proxyHost=2001:db8::1", "https.proxyHost=secure.example", "https.proxyPort=0")
                to "http://[2001:db8::1]:80 http://secure.example:443",
            listOf("http.proxyHost=plain.example", "https.proxyHost=secure.example", "http.nonProxyHosts=*") to "direct direct",
        ).forEach { (properties, expected) ->
            val output = ConsumerBuild(projectDir, injectPlugins = true, unsetVariables = inherited)
                .succeedsOnce("uiLint", "--rerun", *properties.map { "-D$it" }.toTypedArray()).output
            assertTrue(output.contains("\n$expected\n"), "$properties\n$output")
        }
    }

    @Test
    fun requiresTaskPrefixForSecondModule() {
        write("settings.gradle.kts", read("settings.gradle.kts") + "\ninclude(\"admin\")\n")
        write("admin/build.gradle.kts", read("build.gradle.kts"))
        copyFrontend("admin/ui")
        consumer.fails("Projects : and :admin register front-end tasks with the same names.", "help")

        write("admin/gradle.properties", "conventions.frontend.taskPrefix=admin\n")
        val result = consumer.succeeds("check")
        result.assertOutcome("uiLint", TaskOutcome.SUCCESS)
        result.assertOutcome("admin:adminUiLint", TaskOutcome.SUCCESS)
        assertFalse(result.tasks.any { it.path == ":admin:uiLint" })
    }

    @Test
    fun supportsModulesWithDifferentPluginBlocks() {
        val checkout = PinnedCheckout.path
        write("gradle.properties", "conventions.version=${PinnedCheckout.VERSION}\n")
        write("build.gradle.kts", "")
        val kotlin = listOf("alias(conventions.plugins.kotlin.jvm)", "id(\"dev.pmcb.conventions.kotlin-jvm\")")
        val frontend = listOf("alias(conventions.plugins.node.gradle)", "id(\"dev.pmcb.conventions.frontend\")")
        mapOf("app" to kotlin + frontend, "admin" to frontend, "site" to frontend.reversed()).forEach { (module, plugins) ->
            write("$module/build.gradle.kts", "plugins {\n${plugins.joinToString("\n")}\n}\n")
            copyFrontend("$module/ui")
        }
        val lint = arrayOf("uiLint", "adminUiLint", "siteUiLint")
        val importedCatalog = """
            dependencyResolutionManagement.versionCatalogs.create("conventions") {
                from(files("$checkout/gradle/conventions.versions.toml"))
                version("gradle-conventions", "${PinnedCheckout.VERSION}")
            }
        """.trimIndent()
        listOf("plugins { id(\"dev.pmcb.conventions.settings\") }", importedCatalog).forEach { catalog ->
            write(
                "settings.gradle.kts",
                """
                pluginManagement {
                    includeBuild("$checkout")
                    repositories { gradlePluginPortal() }
                }
                """.trimIndent() + "\n$catalog\ninclude(\"app\", \"admin\", \"site\")\n",
            )
            listOf("app", "admin", "site").forEach { projectDir.resolve("$it/build").toFile().deleteRecursively() }
            listOf("admin", "site").forEach { projectDir.resolve("$it/gradle.properties").deleteIfExists() }
            ConsumerBuild(projectDir).fails("register front-end tasks with the same names.", *lint)
            listOf("admin", "site").forEach { write("$it/gradle.properties", "conventions.frontend.taskPrefix=$it\n") }
            val result = ConsumerBuild(projectDir).succeeds(*lint)
            listOf("app:uiLint", "admin:adminUiLint", "site:siteUiLint").forEach { result.assertOutcome(it, TaskOutcome.SUCCESS) }
        }
    }

    private fun declareSettingsRepositories(content: String) {
        val settings = read("settings.gradle.kts")
        write("settings.gradle.kts", "$settings\ndependencyResolutionManagement { $content }\n")
    }
}

package conventions

import conventions.harness.ConsumerBuild
import conventions.harness.PinnedCheckout
import conventions.harness.WarmTestKit
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

@ExtendWith(WarmTestKit::class)
class JooqPluginTest {
    @TempDir
    lateinit var tempDir: Path

    private val home: Path by lazy { tempDir.resolve("home").createDirectories() }

    @Test
    fun generatesClassesOnceForEveryCheckout() {
        val first = writeCheckout("first")
        val generated = build(first, "compileKotlin")
        assertEquals(TaskOutcome.SUCCESS, generated.task(GENERATE)!!.outcome, generated.output)
        assertEquals(TaskOutcome.SUCCESS, generated.task(":database:compileKotlin")!!.outcome, generated.output)
        val classes = first.resolve("database/build/generated/jooq/sample/jooq")
        assertTrue(classes.resolve("tables/Widget.kt").exists())
        assertFalse(classes.resolve("tables/FlywaySchemaHistory.kt").exists())

        val second = writeCheckout("nested/second", "includeBuild(\"${PinnedCheckout.path}\")")
        writeModule(second, "$required\npostgresPortRange = \"20000-29999\"")
        val cached = ConsumerBuild(second, buildCache = true).succeeds("compileKotlin")
        assertEquals(TaskOutcome.FROM_CACHE, cached.task(GENERATE)!!.outcome, cached.output)

        writeCheckout("nested/second")
        val options = "packageName = \"sample.other\"\nflywaySchema = \"history\"\npostgresPortRange = \"20000-29999\""
        writeModule(second, "$required\n$options")
        write(second, "database/db/migration/V2__audit.sql", "create table audit (id int primary key);")
        val changed = build(second, "generateJooq")
        assertEquals(TaskOutcome.SUCCESS, changed.task(GENERATE)!!.outcome, changed.output)
        val tables = second.resolve("database/build/generated/jooq/sample/other/tables")
        assertTrue(tables.resolve("Widget.kt").exists())
        assertFalse(tables.resolve("Audit.kt").exists())
        assertFalse(second.resolve("database/build/generated/jooq/sample/jooq").exists())
    }

    @Test
    fun failsWhenARequiredInputIsMissing() {
        val checkout = writeCheckout("consumer")
        required.lines().forEach { line ->
            writeModule(checkout, required.lines().minus(line).joinToString("\n"))
            assertFails(checkout, "Set ${line.substringBefore(" =")} in the jooqConventions block of project ':database'.", "help")
        }
        writeModule(checkout, "")
        assertFails(checkout, "Set migrationsDirectory, schemaName, packageName in the jooqConventions block", "help")
    }

    @Test
    fun failsWhenNothingCanBeGenerated() {
        val checkout = writeCheckout("consumer")
        writeModule(checkout, "$required\npostgresPortRange = \"many\"")
        assertFails(checkout, "invalid port specification: \\\"many\\\"", "generateJooq")
        writeModule(checkout, required.replace("\"sample\"", "\"other\""))
        assertFails(checkout, "The migrations create nothing to generate in the schema other.", "generateJooq")
        writeModule(checkout, required)
        write(checkout, "database/db/migration/V2_note.sql", "select 1;")
        assertFails(checkout, "V2_note.sql", "generateJooq")
        checkout.resolve("database/db/migration/V2_note.sql").deleteExisting()
        checkout.resolve("database/$MIGRATION").deleteExisting()
        write(checkout, "database/db/migration/notes.txt", "none")
        assertFails(checkout, "The migrations directory db/migration has no migrations.", "generateJooq")
    }

    @Test
    fun sharesContainerSettingsWithTests() {
        val checkout = writeCheckout("consumer")
        val resource = checkout.resolve("database/build/resources/test/conventions/postgres.properties")
        build(checkout, "processTestResources")
        assertEquals(setOf("image=library/postgres\\:18-alpine", "portRange="), settings(resource))
        writeModule(checkout, "$required\npostgresImage = \"postgres:17\"\npostgresPortRange = \"20000-29999\"")
        build(checkout, "processTestResources")
        assertEquals(setOf("image=postgres\\:17", "portRange=20000-29999"), settings(resource))

        writeModule(checkout, required, DOCKER_API)
        assertDescribes(checkout, "settings mirror.gcr.io/ 9.99 properties []", actions = true)
        assertDescribes(checkout, "settings null 9.99 properties []", actions = false)
        val testing = """
            plugins.apply("conventions.testing")
            configure<conventions.TestConventionsExtension> {
                testcontainersEnabled = true
                testcontainersImagePrefix = "registry.example/"
            }
        """
        writeModule(checkout, required, testing.trimIndent() + "\n" + DOCKER_API)
        assertDescribes(checkout, "settings registry.example/ 9.99 properties []", actions = true)

        write(home, "Library/Containers/com.docker.docker/Data/docker.raw.sock", "")
        writeModule(checkout, required, testing.trimIndent())
        assertDescribes(checkout, "settings registry.example/ 1.44 properties []", actions = true)
        val prefix = "testcontainersImagePrefix = \"registry.example/\""
        val never = "testcontainersMirrorMode = TestcontainersMirrorMode.NEVER"
        writeModule(checkout, required, testing.trimIndent().replace(prefix, never))
        assertDescribes(checkout, "settings null 1.44 properties []", actions = true)
    }

    @Test
    fun excludesGeneratedClassesFromCoverage() {
        val checkout = writeCheckout("consumer", "includeBuild(\"${PinnedCheckout.path}\")")
        write(checkout, "gradle.properties", "conventions.version=0.1.0\norg.gradle.jvmargs=-Xmx1g")
        writeModule(checkout, required, plugins = "alias(conventions.plugins.kover)\nid(\"conventions.coverage\")")
        ConsumerBuild(checkout, toleratedDeprecations = CoverageFixture.KOVER_DEPRECATIONS).succeeds("koverXmlReport")
        val report = checkout.resolve("database/build/reports/kover/report.xml").readText()
        assertTrue(report.contains("<class name=\"sample/WidgetsKt\""), report)
        assertFalse(report.contains("<package name=\"sample/jooq"), report)
    }

    private fun assertDescribes(checkout: Path, settings: String, actions: Boolean) {
        val output = ConsumerBuild(
            checkout,
            injectPlugins = true,
            environment = mapOf("GITHUB_ACTIONS" to actions.toString()),
            alwaysRuns = mapOf("describe" to "It prints values and has no outputs."),
            unsetVariables = setOf("TESTCONTAINERS_HUB_IMAGE_NAME_PREFIX", "DOCKER_HOST"),
        ).succeeds("describe", "-Duser.home=$home").output
        assertTrue(output.contains(settings), output)
    }

    private fun settings(file: Path): Set<String> = file.readText().lines().filter { it.isNotBlank() }.toSet()

    private fun writeCheckout(name: String, pluginSource: String = ""): Path {
        val checkout = tempDir.resolve(name)
        write(checkout, "gradle.properties", "conventions.version=0.1.0\norg.gradle.jvmargs=-Xmx1g\nkotlin.internal.collectFUSMetrics=false")
        write(
            checkout,
            "settings.gradle.kts",
            """
            pluginManagement {
                $pluginSource
                repositories { gradlePluginPortal() }
            }
            plugins { id("conventions.settings") }
            buildCache { local { directory = file("${tempDir.resolve("build-cache")}") } }
            rootProject.name = "sample"
            include("database")
            """,
        )
        write(checkout, "database/$MIGRATION", migration)
        write(checkout, "database/src/main/kotlin/Widgets.kt", widgets)
        writeModule(checkout, required)
        return checkout
    }

    private fun writeModule(checkout: Path, settings: String, extra: String = "", plugins: String = "") = write(
        checkout,
        "database/build.gradle.kts",
        """
        import conventions.TestcontainersMirrorMode
        plugins {
            alias(conventions.plugins.kotlin.jvm)
            id("conventions.kotlin-jvm")
            id("conventions.jooq")
            $plugins
        }
        kotlinJvm {
            javaVersion = 21
            explicitApi()
        }
        dependencies { implementation(conventions.bundles.jooq) }
        tasks.register("describe") {
            val line = tasks.generateJooq.map {
                val values = listOf("TESTCONTAINERS_HUB_IMAGE_NAME_PREFIX", "api.version").map(it.environment::get)
                "settings " + values.joinToString(" ") + " properties " + it.systemProperties.keys
            }
            doLast { println(line.get()) }
        }
        """.trimIndent() + "\njooqConventions {\n$settings\n}\n$extra",
    )

    private fun write(checkout: Path, path: String, text: String) {
        val file = checkout.resolve(path)
        file.parent.createDirectories()
        file.writeText(text.trimIndent() + "\n")
    }

    private fun build(checkout: Path, vararg arguments: String): BuildResult =
        ConsumerBuild(checkout, injectPlugins = true, buildCache = true).succeeds(*arguments)

    private fun assertFails(checkout: Path, message: String, vararg arguments: String) {
        ConsumerBuild(checkout, injectPlugins = true).fails(message, *arguments)
    }

    private companion object {
        const val GENERATE = ":database:generateJooq"
        const val MIGRATION = "db/migration/V1__widget.sql"
        const val DOCKER_API = "tasks.generateJooq { systemProperty(\"api.version\", \"9.99\") }"
        val required = """
            migrationsDirectory = layout.projectDirectory.dir("db/migration")
            schemaName = "sample"
            packageName = "sample.jooq"
        """.trimIndent()
        val migration = """
            create schema if not exists sample;
            create table sample.widget (id uuid primary key, label text not null, note text);
        """
        val widgets = """
            package sample
            import sample.jooq.tables.records.WidgetRecord
            import sample.jooq.tables.references.WIDGET
            import sample.jooq.tables.pojos.Widget
            public fun label(record: WidgetRecord): String = record.label
            public fun rename(widget: Widget, label: String): Widget = widget.copy(label = label)
            public fun length(widget: Widget): Int = widget.label.length + (widget.note?.length ?: 0)
            public val table: org.jooq.TableField<WidgetRecord, String?> = WIDGET.LABEL
        """
    }
}

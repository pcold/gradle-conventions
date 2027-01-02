package dev.pmcb.conventions

import dev.pmcb.conventions.harness.ConsumerBuild
import dev.pmcb.conventions.harness.WarmTestKit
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
class SchemaDumpTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun verifiesTheTrackedDump() {
        val checkout = writeCheckout("consumer", TRACKED)
        val tracked = checkout.resolve("database/db/latest.sql")
        val updated = build(checkout, "updateSchemaDump", "check")
        assertEquals(TaskOutcome.SUCCESS, updated.task(":database:checkSchemaDump")!!.outcome, updated.output)
        val dump = tracked.readText()
        assertTrue(dump.startsWith("--\n-- $DEFAULT_HEADER\n--\n\n\\restrict schemadump\n"), dump)
        assertTrue(dump.endsWith("\n\\unrestrict schemadump\n"), dump)
        listOf(
            "CREATE TABLE sample.widget (",
            "CREATE TABLE audit.entry (",
            "CREATE POLICY own_widgets ON sample.widget",
            "ALTER TABLE sample.widget ENABLE ROW LEVEL SECURITY;",
            "GRANT SELECT ON TABLE sample.widget TO reader;",
            BANNER_IN_FUNCTION,
        ).forEach { assertTrue(dump.contains(it), "$it is not in\n$dump") }
        listOf("OWNER TO", "flyway_schema_history", "-- Dumped by", "-- PostgreSQL database dump\n").forEach {
            assertFalse(dump.contains(it), "$it is in\n$dump")
        }

        tracked.writeText(dump.replace("\n", "\r\n"))
        build(checkout, "checkSchemaDump")

        val second = writeCheckout("nested/second", TRACKED)
        val cached = build(second, "updateSchemaDump")
        assertEquals(TaskOutcome.FROM_CACHE, cached.task(GENERATE)!!.outcome, cached.output)
        assertEquals(dump, second.resolve("database/db/latest.sql").readText())

        write(checkout, "database/db/migration/V2__part.sql", "create table sample.part (\n    id integer,\n    name text\n);")
        val stale = fails(checkout, "does not match the migrations. $REMEDY", "check")
        listOf("+CREATE TABLE sample.part (", "+    id integer,", "+    name text", "+);").forEach {
            assertTrue(stale.lines().contains(it), "$it is not in\n$stale")
        }
        assertFalse(stale.contains("more lines"), stale)
        writeModule(checkout, "$TRACKED\nschemaDumpDiffLimit = 2")
        val bounded = fails(checkout, "more lines", "checkSchemaDump")
        assertFalse(bounded.contains("+CREATE TABLE sample.part ("), bounded)

        tracked.deleteExisting()
        fails(checkout, "latest.sql is missing. $REMEDY", "check")
        build(checkout, "updateSchemaDump", "checkSchemaDump")
    }

    @Test
    fun customizesTheDump() {
        val checkout = writeCheckout("consumer", TRACKED)
        build(checkout, "generateSchemaDump")
        val options = """
            $TRACKED
            flywaySchema = "History"
            schemaDumpHeader = "First line\n\nLast line"
            schemaDumpRestrictKey = "custom"
        """.trimIndent()
        writeModule(checkout, options)
        build(checkout, "updateSchemaDump")
        val dump = checkout.resolve("database/db/latest.sql").readText()
        assertTrue(dump.startsWith("--\n-- First line\n--\n-- Last line\n--\n\n\\restrict custom\n"), dump)
        assertFalse(dump.contains("flyway_schema_history"), dump)

        writeModule(checkout, "$options\nexcludeFlywayHistory = false")
        fails(checkout, "+CREATE TABLE \"History\".flyway_schema_history (", "checkSchemaDump")

        writeModule(checkout, "$TRACKED\npostgresImage = \"Invalid\"")
        fails(checkout, "Invalid", "generateSchemaDump")
        writeModule(checkout, "$TRACKED\nschemaDumpRestrictKey = \"not valid\"")
        fails(checkout, "pg_dump failed with exit code 1", "generateSchemaDump")
    }

    @Test
    fun isOptional() {
        val checkout = writeCheckout("consumer", "")
        listOf("", "$TRACKED\nschemaDumpEnabled = false").forEach {
            writeModule(checkout, it)
            val output = ConsumerBuild(checkout, injectPlugins = true).succeedsOnce("check", "--dry-run").output
            assertFalse(output.contains("SchemaDump"), output)
        }
        writeModule(checkout, "schemaDumpEnabled = true")
        fails(checkout, "Set schemaDumpFile in the jooqConventions block of project ':database'.", "help")
        assertFalse(checkout.resolve("database/db/latest.sql").exists())
    }

    private fun writeCheckout(name: String, settings: String): Path {
        val checkout = tempDir.resolve(name)
        write(checkout, "gradle.properties", "conventions.version=0.1.0\ndaemonHeapFloor=640m\norg.gradle.jvmargs=-Xmx640m\nkotlin.internal.collectFUSMetrics=false")
        write(
            checkout,
            "settings.gradle.kts",
            """
            pluginManagement { repositories { gradlePluginPortal() } }
            plugins { id("dev.pmcb.conventions.settings") }
            buildCache { local { directory = file("${tempDir.resolve("build-cache")}") } }
            rootProject.name = "sample"
            include("database")
            """,
        )
        write(checkout, "database/db/migration/V1__widget.sql", migration)
        writeModule(checkout, settings)
        return checkout
    }

    private fun writeModule(checkout: Path, settings: String) = write(
        checkout,
        "database/build.gradle.kts",
        """
        plugins {
            alias(conventions.plugins.kotlin.jvm)
            id("dev.pmcb.conventions.kotlin-jvm")
            id("dev.pmcb.conventions.jooq")
        }
        kotlinJvm { javaVersion = 21 }
        dependencies { implementation(conventions.bundles.jooq) }
        jooqConventions {
            migrationsDirectory = layout.projectDirectory.dir("db/migration")
            schemaName = "sample"
            packageName = "sample.jooq"
        """.trimIndent() + "\n$settings\n}",
    )

    private fun write(checkout: Path, path: String, text: String) {
        val file = checkout.resolve(path)
        file.parent.createDirectories()
        file.writeText(text.trimIndent() + "\n")
    }

    private fun build(checkout: Path, vararg arguments: String): BuildResult =
        ConsumerBuild(checkout, injectPlugins = true, buildCache = true, alwaysRuns = heapCheck.filterKeys { "check" in arguments })
            .succeeds(*arguments)

    private fun fails(checkout: Path, message: String, vararg arguments: String): String =
        ConsumerBuild(checkout, injectPlugins = true, buildCache = true).fails(message, *arguments).output

    private companion object {
        const val GENERATE = ":database:generateSchemaDump"
        const val TRACKED = "schemaDumpFile = layout.projectDirectory.file(\"db/latest.sql\")"
        const val REMEDY = "Run ./gradlew :database:updateSchemaDump and commit the file."
        const val DEFAULT_HEADER = "Generated from the migrations by the updateSchemaDump task. Do not edit."
        const val BANNER_IN_FUNCTION = "-- Dumped from database version 1"
        val heapCheck = mapOf("checkDaemonHeap" to "It reads the running daemon.", "check" to "It depends on checkDaemonHeap.")
        val migration = """
            create schema if not exists sample;
            create schema audit;
            create role reader;
            create table sample.widget (
                id integer,
                name text
            );
            create table audit.entry (id integer);
            alter table sample.widget enable row level security;
            create policy own_widgets on sample.widget for select to reader using (name = current_user);
            grant select on sample.widget to reader;
            create function audit.note() returns integer language sql as '
            $BANNER_IN_FUNCTION
            select 1';
        """
    }
}

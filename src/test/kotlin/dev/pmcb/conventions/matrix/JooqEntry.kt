package dev.pmcb.conventions.matrix

import dev.pmcb.conventions.harness.MatrixEntry
import dev.pmcb.conventions.harness.PinnedCheckout
import dev.pmcb.conventions.harness.PluginUnderTest
import dev.pmcb.conventions.harness.Violation

class JooqEntry : MatrixEntry {
    private val settings = """
        dependencies { implementation(conventions.bundles.jooq) }
        jooqConventions {
            migrationsDirectory = layout.projectDirectory.dir("db/migration")
            schemaName = "sample"
            packageName = "sample.jooq"
        }
    """.trimIndent()

    override val plugin = PluginUnderTest(
        "dev.pmcb.conventions.jooq",
        violation = Violation("val table: Int = sample.jooq.tables.references.WIDGET", "actual 'Widget'"),
        configuration = settings,
        moduleFiles = mapOf("db/migration/V1__widget.sql" to "create table widget (id int primary key);\n"),
        dependencyScripts = listOf(
            "plugins {\n    alias(conventions.plugins.kotlin.jvm)\n    id(\"dev.pmcb.conventions.jooq\")\n}\n$settings",
            """
            plugins {
                alias(conventions.plugins.kotlin.jvm)
                id("dev.pmcb.conventions.testing")
            }
            testConventions { testcontainersPostgresEnabled = true }
            dependencies {
                implementation("dev.pmcb:jooq-transactor:${PinnedCheckout.VERSION}")
                testImplementation(conventions.kotlinx.coroutines.core)
                testImplementation(conventions.postgres)
            }
            """.trimIndent(),
        ),
    )
}

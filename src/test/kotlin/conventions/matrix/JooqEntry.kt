package conventions.matrix

import conventions.harness.MatrixEntry
import conventions.harness.PinnedCheckout
import conventions.harness.PluginUnderTest
import conventions.harness.Violation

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
        "conventions.jooq",
        violation = Violation("val table: Int = sample.jooq.tables.references.WIDGET", "actual 'Widget'"),
        configuration = settings,
        moduleFiles = mapOf("db/migration/V1__widget.sql" to "create table widget (id int primary key);\n"),
        dependencyScripts = listOf(
            "plugins {\n    alias(conventions.plugins.kotlin.jvm)\n    id(\"conventions.jooq\")\n}\n$settings",
            """
            plugins {
                alias(conventions.plugins.kotlin.jvm)
                id("conventions.testing")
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

package dev.pmcb.conventions.matrix

import dev.pmcb.conventions.MigrationsPluginTest
import dev.pmcb.conventions.harness.MatrixEntry
import dev.pmcb.conventions.harness.PluginUnderTest
import dev.pmcb.conventions.harness.Violation

class MigrationsEntry : MatrixEntry {
    override val plugin = PluginUnderTest(
        "dev.pmcb.conventions.migrations",
        violation = Violation("select 2;", "V1__first.sql has landed and was edited", "db/migration/V1__first.sql"),
        alwaysRuns = MigrationsPluginTest.ALWAYS_RUNS,
        configuration = "migrations { register(\"main\") { directory.set(\"db/migration\") } }",
        files = mapOf("db/migration/V1__first.sql" to "select 1;\n"),
    )
}

package conventions.matrix

import conventions.MigrationsPluginTest
import conventions.harness.MatrixEntry
import conventions.harness.PluginUnderTest
import conventions.harness.Violation

class MigrationsEntry : MatrixEntry {
    override val plugin = PluginUnderTest(
        "conventions.migrations",
        violation = Violation("select 2;", "V1__first.sql has landed and was edited", "db/migration/V1__first.sql"),
        alwaysRuns = MigrationsPluginTest.ALWAYS_RUNS,
        configuration = "migrations { register(\"main\") { directory.set(\"db/migration\") } }",
        files = mapOf("db/migration/V1__first.sql" to "select 1;\n"),
    )
}

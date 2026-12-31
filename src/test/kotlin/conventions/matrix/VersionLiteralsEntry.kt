package conventions.matrix

import conventions.VersionLiteralsPluginTest
import conventions.harness.MatrixEntry
import conventions.harness.PluginUnderTest
import conventions.harness.Violation

class VersionLiteralsEntry : MatrixEntry {
    override val plugin = PluginUnderTest(
        "conventions.version-literals",
        violation = Violation(
            "dependencies { implementation(\"com.example:lib:1.0\") }",
            "tools/build.gradle.kts:\"com.example:lib:1.0\" is a version literal",
            "tools/build.gradle.kts",
        ),
        alwaysRuns = VersionLiteralsPluginTest.ALWAYS_RUNS,
        configuration = "versionLiterals { excludePatterns.add(\"**/settings.gradle.kts\") }",
        files = mapOf("tools/build.gradle.kts" to "plugins { base }\n"),
    )
}

package dev.pmcb.conventions.matrix

import dev.pmcb.conventions.harness.MatrixEntry
import dev.pmcb.conventions.harness.PluginUnderTest

class KtorEntry : MatrixEntry {
    override val plugin = PluginUnderTest(
        "dev.pmcb.conventions.ktor",
        moduleFiles = mapOf(
            "src/main/kotlin/Limit.kt" to
                """
                import dev.pmcb.conventions.ktor.QueryParamError
                import dev.pmcb.conventions.ktor.optionalQueryParam
                import dev.pmcb.conventions.result.Result
                import io.ktor.server.application.ApplicationCall

                fun ApplicationCall.limit(): Result<Int?, QueryParamError> = optionalQueryParam("limit", String::toIntOrNull)
                """.trimIndent() + "\n",
        ),
        dependencyScripts = listOf(
            "plugins { alias(conventions.plugins.kotlin.jvm) }\ndependencies { implementation(conventions.ktor.server.core) }",
        ),
    )
}

package conventions.matrix

import conventions.harness.MatrixEntry
import conventions.harness.PluginUnderTest

class KtorEntry : MatrixEntry {
    override val plugin = PluginUnderTest(
        "conventions.ktor",
        moduleFiles = mapOf(
            "src/main/kotlin/Limit.kt" to
                """
                import conventions.ktor.QueryParamError
                import conventions.ktor.optionalQueryParam
                import conventions.result.Result
                import io.ktor.server.application.ApplicationCall

                fun ApplicationCall.limit(): Result<Int?, QueryParamError> = optionalQueryParam("limit", String::toIntOrNull)
                """.trimIndent() + "\n",
        ),
        dependencyScripts = listOf(
            "plugins { alias(conventions.plugins.kotlin.jvm) }\ndependencies { implementation(conventions.ktor.server.core) }",
        ),
    )
}

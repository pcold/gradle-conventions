package dev.pmcb.conventions.ktor

sealed interface QueryParamError {
    val name: String

    data class Missing(override val name: String) : QueryParamError

    data class Invalid(override val name: String) : QueryParamError
}

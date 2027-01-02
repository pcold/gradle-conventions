package dev.pmcb.conventions.ktor

import dev.pmcb.conventions.result.Result
import io.ktor.server.application.ApplicationCall

fun <T : Any> ApplicationCall.optionalQueryParam(
    name: String,
    parse: (String) -> T?,
): Result<T?, QueryParamError.Invalid> =
    request.queryParameters[name]?.let { parsed(name, parse(it)) } ?: Result.Ok(null)

fun <T : Any> ApplicationCall.requiredQueryParam(
    name: String,
    parse: (String) -> T?,
): Result<T, QueryParamError> =
    request.queryParameters[name]?.let { parsed(name, parse(it)) } ?: Result.Err(QueryParamError.Missing(name))

private fun <T : Any> parsed(
    name: String,
    value: T?,
): Result<T, QueryParamError.Invalid> =
    if (value == null) Result.Err(QueryParamError.Invalid(name)) else Result.Ok(value)

package dev.pmcb.conventions.result

sealed interface Result<out T, out E> {
    data class Ok<T>(val value: T) : Result<T, Nothing>

    data class Err<E>(val error: E) : Result<Nothing, E>
}

inline fun <T, E> Result<T, E>.getOrElse(onError: (E) -> T): T =
    when (this) {
        is Result.Ok -> value
        is Result.Err -> onError(error)
    }

inline fun <T, U, E> Result<T, E>.map(transform: (T) -> U): Result<U, E> =
    when (this) {
        is Result.Ok -> Result.Ok(transform(value))
        is Result.Err -> this
    }

inline fun <T, U, E> Result<T, E>.flatMap(transform: (T) -> Result<U, E>): Result<U, E> =
    when (this) {
        is Result.Ok -> transform(value)
        is Result.Err -> this
    }

inline fun <T, E, F> Result<T, E>.mapError(transform: (E) -> F): Result<T, F> =
    when (this) {
        is Result.Ok -> this
        is Result.Err -> Result.Err(transform(error))
    }

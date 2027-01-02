package dev.pmcb.conventions.result

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test

class ResultTest {
    private val ok: Result<Int, String> = Result.Ok(2)
    private val err: Result<Int, String> = Result.Err("missing")

    @Test
    fun transformsOnlyTheMatchingSide() {
        assertEquals(Result.Ok(3), ok.map { it + 1 })
        assertEquals(err, err.map { fail<Int>() })
        assertEquals(Result.Err(7), err.mapError { it.length })
        assertEquals(ok, ok.mapError { fail<Int>() })
    }

    @Test
    fun flatMapStopsAtTheFirstError() {
        assertEquals(Result.Ok("2"), ok.flatMap { Result.Ok(it.toString()) })
        assertEquals(Result.Err("late"), ok.flatMap { Result.Err("late") })
        assertEquals(err, err.flatMap { fail<Result<Int, String>>() })
    }

    @Test
    fun getOrElseReturnsTheValueOrHandlesTheError() {
        assertEquals(2, ok.getOrElse { fail() })
        assertEquals(7, err.getOrElse { it.length })
    }
}

package dev.pmcb.jooq

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jooq.DSLContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

public interface Transactor {
    public suspend fun <T> get(block: (DSLContext) -> T): T

    public suspend fun <T> read(block: (DSLContext) -> T): T

    public suspend fun <T> update(block: (DSLContext) -> T): T
}

public fun Transactor(
    dsl: DSLContext,
    maxPoolSize: Int,
    readTimeout: Duration = 10.seconds,
    lockTimeout: Duration = 5.seconds,
): Transactor = JooqTransactor(dsl, maxPoolSize, readTimeout, lockTimeout)

private class JooqTransactor(
    private val dsl: DSLContext,
    maxPoolSize: Int,
    readTimeout: Duration,
    lockTimeout: Duration,
) : Transactor {
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(maxPoolSize)
    private val boundedReads = setLocal("statement_timeout", "readTimeout", readTimeout)
    private val boundedLockWaits = setLocal("lock_timeout", "lockTimeout", lockTimeout)

    override suspend fun <T> get(block: (DSLContext) -> T): T =
        inTransaction("SET TRANSACTION READ ONLY; $boundedReads", block)

    override suspend fun <T> read(block: (DSLContext) -> T): T =
        inTransaction("SET TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY; $boundedReads", block)

    override suspend fun <T> update(block: (DSLContext) -> T): T = inTransaction(boundedLockWaits, block)

    private suspend fun <T> inTransaction(prelude: String, block: (DSLContext) -> T): T =
        withContext(dispatcher) {
            dsl.transactionResult { configuration ->
                val transaction = configuration.dsl()
                transaction.execute(prelude)
                block(transaction)
            }
        }

    private fun setLocal(setting: String, parameter: String, timeout: Duration): String {
        require(timeout in 1.milliseconds..Int.MAX_VALUE.milliseconds) { "$parameter must be from 1 ms to ${Int.MAX_VALUE} ms, but it is $timeout." }
        return "SET LOCAL $setting = ${timeout.inWholeMilliseconds}"
    }
}

package dev.pmcb.conventions.rules

import dev.detekt.test.TestConfig
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.createEnvironment
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class TransactorInWithContextTest {
    @Test
    fun reportsTransactionsInsideWithContext() {
        listOf(
            "withContext(Dispatchers.IO) { db.inTransaction { } }",
            "withContext(Dispatchers.IO) { coroutineScope { db.inTransaction { } } }",
            "withContext(Dispatchers.IO) { pooled.inTransaction { } }",
        ).forEach { assertEquals(listOf(message("fixture.Transactor")), messages(it), it) }
    }

    @Test
    fun reportsTransactionsThatTheConfiguredTypeInherits() {
        val inherited = "transactionType" to "fixture.Database"
        listOf(
            "withContext(Dispatchers.IO) { database.inTransaction { } }",
            "withContext(Dispatchers.IO) { replica.inTransaction { } }",
            "withContext(Dispatchers.IO) { with(database) { inTransaction { } } }",
            "withContext(Dispatchers.IO) { (base as Database).inTransaction { } }",
        ).forEach { assertEquals(listOf(message("fixture.Database")), messages(it, inherited), it) }
        listOf(
            "withContext(Dispatchers.IO) { base.inTransaction { } }",
            "if (base is Database) withContext(Dispatchers.IO) { base.inTransaction { } }",
            "withContext(Dispatchers.IO) { replica.lag() }",
            "withContext(Dispatchers.IO) { database.hashCode() }",
            "database.inTransaction { }",
        ).forEach { assertEquals(emptyList<String>(), messages(it, inherited), it) }
    }

    @Test
    fun acceptsTransactionsOutsideOrAroundWithContext() {
        listOf(
            "db.inTransaction { }",
            "coroutineScope { db.inTransaction { } }",
            "db.inTransaction { withContext(Dispatchers.IO) { } }",
            "withContext(Dispatchers.IO) { other.inTransaction { } }",
        ).forEach { assertEquals(emptyList<String>(), messages(it), it) }
    }

    @Test
    fun acceptsContextsThatCannotSetADispatcher() {
        listOf(
            "withContext(NonCancellable) { db.inTransaction { } }",
            "withContext(CoroutineName(\"cleanup\")) { db.inTransaction { } }",
        ).forEach { assertEquals(emptyList<String>(), messages(it), it) }
        listOf(
            "withContext(NonCancellable + Dispatchers.IO) { db.inTransaction { } }",
            "withContext(Dispatchers.IO) { withContext(NonCancellable) { db.inTransaction { } } }",
            "withContext(element) { db.inTransaction { } }",
            "withContext(block = { db.inTransaction { } }, context = Dispatchers.IO)",
        ).forEach { assertEquals(listOf(message("fixture.Transactor")), messages(it), it) }
    }

    @Test
    fun reportsContextsThatMayBeADispatcher() {
        val body = "{ db.inTransaction { 1 } }"
        listOf(
            "withContext(if (cleanup) NonCancellable else Dispatchers.IO) $body",
            "withContext(dispatcher ?: NonCancellable) $body",
            "withContext(generic) $body",
        ).forEach {
            val code = "suspend fun <T : CoroutineContext.Element> switch(db: Transactor, cleanup: Boolean, " +
                "dispatcher: CoroutineDispatcher?, generic: T) {\n$it\n}"
            assertEquals(listOf(message("fixture.Transactor")), messages("", code = code), it)
        }
    }

    @Test
    fun readsTheContextNextToALabeledLambda() {
        val call = "withContext(block = work@{ db.inTransaction { 1 } }, context ="
        assertEquals(emptyList<String>(), messages("$call NonCancellable)"))
        assertEquals(listOf(message("fixture.Transactor")), messages("$call Dispatchers.IO)"))
    }

    @Test
    fun acceptsTheDispatcherSwitchOfATransactionType() {
        val switch = "suspend fun <T> run(block: suspend () -> T): T = withContext(Dispatchers.IO) { inTransaction(block) }"
        listOf(
            "abstract class Switching : Transactor { $switch }",
            "object Switching : BaseTransactor() { $switch }",
            "class Switching(val db: Transactor) : Transactor by db {\n" +
                "override suspend fun <T> inTransaction(block: suspend () -> T): T = withContext(Dispatchers.IO) { db.inTransaction(block) }\n}",
        ).forEach { assertEquals(emptyList<String>(), messages("", "transactionTypes" to listOf("fixture.BaseTransactor"), code = it), it) }
        listOf(
            "class Service(val db: Transactor) { suspend fun work(): Int = withContext(Dispatchers.IO) { db.inTransaction { 1 } } }",
            "suspend fun Transactor.work(): Int = withContext(Dispatchers.IO) { inTransaction { 1 } }",
        ).forEach { assertEquals(listOf(message("fixture.Transactor")), messages("", code = it), it) }
    }

    @Test
    fun acceptsTheDispatcherSwitchInTheConfiguredType() {
        val declared = "class Pool { suspend fun <T> run(block: suspend () -> T): T = withContext(Dispatchers.IO) { execute(block) }\n" +
            "private suspend fun <T> execute(block: suspend () -> T): T = block() }"
        assertEquals(emptyList<String>(), messages("", "transactionTypes" to listOf("probe.Pool"), code = declared))
        val used = "$declared\nsuspend fun use(pool: Pool): Int = withContext(Dispatchers.IO) { pool.run { 1 } }"
        assertEquals(listOf(message("probe.Pool")), messages("", "transactionTypes" to listOf("probe.Pool"), code = used))
    }

    @Test
    fun readsAdditionalTransactionTypes() {
        val qualified = "transactionTypes" to listOf("other.Session")
        assertEquals(listOf(message("other.Session")), messages("withContext(Dispatchers.IO) { session.inTransaction { } }", qualified))
        assertEquals(emptyList<String>(), messages("withContext(Dispatchers.IO) { session.inTransaction { } }"))
        val failure = assertThrows<IllegalArgumentException> { messages("", "transactionTypes" to listOf("Other")) }
        assertEquals(
            "TransactorInWithContext needs fully qualified names in `transactionType` and `transactionTypes`, not `Other`.",
            failure.message,
        )
    }

    @Test
    fun requiresTheTransactionType() {
        assertRequiresName("TransactorInWithContext", "transactionType") {
            TransactorInWithContext(it).lintWithContext(createEnvironment(), "")
        }
    }

    private fun message(type: String): String =
        "a call on `$type` inside `withContext`; drop the `withContext`, because `$type` picks its own dispatcher"

    private fun messages(body: String, vararg options: Pair<String, Any>, code: String = ""): List<String> {
        val file =
            """
            package probe

            import fixture.BaseTransactor
            import fixture.Database
            import fixture.PooledTransactor
            import fixture.Replica
            import fixture.Transactor
            import kotlin.coroutines.CoroutineContext
            import kotlinx.coroutines.CoroutineDispatcher
            import kotlinx.coroutines.CoroutineName
            import kotlinx.coroutines.Dispatchers
            import kotlinx.coroutines.NonCancellable
            import kotlinx.coroutines.coroutineScope
            import kotlinx.coroutines.withContext
            import other.Session

            class Other { suspend fun <T> inTransaction(block: suspend () -> T): T = block() }

            suspend fun probe(
                db: Transactor, pooled: PooledTransactor, session: Session, other: Other,
                base: BaseTransactor, database: Database, replica: Replica, element: CoroutineContext.Element,
            ) {
                $body
            }

            $code
            """.trimIndent()
        return TransactorInWithContext(TestConfig("transactionType" to "fixture.Transactor", *options))
            .lintWithContext(createEnvironment(), file, TRANSACTORS, SESSION).map { it.message }
    }

    private companion object {
        val TRANSACTORS =
            """
            package fixture

            interface Transactor { suspend fun <T> inTransaction(block: suspend () -> T): T }
            class PooledTransactor : Transactor { override suspend fun <T> inTransaction(block: suspend () -> T): T = block() }
            open class BaseTransactor { suspend fun <T> inTransaction(block: suspend () -> T): T = block() }
            open class Database : BaseTransactor()
            class Replica : Database() { fun lag(): Int = 0 }
            """.trimIndent()

        val SESSION = "package other\n\nclass Session { suspend fun <T> inTransaction(block: suspend () -> T): T = block() }"
    }
}

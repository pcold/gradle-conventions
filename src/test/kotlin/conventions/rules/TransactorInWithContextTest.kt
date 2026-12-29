package conventions.rules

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
    fun acceptsTransactionsOutsideOrAroundWithContext() {
        listOf(
            "db.inTransaction { }",
            "coroutineScope { db.inTransaction { } }",
            "db.inTransaction { withContext(Dispatchers.IO) { } }",
            "withContext(Dispatchers.IO) { other.inTransaction { } }",
        ).forEach { assertEquals(emptyList<String>(), messages(it), it) }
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
        "a $type call inside `withContext`; drop the `withContext`, because $type picks its own dispatcher"

    private fun messages(body: String, vararg options: Pair<String, Any>): List<String> {
        val code =
            """
            import fixture.PooledTransactor
            import fixture.Transactor
            import kotlinx.coroutines.Dispatchers
            import kotlinx.coroutines.coroutineScope
            import kotlinx.coroutines.withContext
            import other.Session

            class Other { suspend fun <T> inTransaction(block: suspend () -> T): T = block() }

            suspend fun probe(db: Transactor, pooled: PooledTransactor, session: Session, other: Other) {
                $body
            }
            """.trimIndent()
        return TransactorInWithContext(TestConfig("transactionType" to "fixture.Transactor", *options))
            .lintWithContext(createEnvironment(), code, TRANSACTORS, SESSION).map { it.message }
    }

    private companion object {
        val TRANSACTORS =
            """
            package fixture

            interface Transactor { suspend fun <T> inTransaction(block: suspend () -> T): T }
            class PooledTransactor : Transactor { override suspend fun <T> inTransaction(block: suspend () -> T): T = block() }
            """.trimIndent()

        val SESSION = "package other\n\nclass Session { suspend fun <T> inTransaction(block: suspend () -> T): T = block() }"
    }
}

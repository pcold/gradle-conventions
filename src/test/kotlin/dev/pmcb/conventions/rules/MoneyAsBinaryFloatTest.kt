package dev.pmcb.conventions.rules

import dev.detekt.test.TestConfig
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.createEnvironment
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MoneyAsBinaryFloatTest {
    @Test
    fun reportsDeclaredInferredAndDestructuredMoney() {
        val code =
            """
            typealias Rate = Double

            class Invoice(val allocation: Double, internal val basePrice: Float?)

            val premium: Rate = 1.0
            val contribution = premium
            val amount = java.lang.Double.valueOf("1")
            val FEE_TOTAL = 1.0f
            val USDAmount = 1.0
            val price2 = 1.0

            fun quotedPrice(money: Double) = money

            fun unpack(callback: (fee: Double) -> Unit) {
                val (fee, code) = 1.0 to "a"
                listOf(1.0 to "b").forEach { (amount, label) -> callback(amount) }
            }
            """.trimIndent()
        val doubles = listOf(
            "allocation", "premium", "contribution", "amount", "USDAmount", "price2", "quotedPrice", "money", "fee", "fee", "amount",
        ).map { "`$it` is Double; store money as BigDecimal" }
        val floats = listOf("basePrice", "FEE_TOTAL").map { "`$it` is Float; store money as BigDecimal" }
        assertEquals((doubles + floats).sorted(), messages(code))
    }

    @Test
    fun acceptsDecimalsAndNamesWithoutMoney() {
        val code =
            """
            import java.math.BigDecimal

            class Money

            val amount: BigDecimal = BigDecimal.ONE
            val price = 1
            val latencySeconds = 1.0
            val feedRate = 1.0
            const val MILLIS_PER_SECOND: Double = 1000.0

            fun contribution(): Int = 1
            """.trimIndent()
        assertEquals(emptyList<String>(), messages(code))
    }

    @Test
    fun replacesAndExtendsMoneyTokens() {
        val code = "val price = 1.0\nval payout = 1.0\nval bonus = 1.0"
        assertEquals(listOf("`payout`", "`price`"), names(code, "additionalMoneyTokens" to listOf("payout")))
        assertEquals(listOf("`bonus`"), names(code, "moneyTokens" to listOf("bonus")))
        assertEquals(
            listOf("`bonus`", "`payout`"),
            names(code, "moneyTokens" to listOf("bonus"), "additionalMoneyTokens" to listOf("payout")),
        )
    }

    @Test
    fun rejectsTokensThatCannotMatch() {
        listOf("moneyTokens", "additionalMoneyTokens").forEach { option ->
            listOf("Payout", "netPay", "net_pay", "").forEach { token ->
                val failure = assertThrows(IllegalArgumentException::class.java) { names("val payout = 1.0", option to listOf(token)) }
                assertTrue(failure.message!!.endsWith("money tokens, not `$token`."), failure.message)
            }
        }
    }

    private fun names(code: String, vararg options: Pair<String, Any>): List<String> =
        messages(code, *options).map { it.substringBefore(" ") }

    private fun messages(code: String, vararg options: Pair<String, Any>): List<String> =
        MoneyAsBinaryFloat(TestConfig(*options)).lintWithContext(createEnvironment(), code).map { it.message }.sorted()
}

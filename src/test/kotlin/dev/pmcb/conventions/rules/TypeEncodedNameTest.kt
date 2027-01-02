package dev.pmcb.conventions.rules

import dev.detekt.test.TestConfig
import dev.detekt.test.lintWithContext
import dev.detekt.test.utils.createEnvironment
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class TypeEncodedNameTest {
    @Test
    fun reportsNamesThatStartOrEndWithTheirType() {
        listOf(
            "val employeeList: List<Int> = emptyList()",
            "val employeeList: MutableList<Int>? = null",
            "val employeeList = listOf(1)",
            "val employeeList = java.util.Collections.singletonList(1)",
            "val EMPLOYEE_LIST = listOf(1)",
            "val employeeSSNList = listOf(1)",
            "val employéList = listOf(1)",
            "val 顧客List = listOf(1)",
            "val id2List = listOf(1)",
            "val _employeeList = listOf(1)",
            "val lstEmployee = listOf(1)",
            "val rateMap = mapOf(1 to 2)",
            "val idSet = setOf(1)",
            "val idArray = arrayOf(1)",
            "val idArray = intArrayOf(1)",
            "val nameStr = \"a\"",
            "val nameStr = System.getProperty(\"a\")",
            "val nameString = \"a\"",
            "val strName: String? = null",
            "val managerOpt: Int? = null",
            "val managerOpt = java.util.Optional.of(1)",
            "val m_name = 1",
        ).forEach {
            val name = it.removePrefix("val ").takeWhile { char -> char.isLetterOrDigit() || char == '_' }
            assertEquals(listOf("`$name` spells its type; name it for what it holds"), messages(it), it)
        }
    }

    @Test
    fun readsEveryDeclarationThatHoldsValue() {
        val code =
            """
            class Probe(val memberList: List<Int>, plainList: List<Int>) {
                val heldList = memberList
                fun run(argumentList: List<Int>, callback: (typeList: List<Int>) -> Unit) {
                    val localList = argumentList
                    val (pairList, other) = localList to 1
                    listOf(localList).forEach { lambdaList -> callback(lambdaList) }
                    for (loopList in listOf(localList)) callback(loopList)
                }
            }
            """.trimIndent()
        assertEquals(9, messages(code).size)
    }

    @Test
    fun readsVarargParametersAsArrays() {
        listOf("fun sample(vararg idArray: Int) = Unit", "class Sample(vararg val idArray: String)").forEach {
            assertEquals(listOf("`idArray` spells its type; name it for what it holds"), messages(it), it)
        }
        listOf("fun sample(vararg ids: Int) = Unit", "fun sample(vararg nameStr: String) = Unit").forEach {
            assertEquals(emptyList<String>(), messages(it), it)
        }
    }

    @Test
    fun readsEveryPartOfAnIntersectionType() {
        val code =
            """
            import java.io.Serializable

            class Even(val held: List<Int>) : List<Int> by held, Serializable
            class Odd(val held: List<Int>) : List<Int> by held, Serializable

            fun probe(even: Boolean, held: List<Int>) {
                val idList = if (even) Even(held) else Odd(held)
                val idMap = if (even) Even(held) else Odd(held)
            }
            """.trimIndent()
        assertEquals(listOf("`idList` spells its type; name it for what it holds"), messages(code))
    }

    @Test
    fun acceptsWordsThatTheTypeDoesNotConfirm() {
        listOf(
            "class PriceList\nval priceList = PriceList()",
            "val charSet = Charsets.UTF_8",
            "val siteMap = \"sitemap.xml\"",
            "val optOut: Int? = null",
            "val lastOpt = 1",
        ).forEach { assertEquals(emptyList<String>(), messages(it), it) }
    }

    @Test
    fun acceptsWordsInsideOthersOrAlone() {
        listOf(
            "val waitlist = listOf(1)",
            "val bitmap = mapOf(1 to 2)",
            "val list = listOf(1)",
            "val _list = listOf(1)",
            "val listing = listOf(1)",
            "val streetName = \"a\"",
            "val stringent = \"a\"",
        ).forEach { assertEquals(emptyList<String>(), messages(it), it) }
    }

    @Test
    fun ignoresFunctionsAndClasses() {
        assertEquals(emptyList<String>(), messages("class IdList : ArrayList<Int>()\nfun idList() = listOf(1)"))
    }

    @Test
    fun reportsAdditionalWordsNextToDefaults() {
        val code =
            """
            val iCount = 1
            val iName = "a"
            val tmpName = "a"
            val startDate: java.time.LocalDate = java.time.LocalDate.MIN
            val dueDate = "tomorrow"
            val firstMapEntry = mapOf(1 to 2).entries.first()
            val saleBigDecimal = java.math.BigDecimal.ONE
            val rootNumber = 1
            val dernierÉté = 1
            val nameTxt = "a"
            val idSeq = mutableListOf(1)
            val idList = listOf(1)
            """.trimIndent()
        val prefixes = listOf("i=kotlin.Int", "tmp")
        val suffixes = listOf(
            "Date=java.time.LocalDate",
            "MapEntry=kotlin.collections.Map.Entry",
            "BigDecimal",
            "number=kotlin.Number",
            "été",
            "txt=java.lang.String",
            "seq=java.util.List",
        )
        val expected =
            listOf("iCount", "tmpName", "startDate", "firstMapEntry", "saleBigDecimal", "rootNumber", "dernierÉté", "nameTxt") +
                listOf("idSeq", "idList")
        assertEquals(expected, messages(code, prefixes, suffixes).map { it.substringAfter('`').substringBefore('`') })
        assertEquals(1, messages(code).size)
    }

    @Test
    fun expandsAliasesInAdditionalWords() {
        val code =
            """
            package sample

            typealias Key = String
            typealias Rows<T> = MutableList<T>?

            class Outer { class Inner }

            typealias Leaf = Outer.Inner
            typealias JavaRows = java.util.List<Int>

            val sqlBuilder = StringBuilder()
            val lastFailure = IllegalStateException("a")
            val idBuffer = arrayListOf(1)
            val userKey: Key = "a"
            val plainKey = "a"
            val otherKey = 1
            val openRows: Rows<Int> = null
            val lastLeaf = Outer.Inner()
            val javaItems: java.util.List<Int>? = null
            val lastEntries = mutableListOf(1)
            """.trimIndent()
        val suffixes = listOf(
            "builder=kotlin.text.StringBuilder",
            "failure=kotlin.Exception",
            "buffer=kotlin.collections.ArrayList",
            "key=sample.Key",
            "rows=sample.Rows",
            "leaf=sample.Leaf",
            "items=java.util.List",
            "entries=sample.JavaRows",
        )
        val expected =
            listOf("sqlBuilder", "lastFailure", "idBuffer", "userKey", "plainKey", "openRows", "lastLeaf", "javaItems", "lastEntries")
        assertEquals(expected, messages(code, suffixes = suffixes).map { it.substringAfter('`').substringBefore('`') })
    }

    @Test
    fun rejectsMalformedAdditionalWords() {
        listOf("", "_", "date=", "date=LocalDate", "date = java.time.LocalDate").forEach {
            val error = assertThrows(IllegalArgumentException::class.java, { messages("val count = 1", suffixes = listOf(it)) }, it)
            assertEquals("TypeEncodedName needs `word` or `word=qualified.Type`, not `$it`.", error.message)
        }
    }

    @Test
    fun honorsSuppression() {
        assertEquals(emptyList<String>(), messages("@Suppress(\"TypeEncodedName\")\nval idList = listOf(1)"))
    }

    private fun messages(code: String, prefixes: List<String> = emptyList(), suffixes: List<String> = emptyList()): List<String> =
        TypeEncodedName(TestConfig("additionalPrefixes" to prefixes, "additionalSuffixes" to suffixes))
            .lintWithContext(createEnvironment(), code)
            .map { it.message }
}

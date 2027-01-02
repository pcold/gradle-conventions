package dev.pmcb.conventions

import org.gradle.api.GradleException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeText

class CoverageReportsTest {
    @TempDir
    lateinit var directory: Path

    @Test
    fun everyCutKoverReportFails() {
        val text = "<?xml version=\"1.0\" ?><report name=\"a\"><package name=\"a\"><sourcefile name=\"A.kt\">" +
            "<line nr=\"2\" mi=\"0\" ci=\"1\"/></sourcefile></package></report>"
        assertEquals(mapOf("a/A.kt" to mapOf(2 to true)), CoverageReports.kover(report(text)))
        text.indices.forEach { assertRejected(text.take(it)) { CoverageReports.kover(report(text.take(it))) } }
    }

    @Test
    fun everyLcovReportCutInsideARecordFails() {
        val first = "TN:\nSF:a.ts\nDA:1,12\nDA:2,0,hash\nLF:2\nend_of_record"
        val text = "$first\nTN:\nSF:b.ts\nDA:1,1\nend_of_record"
        val coverage = mapOf("a.ts" to mapOf(1 to true, 2 to false))
        assertEquals(coverage + ("b.ts" to mapOf(1 to true)), lcov("$text\n"))
        assertEquals(coverage, lcov(first.replace("\n", "\r\n")))
        (text.indices - listOf(first.length, first.length + 1)).forEach { assertRejected(text.take(it)) { lcov(text.take(it)) } }
        (1 until first.length).forEach { cut ->
            if (first.take(cut).contains("SF:")) assertRejected("$cut joined") { lcov("${first.take(cut)}\n$text") }
        }
        listOf("DA:1", "DA:1,", "DA:,1", "DA:1TN:").forEach { assertRejected(it) { lcov("SF:a.ts\n$it\nend_of_record\n") } }
    }

    private fun assertRejected(name: String, read: () -> Unit) {
        assertThrows(GradleException::class.java, read, name)
    }

    private fun lcov(text: String): LineCoverage = CoverageReports.lcov(report(text)) { it }

    private fun report(text: String) = directory.resolve("report").apply { writeText(text) }.toFile()
}

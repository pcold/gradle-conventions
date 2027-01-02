package dev.pmcb.conventions

import org.gradle.api.GradleException
import java.io.File
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants
import javax.xml.stream.XMLStreamException

internal typealias LineCoverage = Map<String, Map<Int, Boolean>>

internal object CoverageReports {
    private const val END_OF_RECORD = "end_of_record"
    private val lineData = Regex("""DA:(\d+),(-?\d+)(?:,.*)?""")

    fun kover(report: File): LineCoverage {
        val coverage = mutableMapOf<String, MutableMap<Int, Boolean>>()
        val factory = XMLInputFactory.newDefaultFactory().apply { setProperty(XMLInputFactory.SUPPORT_DTD, false) }
        var directory = ""
        var source = ""
        try {
            content(report).reader().use { text ->
                val xml = factory.createXMLStreamReader(text)
                while (xml.hasNext()) {
                    if (xml.next() != XMLStreamConstants.START_ELEMENT) continue
                    when (xml.localName) {
                        "package" -> directory = xml.getAttributeValue(null, "name")
                        "class" -> directory = xml.getAttributeValue(null, "name").substringBeforeLast('/', "")
                        "sourcefile" -> source = "$directory/${xml.getAttributeValue(null, "name")}".removePrefix("/")
                        "line" -> coverage.record(source, xml.getAttributeValue(null, "nr"), xml.getAttributeValue(null, "ci"))
                    }
                }
            }
        } catch (exception: XMLStreamException) {
            throw incomplete(report, exception)
        }
        return coverage
    }

    fun lcov(report: File, sourcePath: (String) -> String?): LineCoverage {
        val coverage = mutableMapOf<String, MutableMap<Int, Boolean>>()
        val records = content(report).lines().filter { it.isNotBlank() }
        if (records.last() != END_OF_RECORD) throw incomplete(report)
        var isOpen = false
        var source: String? = null
        records.forEach { line ->
            when {
                line.startsWith("SF:") -> {
                    if (isOpen) throw incomplete(report)
                    isOpen = true
                    source = sourcePath(line.removePrefix("SF:"))
                }
                line.startsWith("DA:") -> {
                    val (number, hits) = lineData.matchEntire(line)?.destructured ?: throw incomplete(report)
                    source?.let { coverage.record(it, number, hits) }
                }
                line == END_OF_RECORD -> {
                    isOpen = false
                    source = null
                }
            }
        }
        return coverage
    }

    private fun incomplete(report: File, cause: Exception? = null) =
        GradleException("diff-coverage report $report is cut short or malformed.", cause)

    private fun content(report: File): String {
        val text = if (report.isFile) report.readText() else ""
        if (text.isBlank()) {
            throw GradleException("diff-coverage report $report is missing or empty, so no changed line can be measured.")
        }
        return text
    }

    private fun MutableMap<String, MutableMap<Int, Boolean>>.record(source: String, line: String, hits: String) {
        getOrPut(source) { mutableMapOf() }.merge(line.toInt(), hits.toLong() > 0, Boolean::or)
    }
}

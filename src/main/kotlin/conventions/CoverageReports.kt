package conventions

import org.gradle.api.GradleException
import java.io.File
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants
import javax.xml.stream.XMLStreamException

internal typealias LineCoverage = Map<String, Map<Int, Boolean>>

internal object CoverageReports {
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
            throw GradleException("diff-coverage cannot read $report: ${exception.message}", exception)
        }
        return coverage
    }

    fun lcov(report: File, sourcePath: (String) -> String?): LineCoverage {
        val coverage = mutableMapOf<String, MutableMap<Int, Boolean>>()
        var source: String? = null
        content(report).lineSequence().forEach { line ->
            when {
                line.startsWith("SF:") -> source = sourcePath(line.removePrefix("SF:"))
                line.startsWith("DA:") -> source?.let { path ->
                    val record = line.removePrefix("DA:").split(',')
                    coverage.record(path, record[0], record[1])
                }
            }
        }
        return coverage
    }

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

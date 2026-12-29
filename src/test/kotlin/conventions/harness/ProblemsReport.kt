package conventions.harness

import groovy.json.JsonSlurper
import java.net.URI
import java.nio.file.Path
import kotlin.io.path.readText

private val reportLocation = Regex("""Problems report is available at: (file:\S+)""")

fun reportedProblems(output: String): Set<String> {
    val location = reportLocation.findAll(output).lastOrNull()?.groupValues?.get(1) ?: return emptySet()
    val report = Path.of(URI(location)).readText()
    val summaries = (json(report, "problems-summary") as Map<*, *>)["summaries"]
    check(summaries == null) { "Gradle left problems out of its report: $summaries" }
    return (json(report, "diagnostics") as List<*>).map { problem ->
        val fields = problem as Map<*, *>
        listOfNotNull(fields["contextualLabel"], fields["problemDetails"]).joinToString(" ")
    }.toSet()
}

private fun json(report: String, id: String): Any {
    val opening = """<script type="application/json" id="$id">"""
    check(opening in report) { "The problems report has no $id." }
    return JsonSlurper().parseText(report.substringAfter(opening).substringBefore("</script>"))
}

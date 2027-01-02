package dev.pmcb.conventions.harness

import groovy.json.JsonSlurper
import java.net.URI
import java.nio.file.Path
import kotlin.io.path.readText

private val reportLocation = Regex("""Problems report is available at: (file:\S+)""")

fun reportedProblems(output: String): Set<String> {
    val report = report(output) ?: return emptySet()
    requireNoneLeftOut(summaries(report))
    return problems(report).map(::message).toSet()
}

fun reportedDeprecations(output: String): Set<String> {
    val report = report(output) ?: return emptySet()
    requireNoneLeftOut(summaries(report).filter(::isDeprecation))
    return problems(report).filter(::isDeprecation).map(::message).toSet()
}

private fun requireNoneLeftOut(summaries: List<Map<*, *>>) =
    check(summaries.isEmpty()) { "Gradle left problems out of its report: $summaries" }

private fun isDeprecation(problem: Map<*, *>): Boolean =
    (problem["problemId"] as List<*>).take(2).map { (it as Map<*, *>)["name"] } == listOf("Gradle", "Deprecation")

private fun summaries(report: String): List<Map<*, *>> =
    ((json(report, "problems-summary") as Map<*, *>)["summaries"] as List<*>?).orEmpty().map { it as Map<*, *> }

private fun report(output: String): String? =
    reportLocation.findAll(output).lastOrNull()?.let { Path.of(URI(it.groupValues[1])).readText() }

private fun problems(report: String): List<Map<*, *>> = (json(report, "diagnostics") as List<*>).map { it as Map<*, *> }

private fun message(problem: Map<*, *>): String =
    listOfNotNull(problem["contextualLabel"], problem["problemDetails"]).joinToString(" ")

private fun json(report: String, id: String): Any {
    val opening = """<script type="application/json" id="$id">"""
    check(opening in report) { "The problems report has no $id." }
    return JsonSlurper().parseText(report.substringAfter(opening).substringBefore("</script>"))
}

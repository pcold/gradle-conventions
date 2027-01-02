package dev.pmcb.conventions.jooq

import org.testcontainers.postgresql.PostgreSQLContainer
import java.io.File

private val versionBanner = Regex("(?m)^-- Dumped from database version .*\\n-- Dumped by pg_dump version .*\\n")

fun main(args: Array<String>) {
    val arguments = args.iterator()
    val database = MigratedDatabase(arguments)
    val output = File(arguments.next())
    val header = arguments.next().lines().map { "-- $it".trimEnd() }
    val restrictKey = arguments.next()
    val excludeHistory = arguments.next().toBoolean()
    val historyTable = "\"${database.flywaySchema.replace("\"", "\"\"")}\".$FLYWAY_HISTORY"
    val options = listOf("--restrict-key=$restrictKey") + listOf("--exclude-table=$historyTable").filter { excludeHistory }
    database.use { postgres ->
        val dump = dump(postgres, options).replaceFirst(versionBanner, "").lines()
            .dropWhile { it.isBlank() || it.startsWith("--") }
        output.writeText((listOf("--") + header + "--" + "" + dump).joinToString("\n").trimEnd() + "\n")
    }
}

private fun dump(postgres: PostgreSQLContainer, options: List<String>): String {
    val connection = listOf("--username=${postgres.username}", "--dbname=${postgres.databaseName}")
    val command = listOf("pg_dump", "--schema-only", "--no-owner") + options + connection
    val result = postgres.execInContainer(*command.toTypedArray())
    check(result.exitCode == 0) { "pg_dump failed with exit code ${result.exitCode}: ${result.stderr}" }
    return result.stdout
}

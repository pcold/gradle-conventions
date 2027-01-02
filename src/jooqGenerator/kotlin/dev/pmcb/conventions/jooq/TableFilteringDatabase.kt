package dev.pmcb.conventions.jooq

import org.jooq.meta.TableDefinition
import org.jooq.meta.postgres.PostgresDatabase

internal const val INCLUDED_TABLES = "includedTables"
internal const val EXCLUDED_TABLES = "excludedTables"
internal const val FLYWAY_HISTORY = "flyway_schema_history"

class TableFilteringDatabase : PostgresDatabase() {
    override fun getTables0(): List<TableDefinition> {
        val included = properties.getProperty(INCLUDED_TABLES).ifEmpty { ".*" }
        val excluded = listOf(FLYWAY_HISTORY, properties.getProperty(EXCLUDED_TABLES)).filter { it.isNotEmpty() }
        val (functions, tables) = super.getTables0().partition { it.isTableValuedFunction }
        return functions + filterExcludeInclude(tables, excluded.toTypedArray(), arrayOf(included), emptyList())
    }
}

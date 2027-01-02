package dev.pmcb.conventions.jooq

import org.flywaydb.core.Flyway
import org.jooq.codegen.GenerationTool
import org.jooq.meta.jaxb.Configuration
import org.jooq.meta.jaxb.Database
import org.jooq.meta.jaxb.ForcedType
import org.jooq.meta.jaxb.Generate
import org.jooq.meta.jaxb.Generator
import org.jooq.meta.jaxb.Jdbc
import org.jooq.meta.jaxb.Property
import org.jooq.meta.jaxb.Target
import org.jooq.meta.jaxb.VisibilityModifier
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.containers.wait.strategy.WaitAllStrategy
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import java.io.File
import java.time.Duration

private const val READY_LOG = ".*database system is ready to accept connections.*\\s"
private const val READY_LOG_COUNT = 2
private const val STARTUP_ATTEMPTS = 3
private const val CONNECTION_RETRIES = 3
private const val FORCED_TYPE_FIELDS = 5
private val startupTimeout = Duration.ofSeconds(60)

internal class MigratedDatabase(arguments: Iterator<String>) {
    val migrations = arguments.next()
    val flywaySchema = arguments.next()
    val image = arguments.next()
    val placeholders = List(arguments.next().toInt()) { arguments.next() to arguments.next() }.toMap()

    fun use(block: (PostgreSQLContainer) -> Unit) = withPostgres(image, System.getenv("CONVENTIONS_POSTGRES_PORT_RANGE")) {
        migrate(it, this)
        block(it)
    }
}

private class Settings(arguments: Iterator<String>) {
    val output = arguments.next()
    val schema = arguments.next()
    val packageName = arguments.next()
    val includedTables = arguments.next()
    val excludedTables = arguments.next()
    val deprecationOnUnknownTypes = arguments.next().toBoolean()
    val forcedTypes = arguments.asSequence().chunked(FORCED_TYPE_FIELDS).map(::forcedType).toList()
}

fun main(args: Array<String>) {
    val arguments = args.iterator()
    val database = MigratedDatabase(arguments)
    val settings = Settings(arguments)
    database.use { postgres ->
        File(settings.output).deleteRecursively()
        GenerationTool.generate(configuration(postgres, settings))
        check(File(settings.output).walk().any { it.isFile }) {
            "The migrations create nothing to generate in the schema ${settings.schema}."
        }
    }
}

private fun forcedType(fields: List<String>): ForcedType {
    val (userType, includeTypes, includeExpression, converter, binding) = fields.map { it.ifEmpty { null } }
    return ForcedType()
        .withUserType(userType)
        .withIncludeTypes(includeTypes)
        .withIncludeExpression(includeExpression)
        .withConverter(converter)
        .withBinding(binding)
}

private fun withPostgres(image: String, portRange: String?, block: (PostgreSQLContainer) -> Unit) {
    PostgreSQLContainer(DockerImageName.parse(image).asCompatibleSubstituteFor("postgres")).use { postgres ->
        postgres.setWaitStrategy(
            WaitAllStrategy()
                .withStrategy(Wait.forLogMessage(READY_LOG, READY_LOG_COUNT))
                .withStrategy(Wait.forListeningPort())
                .withStartupTimeout(startupTimeout),
        )
        postgres.startupAttempts = STARTUP_ATTEMPTS
        portRange?.let { postgres.portBindings = listOf("$it:${PostgreSQLContainer.POSTGRESQL_PORT}") }
        postgres.start()
        block(postgres)
    }
}

private fun migrate(postgres: PostgreSQLContainer, database: MigratedDatabase) {
    val result = Flyway.configure()
        .dataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        .connectRetries(CONNECTION_RETRIES)
        .schemas(database.flywaySchema)
        .createSchemas(true)
        .validateMigrationNaming(true)
        .locations("filesystem:${database.migrations}")
        .placeholders(database.placeholders)
        .load()
        .migrate()
    check(result.migrationsExecuted > 0) { "The migrations directory ${database.migrations} has no migrations." }
}

private fun configuration(postgres: PostgreSQLContainer, settings: Settings): Configuration =
    Configuration()
        .withJdbc(
            Jdbc()
                .withDriver(postgres.driverClassName)
                .withUrl(postgres.jdbcUrl)
                .withUser(postgres.username)
                .withPassword(postgres.password),
        )
        .withGenerator(
            Generator()
                .withName("org.jooq.codegen.KotlinGenerator")
                .withDatabase(
                    Database()
                        .withName(TableFilteringDatabase::class.java.name)
                        .withInputSchema(settings.schema)
                        .withProperties(
                            Property().withKey(INCLUDED_TABLES).withValue(settings.includedTables),
                            Property().withKey(EXCLUDED_TABLES).withValue(settings.excludedTables),
                        )
                        .withForcedTypes(settings.forcedTypes),
                )
                .withGenerate(
                    Generate()
                        .withDeprecationOnUnknownTypes(settings.deprecationOnUnknownTypes)
                        .withVisibilityModifier(VisibilityModifier.PUBLIC)
                        .withPojos(true)
                        .withKotlinNotNullPojoAttributes(true)
                        .withKotlinNotNullRecordAttributes(true)
                        .withPojosAsKotlinDataClasses(true),
                )
                .withTarget(Target().withPackageName(settings.packageName).withDirectory(settings.output)),
        )

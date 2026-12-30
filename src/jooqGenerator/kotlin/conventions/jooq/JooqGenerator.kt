package conventions.jooq

import org.flywaydb.core.Flyway
import org.jooq.codegen.GenerationTool
import org.jooq.meta.jaxb.Configuration
import org.jooq.meta.jaxb.Database
import org.jooq.meta.jaxb.Generate
import org.jooq.meta.jaxb.Generator
import org.jooq.meta.jaxb.Jdbc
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
private val startupTimeout = Duration.ofSeconds(60)

fun main(args: Array<String>) {
    val (migrations, output, schema, flywaySchema, packageName) = args
    val image = args[5]
    val portRange = System.getenv("CONVENTIONS_POSTGRES_PORT_RANGE")
    withPostgres(image, portRange) { postgres ->
        migrate(postgres, migrations, flywaySchema)
        File(output).deleteRecursively()
        GenerationTool.generate(configuration(postgres, schema, packageName, output))
        check(File(output).walk().any { it.isFile }) { "The migrations create nothing to generate in the schema $schema." }
    }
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

private fun migrate(postgres: PostgreSQLContainer, migrations: String, flywaySchema: String) {
    val result = Flyway.configure()
        .dataSource(postgres.jdbcUrl, postgres.username, postgres.password)
        .connectRetries(CONNECTION_RETRIES)
        .schemas(flywaySchema)
        .createSchemas(true)
        .validateMigrationNaming(true)
        .locations("filesystem:$migrations")
        .load()
        .migrate()
    check(result.migrationsExecuted > 0) { "The migrations directory $migrations has no migrations." }
}

private fun configuration(postgres: PostgreSQLContainer, schema: String, packageName: String, output: String): Configuration =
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
                        .withName("org.jooq.meta.postgres.PostgresDatabase")
                        .withInputSchema(schema)
                        .withExcludes("flyway_schema_history"),
                )
                .withGenerate(
                    Generate()
                        .withVisibilityModifier(VisibilityModifier.PUBLIC)
                        .withPojos(true)
                        .withKotlinNotNullPojoAttributes(true)
                        .withKotlinNotNullRecordAttributes(true)
                        .withPojosAsKotlinDataClasses(true),
                )
                .withTarget(Target().withPackageName(packageName).withDirectory(output)),
        )

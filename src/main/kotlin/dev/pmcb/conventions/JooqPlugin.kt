package dev.pmcb.conventions

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.Directory
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileCollection
import org.gradle.api.file.FileSystemLocation
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.file.SourceDirectorySet
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.provider.SetProperty
import org.gradle.api.publish.maven.tasks.GenerateMavenPom
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.WriteProperties
import java.io.Serializable

data class JooqForcedType(
    val userType: String,
    val includeTypes: String? = null,
    val includeExpression: String? = null,
    val converter: String? = null,
    val binding: String? = null,
) : Serializable {
    init {
        require(listOfNotNull(userType, includeTypes, includeExpression, converter, binding).none { it.isBlank() }) {
            "$this has a blank value."
        }
        require(includeTypes != null || includeExpression != null) { "$this needs includeTypes or includeExpression." }
        require((converter == null) != (binding == null)) { "$this needs either a converter or a binding." }
    }
}

interface JooqConventionsExtension {
    val migrationsDirectory: DirectoryProperty
    val schemaName: Property<String>
    val packageName: Property<String>
    val flywaySchema: Property<String>
    val postgresImage: Property<String>
    val postgresPortRange: Property<String>
    val includedTables: SetProperty<String>
    val excludedTables: SetProperty<String>
    val flywayPlaceholders: MapProperty<String, String>
    val forcedTypes: ListProperty<JooqForcedType>
    val deprecationOnUnknownTypes: Property<Boolean>
    val schemaDumpFile: RegularFileProperty
    val schemaDumpEnabled: Property<Boolean>
    val schemaDumpHeader: Property<String>
    val schemaDumpRestrictKey: Property<String>
    val excludeFlywayHistory: Property<Boolean>
    val schemaDumpDiffLimit: Property<Int>
}

class JooqPlugin : ConventionPlugin() {
    override fun applyConvention(project: Project) {
        applyRequired(project, "org.jetbrains.kotlin.jvm")
        val settings = project.extensions.create("jooqConventions", JooqConventionsExtension::class.java)
        settings.flywaySchema.convention(settings.schemaName)
        settings.postgresImage.convention("library/postgres:18-alpine")
        settings.deprecationOnUnknownTypes.convention(true)
        settings.schemaDumpEnabled.convention(settings.schemaDumpFile.map { true }.orElse(false))
        settings.schemaDumpHeader.convention("Generated from the migrations by the updateSchemaDump task. Do not edit.")
        settings.schemaDumpRestrictKey.convention("schemadump")
        settings.excludeFlywayHistory.convention(true)
        settings.schemaDumpDiffLimit.convention(100)
        val required = mapOf(
            "migrationsDirectory" to settings.migrationsDirectory,
            "schemaName" to settings.schemaName,
            "packageName" to settings.packageName,
        )
        val customizations = listOf(
            settings.includedTables,
            settings.excludedTables,
            settings.flywayPlaceholders,
            settings.forcedTypes,
            settings.deprecationOnUnknownTypes,
            settings.schemaDumpFile,
            settings.schemaDumpEnabled,
            settings.schemaDumpHeader,
            settings.schemaDumpRestrictKey,
            settings.excludeFlywayHistory,
            settings.schemaDumpDiffLimit,
        )
        (required.values + settings.flywaySchema + settings.postgresImage + settings.postgresPortRange + customizations)
            .forEach { it.finalizeValueOnRead() }
        GeneratedPackages.of(project).add(settings.packageName)
        createGeneratorClasspath(project)
        val containers = containerSettings(project)
        val generate = project.tasks.register("generateJooq", JavaExec::class.java) {
            description = "Generates jOOQ classes from the migrations in a temporary Postgres container."
            mainClass.set("dev.pmcb.conventions.jooq.JooqGeneratorKt")
            outputs.dir(generatedClasses(project)).withPropertyName("generatedClasses")
            configureGenerator(this, settings, containers)
        }
        project.dependencies.add("api", "dev.pmcb:jooq-transactor:${SharedCatalog.pluginVersion}")
        project.tasks.withType(GenerateMavenPom::class.java).configureEach { doLast { rejectLibrary(this as GenerateMavenPom) } }
        project.afterEvaluate {
            val dump = if (settings.schemaDumpEnabled.get()) mapOf("schemaDumpFile" to settings.schemaDumpFile) else emptyMap()
            val missing = (required + dump).filterValues { !it.isPresent }.keys
            if (missing.isNotEmpty()) {
                throw GradleException("Set ${missing.joinToString()} in the jooqConventions block of $displayName.")
            }
            generate.configure {
                val names = listOf(settings.schemaName, settings.packageName).map { it.get() }
                configureArguments(this, settings, generatedClasses(project).get(), names + customizations(settings))
            }
            if (settings.schemaDumpEnabled.get()) registerSchemaDump(project, settings, containers)
            project.pluginManager.withPlugin("dev.pmcb.conventions.kotlin-lint") {
                project.extensions.getByType(KotlinLintExtension::class.java).generatedDirectories.from(generatedClasses(project))
            }
        }
        val sourceSets = project.extensions.getByType(SourceSetContainer::class.java)
        (sourceSets.getByName("main").extensions.getByName("kotlin") as SourceDirectorySet).srcDir(generate)
        sourceSets.getByName("test").resources.srcDir(sharedPostgresSettings(project, settings))
    }

    private fun createGeneratorClasspath(project: Project) {
        val catalog = SharedCatalog.of(project)
        val generator = project.configurations.create(GENERATOR) { isCanBeConsumed = false }
        val libraries = listOf("jooq-codegen", "flyway-core", "flyway-postgres", "postgres", "testcontainers-postgres", "logback-classic")
        libraries.forEach { project.dependencies.addProvider(generator.name, catalog.findLibrary(it).get()) }
        project.dependencies.add(generator.name, "org.jetbrains.kotlin:kotlin-stdlib:${SharedCatalog.version(catalog, "kotlin")}")
        project.dependencies.add(generator.name, project.files(SharedCatalog.jooqGenerator))
    }

    private fun configureGenerator(task: JavaExec, settings: JooqConventionsExtension, containers: TestcontainersSettings) {
        task.group = "build"
        task.classpath = task.project.configurations.getByName(GENERATOR)
        task.inputs.dir(settings.migrationsDirectory).withPropertyName("migrations").withPathSensitivity(PathSensitivity.RELATIVE)
        task.outputs.cacheIf { true }
        Testcontainers.configure(task.project, task, containers)
    }

    private fun configureArguments(task: JavaExec, settings: JooqConventionsExtension, output: FileSystemLocation, options: List<String>) {
        val (migrations, destination) = listOf(settings.migrationsDirectory.get(), output)
            .map { it.asFile.relativeTo(task.project.projectDir).path }
        val placeholders = settings.flywayPlaceholders.get()
        task.setArgs(
            listOf(migrations, settings.flywaySchema.get(), settings.postgresImage.get(), placeholders.size.toString()) +
                placeholders.flatMap { it.toPair().toList() } + destination + options,
        )
        settings.postgresPortRange.orNull?.let { task.environment(PORT_RANGE_VARIABLE, it) }
        task.systemProperties[DOCKER_API_PROPERTY]?.let { task.environment(DOCKER_API_PROPERTY, it) }
        task.systemProperties = task.systemProperties - DOCKER_API_PROPERTY
    }

    private fun registerSchemaDump(project: Project, settings: JooqConventionsExtension, containers: TestcontainersSettings) {
        val dump = project.layout.buildDirectory.file("generated/schema-dump/schema.sql")
        val generate = project.tasks.register("generateSchemaDump", JavaExec::class.java) {
            description = "Dumps the schema that the migrations create in a temporary Postgres container."
            mainClass.set("dev.pmcb.conventions.jooq.SchemaDumpKt")
            outputs.file(dump).withPropertyName("schemaDump")
            configureGenerator(this, settings, containers)
            val options = listOf(settings.schemaDumpHeader, settings.schemaDumpRestrictKey, settings.excludeFlywayHistory)
            configureArguments(this, settings, dump.get(), options.map { it.get().toString() })
        }
        val update = project.tasks.register("updateSchemaDump", UpdateSchemaDumpTask::class.java) {
            group = "build"
            description = "Writes the schema dump to the tracked file."
            generatedDump.set(generate.map { dump.get() })
            trackedDump.set(settings.schemaDumpFile)
        }
        val check = project.tasks.register("checkSchemaDump", CheckSchemaDumpTask::class.java) {
            group = "verification"
            description = "Fails when the tracked schema dump does not match the migrations."
            mustRunAfter(update)
            generatedDump.set(generate.map { dump.get() })
            trackedDump.set(settings.schemaDumpFile)
            diffLimit.set(settings.schemaDumpDiffLimit)
            updateCommand.set("./gradlew ${project.absoluteProjectPath("updateSchemaDump")}")
            outputs.upToDateWhen { true }
        }
        project.tasks.named("check").configure { dependsOn(check) }
    }

    private fun customizations(settings: JooqConventionsExtension): List<String> {
        val tables = listOf(settings.includedTables, settings.excludedTables).map { it.get().joinToString("\n|") }
        val forcedTypes = settings.forcedTypes.get().flatMap {
            listOf(it.userType, it.includeTypes, it.includeExpression, it.converter, it.binding).map(String?::orEmpty)
        }
        return tables + settings.deprecationOnUnknownTypes.get().toString() + forcedTypes
    }

    private fun generatedClasses(project: Project): Provider<Directory> = project.layout.buildDirectory.dir("generated/jooq")

    private fun containerSettings(project: Project): TestcontainersSettings {
        val containers = project.objects.newInstance(TestcontainersSettings::class.java)
        Testcontainers.setDefaults(containers)
        containers.testcontainersEnabled.set(true)
        project.pluginManager.withPlugin("dev.pmcb.conventions.testing") {
            val tests = project.extensions.getByType(TestConventionsExtension::class.java)
            containers.testcontainersImagePrefix.set(tests.testcontainersImagePrefix)
            containers.testcontainersMirrorMode.set(tests.testcontainersMirrorMode)
        }
        return containers
    }

    private fun sharedPostgresSettings(project: Project, settings: JooqConventionsExtension): FileCollection {
        val directory = project.layout.buildDirectory.dir("generated/postgres-settings")
        val write = project.tasks.register("writePostgresSettings", WriteProperties::class.java) {
            destinationFile.set(directory.map { it.file("conventions/postgres.properties") })
            property("image", settings.postgresImage)
            property("portRange", settings.postgresPortRange.orElse(""))
        }
        return project.files(directory).builtBy(write)
    }

    private companion object {
        const val GENERATOR = "jooqGenerator"
        const val DOCKER_API_PROPERTY = "api.version"
        const val PORT_RANGE_VARIABLE = "CONVENTIONS_POSTGRES_PORT_RANGE"
    }
}

private fun rejectLibrary(task: GenerateMavenPom) {
    if ("<artifactId>jooq-transactor</artifactId>" !in task.destination.readText()) return
    throw GradleException(
        "The POM of ${task.path} names dev.pmcb:jooq-transactor, which no public repository has. " +
            "Do not publish a module that applies dev.pmcb.conventions.jooq.",
    )
}

package conventions

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.Directory
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileCollection
import org.gradle.api.file.SourceDirectorySet
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.TaskProvider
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
}

class JooqPlugin : ConventionPlugin() {
    override fun applyConvention(project: Project) {
        applyRequired(project, "org.jetbrains.kotlin.jvm")
        val settings = project.extensions.create("jooqConventions", JooqConventionsExtension::class.java)
        settings.flywaySchema.convention(settings.schemaName)
        settings.postgresImage.convention("library/postgres:18-alpine")
        settings.deprecationOnUnknownTypes.convention(true)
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
        )
        (required.values + settings.flywaySchema + settings.postgresImage + settings.postgresPortRange + customizations)
            .forEach { it.finalizeValueOnRead() }
        GeneratedPackages.of(project).add(settings.packageName)
        val generate = registerGenerator(project, settings)
        project.dependencies.add("api", "dev.pmcb:jooq-transactor:${SharedCatalog.pluginVersion}")
        project.afterEvaluate {
            val missing = required.filterValues { !it.isPresent }.keys
            if (missing.isNotEmpty()) {
                throw GradleException("Set ${missing.joinToString()} in the jooqConventions block of $displayName.")
            }
            generate.configure { configureArguments(this, settings) }
            project.pluginManager.withPlugin("conventions.kotlin-lint") {
                project.extensions.getByType(KotlinLintExtension::class.java).generatedDirectories.from(generatedClasses(project))
            }
        }
        val sourceSets = project.extensions.getByType(SourceSetContainer::class.java)
        (sourceSets.getByName("main").extensions.getByName("kotlin") as SourceDirectorySet).srcDir(generate)
        sourceSets.getByName("test").resources.srcDir(sharedPostgresSettings(project, settings))
    }

    private fun registerGenerator(project: Project, settings: JooqConventionsExtension): TaskProvider<JavaExec> {
        val catalog = SharedCatalog.of(project)
        val generator = project.configurations.create("jooqGenerator") { isCanBeConsumed = false }
        val libraries = listOf("jooq-codegen", "flyway-core", "flyway-postgres", "postgres", "testcontainers-postgres", "logback-classic")
        libraries.forEach { project.dependencies.addProvider(generator.name, catalog.findLibrary(it).get()) }
        project.dependencies.add(generator.name, "org.jetbrains.kotlin:kotlin-stdlib:${SharedCatalog.version(catalog, "kotlin")}")
        project.dependencies.add(generator.name, project.files(SharedCatalog.jooqGenerator))
        val containers = containerSettings(project)
        return project.tasks.register("generateJooq", JavaExec::class.java) {
            group = "build"
            description = "Generates jOOQ classes from the migrations in a temporary Postgres container."
            classpath = generator
            mainClass.set("conventions.jooq.JooqGeneratorKt")
            inputs.dir(settings.migrationsDirectory).withPropertyName("migrations").withPathSensitivity(PathSensitivity.RELATIVE)
            outputs.dir(generatedClasses(project)).withPropertyName("generatedClasses")
            outputs.cacheIf { true }
            Testcontainers.configure(project, this, containers)
        }
    }

    private fun configureArguments(task: JavaExec, settings: JooqConventionsExtension) {
        val paths = listOf(settings.migrationsDirectory.get(), generatedClasses(task.project).get())
        val names = listOf(settings.schemaName, settings.flywaySchema, settings.packageName, settings.postgresImage)
        task.setArgs(
            paths.map { it.asFile.relativeTo(task.project.projectDir).path } +
                names.map { it.get() } +
                customizations(settings),
        )
        settings.postgresPortRange.orNull?.let { task.environment(PORT_RANGE_VARIABLE, it) }
        task.systemProperties[DOCKER_API_PROPERTY]?.let { task.environment(DOCKER_API_PROPERTY, it) }
        task.systemProperties = task.systemProperties - DOCKER_API_PROPERTY
    }

    private fun customizations(settings: JooqConventionsExtension): List<String> {
        val placeholders = settings.flywayPlaceholders.get()
        val tables = listOf(settings.includedTables, settings.excludedTables).map { it.get().joinToString("\n|") }
        val forcedTypes = settings.forcedTypes.get().flatMap {
            listOf(it.userType, it.includeTypes, it.includeExpression, it.converter, it.binding).map(String?::orEmpty)
        }
        return tables + settings.deprecationOnUnknownTypes.get().toString() +
            placeholders.size.toString() + placeholders.flatMap { it.toPair().toList() } + forcedTypes
    }

    private fun generatedClasses(project: Project): Provider<Directory> = project.layout.buildDirectory.dir("generated/jooq")

    private fun containerSettings(project: Project): TestcontainersSettings {
        val containers = project.objects.newInstance(TestcontainersSettings::class.java)
        Testcontainers.setDefaults(containers)
        containers.testcontainersEnabled.set(true)
        project.pluginManager.withPlugin("conventions.testing") {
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
        const val DOCKER_API_PROPERTY = "api.version"
        const val PORT_RANGE_VARIABLE = "CONVENTIONS_POSTGRES_PORT_RANGE"
    }
}

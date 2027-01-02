package dev.pmcb.conventions

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.FileCollection
import org.gradle.api.file.FileTreeElement
import org.gradle.api.file.SourceDirectorySet
import org.gradle.api.logging.StandardOutputListener
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.gradle.api.specs.Spec
import org.gradle.api.tasks.SourceSet
import org.gradle.api.tasks.SourceTask
import org.gradle.api.tasks.util.PatternFilterable
import org.gradle.kotlin.dsl.withGroovyBuilder
import java.io.File
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap

class KotlinLintPlugin : ConventionPlugin() {
    override fun applyConvention(project: Project) {
        SharedCatalog.of(project)
        listOf("org.jetbrains.kotlin.jvm", "dev.detekt", "org.jlleitschuh.gradle.ktlint").forEach { applyRequired(project, it) }
        KotlinLint(project).configure()
    }
}

internal abstract class DetektOutput : BuildService<BuildServiceParameters.None>

private class KotlinLint(private val project: Project) {
    private val lint = project.extensions.create("kotlinLint", KotlinLintExtension::class.java)
    private val sourceSets = project.extensions.getByType(JavaPluginExtension::class.java).sourceSets
    private val detektTasks = tasksOf("dev.detekt", "dev.detekt.gradle.Detekt")
    private val baselineTasks = tasksOf("dev.detekt", "dev.detekt.gradle.DetektCreateBaselineTask")
    private val ktlintTasks = tasksOf("org.jlleitschuh.gradle.ktlint", "org.jlleitschuh.gradle.ktlint.tasks.BaseKtLintCheckTask")
    private val sharedConfig = generatedConfig("detekt")
    private val testConfig = generatedConfig("detekt-tests")
    private val consumerConfig = project.files()
    private val analyzed: Provider<Set<String>> = project.provider {
        val names = lint.analyzedSourceSets.get()
        val unknown = names - sourceSets.names + (lint.additionalSources.keys - names)
        if (names.isEmpty() || unknown.isNotEmpty()) {
            throw GradleException(
                "kotlinLint in ${project.displayName} analyzes the source sets $names. The list must not be empty, " +
                    "and these names from analyzedSourceSets or additionalSources are not analyzed source sets: $unknown.",
            )
        }
        val unknownTests = lint.testSourceSets.get() - sourceSets.names
        if (unknownTests.isNotEmpty()) {
            throw GradleException("kotlinLint in ${project.displayName} has unknown source sets in testSourceSets: $unknownTests.")
        }
        names
    }

    fun configure() {
        lint.generatedDirectories.from(project.layout.buildDirectory)
        lint.analyzedSourceSets.convention(
            project.provider { sourceSets.filter { sourceRoots(it).isNotEmpty() }.map { it.name } },
        )
        lint.testSourceSets.add("test")
        lint.detektJvmTarget.convention(
            project.tasks.named("compileKotlin")
                .flatMap { it.member<Any>("compilerOptions").member<Property<Any>>("jvmTarget") }
                .map { it.member<String>("target") },
        )
        lint.baseline.convention(project.layout.projectDirectory.file("detekt-baseline.xml"))
        lint.enableKtorRules.convention(true)
        lint.enableJooqRules.convention(true)
        lint.testDependsOnDetekt.convention(true)
        lint.testDependsOnKtlint.convention(true)
        shareMoneyTokens()
        configureDetekt()
        configureKtlint()
        sourceSets.all { configureSourceSet(this) }
        project.tasks.named { it == "test" }.configureEach {
            dependsOn(lint.testDependsOnDetekt.map { if (it) listOf("detekt") else emptyList() })
            dependsOn(lint.testDependsOnKtlint.map { if (it) listOf("ktlintCheck") else emptyList() })
        }
    }

    private fun shareMoneyTokens() {
        val directory = project.layout.buildDirectory.dir("conventions/money-tokens")
        val generate = project.tasks.register("generateMoneyTokens") {
            val content = KotlinLintPlugin::class.java.getResource("/conventions/money-tokens.txt")!!.readText()
            inputs.property("content", content)
            outputs.dir(directory)
            doLast {
                val target = directory.get().file("conventions/money-tokens.txt").asFile
                target.parentFile.mkdirs()
                target.writeText(content)
            }
        }
        lint.moneyTokenResources.from(generate)
        lint.moneyTokenResources.disallowChanges()
    }

    private fun configureDetekt() {
        val detekt = project.extensions.getByName("detekt")
        val config = detekt.member<ConfigurableFileCollection>("config")
        consumerConfig.from(config.files, lint.detektConfig)
        config.setFrom(sharedConfig, consumerConfig)
        config.disallowChanges()
        detekt.member<Property<Boolean>>("buildUponDefaultConfig").set(true)
        detekt.member<Property<Any>>("baseline").set(lint.baseline)
        detekt.member<ConfigurableFileCollection>("source").setFrom()
        val archive = File(KotlinLintPlugin::class.java.protectionDomain.codeSource.location.toURI())
        project.dependencies.add("detektPlugins", project.files(archive))
        project.dependencies.addProvider(
            "detektPlugins",
            project.provider { SharedCatalog.of(project).findLibrary("detekt-rules-libraries").get().get() },
        )
        listOf("detekt", "detektBaseline").forEach { name ->
            project.tasks.named(name) {
                dependsOn(analyzed.map { sets -> sets.map { name + it.capitalized() } })
            }
        }
        detektTasks.configureEach {
            val reports = member<Any>("reports")
            mapOf("html" to true, "checkstyle" to true, "markdown" to false, "sarif" to false).forEach { (name, required) ->
                reports.member<Any>(name).member<Property<Boolean>>("required").set(required)
            }
            guardAnalysis(this as SourceTask, member("libraries"))
        }
        baselineTasks.configureEach { guardAnalysis(this as SourceTask, member("classpath")) }
    }

    private fun generatedConfig(name: String): FileCollection {
        val file = project.layout.buildDirectory.file("conventions/$name.yml")
        val suffix = name.split("-").joinToString("") { it.capitalized() }
        val generate = project.tasks.register("generate${suffix}Config") {
            val template = KotlinLintPlugin::class.java.getResource("/conventions/$name.yml")!!.readText()
            val content = lint.enableKtorRules.zip(lint.enableJooqRules) { ktor, jooq ->
                template.replace("enableKtorRules", "$ktor").replace("enableJooqRules", "$jooq")
            }
            inputs.property("content", content)
            outputs.file(file)
            doLast { file.get().asFile.writeText(content.get()) }
        }
        return project.files(generate)
    }

    private fun guardAnalysis(task: SourceTask, classpath: FileCollection) {
        task.usesService(
            project.gradle.sharedServices.registerIfAbsent("detektOutput", DetektOutput::class.java) { maxParallelUsages.set(1) },
        )
        task.member<Property<String>>("jvmTarget").set(lint.detektJvmTarget)
        task.exclude(generatedFiles())
        val path = task.path
        val output = StringBuilder()
        val listener = StandardOutputListener { output.append(it) }
        task.doFirst {
            if (classpath.none(File::exists)) {
                throw GradleException("$path has no classpath, so detekt would skip every rule that needs type resolution.")
            }
            logging.addStandardOutputListener(listener)
        }
        task.doLast {
            logging.removeStandardOutputListener(listener)
            if ("compiler errors found during analysis" in output) {
                throw GradleException("$path found code that does not resolve, so rules that need type resolution are unreliable.")
            }
        }
    }

    private fun configureKtlint() {
        val formatting = project.extensions.getByName("ktlint").member<MapProperty<String, String>>("additionalEditorconfig")
        val shared = Properties()
        KotlinLintPlugin::class.java.getResourceAsStream("/conventions/formatting.properties")!!.use(shared::load)
        formatting.set(shared.entries.associate { (name, value) -> name.toString() to value.toString() })
        formatting.putAll(lint.formattingOverrides)
        formatting.disallowChanges()
        val checkEditorConfig = project.tasks.register("checkEditorConfig", CheckEditorConfigTask::class.java) {
            sources.from(project.provider { ktlintTasks.map { it.member<FileCollection>("source") } })
            formattingRules.set(formatting)
        }
        ktlintTasks.configureEach {
            (this as PatternFilterable).exclude(generatedFiles())
            dependsOn(checkEditorConfig)
            mustRunAfter(project.tasks.named { it == "noCommentsFix" })
        }
    }

    private fun configureSourceSet(set: SourceSet) {
        val suffix = set.name.capitalized()
        val roots = project.provider { if (set.name in analyzed.get()) sourceRoots(set) else emptySet() }
        val additional = project.provider { lint.additionalSources[set.name]?.files.orEmpty() }
        val libraries = project.tasks.named(set.getCompileTaskName("kotlin"))
            .flatMap { it.member<ConfigurableFileCollection>("libraries").elements }
        val testLayer = lint.testSourceSets.map { if (set.name in it) listOf(testConfig) else emptyList() }
        val classpath = project.files(set.output.classesDirs, libraries, lint.additionalLintClasspath)
        val format = "${project.path.removeSuffix(":")}:runKtlintFormatOver${suffix}SourceSet"
        val formatters = formatters()
        formatters[format] = roots
        val sharing = project.provider { formatters.filterValues { overlap(it.get(), roots.get()) }.keys }

        listOf(
            detektTasks.named { it == "detekt$suffix" } to "libraries",
            baselineTasks.named { it == "detektBaseline$suffix" } to "classpath",
        ).forEach { (tasks, property) ->
            tasks.configureEach {
                (this as SourceTask).source(additional)
                member<ConfigurableFileCollection>(property).setFrom(classpath)
                member<ConfigurableFileCollection>("config").setFrom(sharedConfig, testLayer, consumerConfig)
                mustRunAfter(sharing)
            }
        }
        ktlintTasks.named { it == "runKtlintCheckOver${suffix}SourceSet" }.configureEach {
            withGroovyBuilder { "setSource"(roots) }
            mustRunAfter(sharing)
        }
        ktlintTasks.named { it == "runKtlintFormatOver${suffix}SourceSet" }.configureEach {
            withGroovyBuilder { "setSource"(roots) }
            mustRunAfter(sharing.map { paths -> paths.filter { it < format } })
        }
    }

    private fun generatedFiles(): Spec<FileTreeElement> {
        val generated = lint.generatedDirectories
        return Spec { generated.any(it.file::startsWith) }
    }

    private fun sourceRoots(set: SourceSet): Set<File> {
        val generated = lint.generatedDirectories.files
        val declared = (set.extensions.getByName("kotlin") as SourceDirectorySet).srcDirs
        return (declared + lint.additionalSources[set.name]?.files.orEmpty())
            .filterNot { root -> generated.any(root::startsWith) }.toSet()
    }

    @Suppress("UNCHECKED_CAST")
    private fun formatters(): MutableMap<String, Provider<Set<File>>> {
        val extra = project.rootProject.extensions.extraProperties
        val key = "conventions.formatters"
        if (!extra.has(key)) extra.set(key, ConcurrentHashMap<String, Provider<Set<File>>>())
        return extra.get(key) as MutableMap<String, Provider<Set<File>>>
    }

    private fun overlap(first: Set<File>, second: Set<File>): Boolean =
        first.any { one -> second.any { one.startsWith(it) || it.startsWith(one) } }

    @Suppress("UNCHECKED_CAST")
    private fun tasksOf(plugin: String, type: String) =
        project.tasks.withType(project.plugins.getPlugin(plugin).javaClass.classLoader.loadClass(type) as Class<Task>)

    @Suppress("UNCHECKED_CAST")
    private fun <T> Any.member(name: String): T = withGroovyBuilder { getProperty(name) } as T

    private fun String.capitalized(): String = replaceFirstChar { it.uppercaseChar() }
}

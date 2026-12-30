import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import java.lang.reflect.Modifier
import java.net.URLClassLoader
import java.time.Duration
import java.time.Instant
import java.util.Locale
import java.util.Properties
import javax.xml.parsers.DocumentBuilderFactory

plugins {
    `java-gradle-plugin`
    `kotlin-dsl`
    `version-catalog`
}

group = "conventions"
version = "0.1.0"

java {
    toolchain.languageVersion = JavaLanguageVersion.of(21)
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 17
}

repositories {
    mavenCentral()
}

catalog {
    versionCatalog {
        from(files("gradle/conventions.versions.toml"))
        version("gradle-conventions", project.version.toString())
    }
}

val kotestConfig = sourceSets.create("kotestConfig")

tasks.named<KotlinCompile>(kotestConfig.getCompileTaskName("kotlin")) {
    compilerOptions.jvmTarget = JvmTarget.JVM_1_8
}

tasks.named<JavaCompile>(kotestConfig.compileJavaTaskName) {
    options.release = 8
}

val kotestConfigJar = tasks.register<Jar>("kotestConfigJar") {
    archiveClassifier = "kotest-config"
    from(kotestConfig.output)
}

val writeRelease = tasks.register<WriteProperties>("writeRelease") {
    dependsOn(tasks.generateCatalogAsToml, kotestConfigJar)
    destinationFile = layout.buildDirectory.file("release/release.properties")
    property("version", project.version)
    property("catalog", tasks.generateCatalogAsToml.flatMap { it.outputFile.locationOnly }.map { it.asFile.absolutePath })
    property("kotestConfig", kotestConfigJar.map { it.archiveFile.get().asFile.absolutePath })
}

tasks.processResources {
    from(writeRelease) {
        into("conventions")
    }
}

val conventionPlugins = file("src/main/plugins").listFiles { file -> file.extension == "properties" }.orEmpty().associate {
    val descriptor = Properties().apply { load(providers.fileContents(layout.projectDirectory.file(it.path)).asText.get().reader()) }
    it.nameWithoutExtension to descriptor.getProperty("implementationClass").orEmpty().trim()
}

gradlePlugin {
    conventionPlugins.forEach { (pluginId, pluginClass) ->
        plugins.register(pluginId) {
            id = pluginId
            implementationClass = pluginClass
        }
    }
}

object ConventionIndex {
    private const val BEGIN = "<!-- conventions:begin -->"
    private const val END = "<!-- conventions:end -->"

    fun update(readme: String, ids: Set<String>): String {
        val begin = readme.indexOf(BEGIN)
        val end = readme.indexOf(END)
        if (begin < 0 || end < begin) throw GradleException("README.md must contain $BEGIN before $END.")
        return readme.substring(0, begin) + "$BEGIN\n" + render(ids) + readme.substring(end)
    }

    private fun render(ids: Set<String>): String {
        val byLetter = ids.groupBy { it.removePrefix("conventions.").first() }
        return (('a'..'z') + byLetter.keys).distinct().sorted().joinToString("") { letter ->
            "<!-- conventions:$letter -->\n" +
                byLetter[letter].orEmpty().sorted().joinToString("") { "- [`$it`](docs/conventions/$it.md)\n" }
        }
    }
}

abstract class CheckConventionFiles : DefaultTask() {
    @get:Input abstract val descriptors: MapProperty<String, String>
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val readme: RegularFileProperty
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val docs: ConfigurableFileCollection
    @get:Classpath abstract val classes: ConfigurableFileCollection
    @get:Classpath abstract val libraries: ConfigurableFileCollection

    @TaskAction
    fun check() {
        val declared = descriptors.get()
        val implemented = pluginClasses()
        val documented = docs.files.map { it.nameWithoutExtension }.toSet()
        val current = readme.get().asFile.readText()
        val problems = (implemented - declared.values.toSet()).map { "$it has no descriptor in src/main/plugins." } +
            declared.filterValues { it !in implemented }.map { (id, name) ->
                "src/main/plugins/$id.properties names '$name', which is not a plugin class."
            } +
            (declared.keys - documented).map { "$it has no docs/conventions/$it.md." } +
            (documented - declared.keys).map { "docs/conventions/$it.md has no descriptor in src/main/plugins." } +
            listOf("The index in README.md is stale. Run ./gradlew updateConventionIndex.")
                .filter { ConventionIndex.update(current, declared.keys) != current }
        if (problems.isNotEmpty()) throw GradleException(problems.joinToString("\n"))
    }

    private fun pluginClasses(): Set<String> {
        val names = mutableListOf<String>()
        classes.asFileTree.visit {
            if (name.endsWith(".class")) names += path.removeSuffix(".class").replace('/', '.')
        }
        val urls = (classes + libraries).map { it.toURI().toURL() }.toTypedArray()
        return URLClassLoader(urls, Plugin::class.java.classLoader).use { loader ->
            names.filter {
                val type = loader.loadClass(it)
                Plugin::class.java.isAssignableFrom(type) && !Modifier.isAbstract(type.modifiers)
            }.toSet()
        }
    }
}

val updateConventionIndex = tasks.register("updateConventionIndex") {
    group = "documentation"
    val ids = conventionPlugins.keys.toSet()
    val readme = file("README.md")
    inputs.property("ids", ids)
    outputs.file(readme)
    doLast { readme.writeText(ConventionIndex.update(readme.readText(), ids)) }
}

val checkConventionFiles = tasks.register<CheckConventionFiles>("checkConventionFiles") {
    group = "verification"
    mustRunAfter(updateConventionIndex)
    descriptors = conventionPlugins
    readme = file("README.md")
    docs.from(fileTree("docs/conventions") { include("*.md") })
    classes.from(sourceSets.main.map { it.output.classesDirs })
    libraries.from(configurations.compileClasspath)
    outputs.upToDateWhen { true }
}

tasks.check { dependsOn(checkConventionFiles) }

abstract class CheckTestBudget : DefaultTask() {
    @get:InputFiles @get:SkipWhenEmpty @get:PathSensitive(PathSensitivity.NONE) abstract val results: ConfigurableFileCollection
    @get:Input abstract val classSeconds: Property<Int>
    @get:Input abstract val totalSeconds: Property<Int>

    private class Suite(val name: String, val start: Instant, val time: Duration)

    @TaskAction
    fun check() {
        val suites = results.files.map(::read).sortedByDescending { it.time }
        val total = Duration.between(suites.minOf { it.start }, suites.maxOf { it.start + it.time })
        logger.lifecycle("Tests took ${seconds(total)}. Slowest classes:")
        suites.take(10).forEach { logger.lifecycle("  ${seconds(it.time)} ${it.name}") }
        val problems = suites.filter { it.time > Duration.ofSeconds(classSeconds.get().toLong()) }
            .map { "${it.name} took ${seconds(it.time)}, over the class budget of ${classSeconds.get()} s." } +
            listOf("The tests took ${seconds(total)}, over the total budget of ${totalSeconds.get()} s.")
                .filter { total > Duration.ofSeconds(totalSeconds.get().toLong()) }
        if (problems.isNotEmpty()) {
            throw GradleException(problems.joinToString("\n") + "\nTo measure again, run ./gradlew test --rerun checkTestBudget.")
        }
    }

    private fun read(file: File): Suite {
        val suite = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
        val time = Duration.ofMillis((suite.getAttribute("time").toDouble() * 1000).toLong())
        return Suite(suite.getAttribute("name"), Instant.parse(suite.getAttribute("timestamp")), time)
    }

    private fun seconds(time: Duration): String = "%.1f s".format(Locale.ROOT, time.toMillis() / 1000.0)
}

val checkTestBudget = tasks.register<CheckTestBudget>("checkTestBudget") {
    group = "verification"
    classSeconds = 60
    totalSeconds = 180
    results.from(tasks.test.map { test -> test.reports.junitXml.outputLocation.asFileTree.matching { include("*.xml") } })
    outputs.upToDateWhen { true }
}

tasks.check { dependsOn(checkTestBudget) }

dependencies {
    implementation("com.google.code.gson:gson:2.14.0")
    implementation("org.ec4j.core:ec4j-core:1.1.1")
    "kotestConfigCompileOnly"(conventions.kotest.runner.junit5)
    compileOnly("dev.detekt:detekt-api:2.0.0-alpha.7")
    compileOnly("dev.detekt:detekt-kotlin-analysis-api:2.0.0-alpha.7")
    testImplementation("org.junit.jupiter:junit-jupiter:5.13.4")
    testImplementation("dev.detekt:detekt-api:2.0.0-alpha.7")
    testImplementation("dev.detekt:detekt-kotlin-analysis-api:2.0.0-alpha.7")
    testImplementation("dev.detekt:detekt-test:2.0.0-alpha.7")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.validatePlugins {
    enableStricterValidation = true
    failOnWarning = true
}

tasks.test {
    useJUnitPlatform()
    mustRunAfter(updateConventionIndex)
    inputs.files(".claude/settings.json", "build.gradle.kts", "settings.gradle.kts", "README.md", "gradle/conventions.versions.toml")
        .withPropertyName("producerBuild")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.files("src/main", "src/kotestConfig", "docs/conventions")
        .withPropertyName("producerSources")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    dependsOn("pluginDescriptors")
    val jdk17Home = javaToolchains.launcherFor {
        languageVersion.set(JavaLanguageVersion.of(17))
    }.map { it.metadata.installationPath.asFile.absolutePath }
    systemProperty("jdk17.home", jdk17Home.get())
    val testSlots = maxOf(4, Runtime.getRuntime().availableProcessors() / 2)
    systemProperty("junit.jupiter.execution.parallel.enabled", true)
    systemProperty("junit.jupiter.execution.parallel.mode.classes.default", "concurrent")
    systemProperty("junit.jupiter.execution.parallel.config.strategy", "fixed")
    systemProperty("junit.jupiter.execution.parallel.config.fixed.parallelism", testSlots)
    systemProperty("junit.jupiter.execution.parallel.config.fixed.max-pool-size", testSlots)
}

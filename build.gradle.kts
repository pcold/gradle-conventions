import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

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

val jooqGenerator = sourceSets.create("jooqGenerator")

val jooqGeneratorJar = tasks.register<Jar>("jooqGeneratorJar") {
    archiveClassifier = "jooq-generator"
    from(jooqGenerator.output)
}

val writeRelease = tasks.register<WriteProperties>("writeRelease") {
    dependsOn(tasks.generateCatalogAsToml, kotestConfigJar, jooqGeneratorJar)
    destinationFile = layout.buildDirectory.file("release/release.properties")
    property("version", project.version)
    property("catalog", tasks.generateCatalogAsToml.flatMap { it.outputFile.locationOnly }.map { it.asFile.absolutePath })
    property("kotestConfig", kotestConfigJar.map { it.archiveFile.get().asFile.absolutePath })
    property("jooqGenerator", jooqGeneratorJar.map { it.archiveFile.get().asFile.absolutePath })
}

tasks.processResources {
    from(writeRelease) {
        into("conventions")
    }
}

gradlePlugin {
    plugins.register("placeholder") {
        id = "conventions.placeholder"
        implementationClass = "conventions.PlaceholderPlugin"
    }
    plugins.register("frontend") {
        id = "conventions.frontend"
        implementationClass = "conventions.FrontendPlugin"
    }
    plugins.register("settings") {
        id = "conventions.settings"
        implementationClass = "conventions.SharedSettingsPlugin"
    }
    plugins.register("build-id") {
        id = "conventions.build-id"
        implementationClass = "conventions.BuildIdPlugin"
    }
    plugins.register("diffSize") {
        id = "conventions.diff-size"
        implementationClass = "conventions.DiffSizePlugin"
    }
    plugins.register("no-comments") {
        id = "conventions.no-comments"
        implementationClass = "conventions.NoCommentsPlugin"
    }
    plugins.register("kotlin-jvm") {
        id = "conventions.kotlin-jvm"
        implementationClass = "conventions.KotlinJvmPlugin"
    }
    plugins.register("kotlin-lint") {
        id = "conventions.kotlin-lint"
        implementationClass = "conventions.KotlinLintPlugin"
    }
    plugins.register("testing") {
        id = "conventions.testing"
        implementationClass = "conventions.TestingPlugin"
    }
    plugins.register("migrations") {
        id = "conventions.migrations"
        implementationClass = "conventions.MigrationsPlugin"
    }
    plugins.register("jooq") {
        id = "conventions.jooq"
        implementationClass = "conventions.JooqPlugin"
    }
    plugins.register("claude-setup") {
        id = "conventions.claude-setup"
        implementationClass = "conventions.ClaudeSetupPlugin"
    }
}

dependencies {
    implementation("com.google.code.gson:gson:2.14.0")
    implementation("org.ec4j.core:ec4j-core:1.1.1")
    "kotestConfigCompileOnly"(conventions.kotest.runner.junit5)
    "jooqGeneratorCompileOnly"(conventions.jooq.codegen)
    "jooqGeneratorCompileOnly"(conventions.flyway.core)
    "jooqGeneratorCompileOnly"(conventions.testcontainers.postgres)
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
    inputs.files(".claude/settings.json", "build.gradle.kts", "settings.gradle.kts", "README.md", "gradle/conventions.versions.toml")
        .withPropertyName("producerBuild")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.files("src/main", "src/kotestConfig", "src/jooqGenerator")
        .withPropertyName("producerSources")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    dependsOn("pluginDescriptors")
    val jdk17Home = javaToolchains.launcherFor {
        languageVersion.set(JavaLanguageVersion.of(17))
    }.map { it.metadata.installationPath.asFile.absolutePath }
    systemProperty("jdk17.home", jdk17Home.get())
}

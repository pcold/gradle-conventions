import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm")
    `maven-publish`
}

group = "dev.pmcb"
version = rootProject.version

repositories {
    mavenCentral()
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(21)
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    explicitApi()
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

dependencies {
    api(conventions.jooq)
    implementation(conventions.kotlinx.coroutines.core)
}

val library = publishing.publications.create<MavenPublication>("library") { from(components["java"]) }

tasks.withType<GenerateModuleMetadata>().configureEach { enabled = false }

tasks.register<Sync>("writeRepository") {
    val pom = tasks.named<GenerateMavenPom>("generatePomFileForLibraryPublication")
    val pomName = "${library.artifactId}-${library.version}.pom"
    into(layout.buildDirectory.dir("repository"))
    into("${library.groupId.replace('.', '/')}/${library.artifactId}/${library.version}") {
        from(tasks.jar)
        from(pom) { rename { pomName } }
    }
}

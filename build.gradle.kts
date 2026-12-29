import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    `java-gradle-plugin`
    `kotlin-dsl`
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

gradlePlugin {
    plugins.register("placeholder") {
        id = "conventions.placeholder"
        implementationClass = "conventions.PlaceholderPlugin"
    }
    plugins.register("build-id") {
        id = "conventions.build-id"
        implementationClass = "conventions.BuildIdPlugin"
    }
}

dependencies {
    testImplementation("org.junit.jupiter:junit-jupiter:5.13.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    inputs.files("build.gradle.kts", "settings.gradle.kts", "README.md")
        .withPropertyName("producerBuild")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir("src/main")
        .withPropertyName("producerSources")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    dependsOn("pluginDescriptors")
    val jdk17Home = javaToolchains.launcherFor {
        languageVersion.set(JavaLanguageVersion.of(17))
    }.map { it.metadata.installationPath.asFile.absolutePath }
    systemProperty("jdk17.home", jdk17Home.get())
}

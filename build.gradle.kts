plugins {
    `java-gradle-plugin`
    `kotlin-dsl`
}

group = "conventions"
version = "0.1.0"

java {
    toolchain.languageVersion = JavaLanguageVersion.of(21)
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
    inputs.files("build.gradle.kts", "settings.gradle.kts")
        .withPropertyName("producerBuild")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir("src/main")
        .withPropertyName("producerSources")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

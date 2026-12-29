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
    plugins.register("no-comments") {
        id = "conventions.no-comments"
        implementationClass = "conventions.NoCommentsPlugin"
    }
}

dependencies {
    implementation("dev.detekt:detekt-gradle-plugin:2.0.0-alpha.7")
    compileOnly("dev.detekt:detekt-api:2.0.0-alpha.7")
    testImplementation("org.junit.jupiter:junit-jupiter:5.13.4")
    testImplementation("dev.detekt:detekt-api:2.0.0-alpha.7")
    testImplementation("dev.detekt:detekt-test:2.0.0-alpha.7")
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

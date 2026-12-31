## Why

- Each project otherwise keeps its own versions of Kotlin, detekt, ktlint, Kover and Kotest, and can pick a combination that the convention plugins were not tested with.
- A catalog that is copied into a project goes stale when the plugins are updated. This plugin takes the catalog from the same release, and the build fails when the two versions differ.
- Build plugins can bring old Jackson, FreeMarker and Guava versions with known vulnerabilities, and ktlint does the same with Logback. A project otherwise adds a constraint for each one. This plugin raises them to a security floor.

## Usage

The settings plugin imports the shared version catalog as `conventions`. To use another name, set `conventions.catalog` in `gradle.properties`. It also declares the repository of the `dev.pmcb` libraries in the plugin checkout, in the settings file or in each project, wherever Gradle reads your own repositories from.

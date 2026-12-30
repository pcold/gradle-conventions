Apply `conventions.application` next to the Shadow plugin, `alias(conventions.plugins.shadow)`, in each module that runs as an application. It applies Gradle's `application` plugin, and `check` builds the fat JAR. The `applicationConventions` extension belongs to that module only:

| Setting | Default |
| --- | --- |
| `mainClass` | required; also the main class of the `application` extension, which cannot set another |
| `archiveBaseName` | `base.archivesName`, which is the project name unless you change it; the file is `<archiveBaseName>-<version>-all.jar`, without the version if the project has none |
| `archiveFileName` | not set; the exact file name, instead of `archiveBaseName` |
| `fatJarTask` | `"shadowJar"`, or set `"buildFatJar"` with the Ktor plugin; the task that `check` depends on |
| `checkFatJarEnabled` | `true` |
| `zip64` | `true` |
| `mergeServiceFiles` | `true`; merges `META-INF/services` files, and must stay `true` with the Ktor plugin |
| `developmentPropertiesFile` | `"dev.properties"`; relative to the root project |
| `emptyPropertyBehavior` | `EmptyPropertyBehavior.IGNORE`; `EmptyPropertyBehavior.PASS_THROUGH` sets empty values too, and needs `import conventions.EmptyPropertyBehavior` |

`zip64` and `mergeServiceFiles` apply to every `ShadowJar` task in the module. With the Ktor plugin, `shadowJar` and `buildFatJar` produce the same file, and the name and Zip64 settings in `ktor.fatJar` cannot be changed.

The `run` task gets the entries of the development properties file as environment variables. They replace inherited variables. The file is read as UTF-8 and may be missing. In a Git repository, the task fails unless Git confirms that the file is ignored. Outside a repository, the file is loaded without that check. For another `JavaExec` task, call `applicationConventions.loadDevelopmentEnvironment(this)` in its configuration.

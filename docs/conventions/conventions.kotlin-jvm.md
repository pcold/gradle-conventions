## Why

- Each module otherwise repeats the Java toolchain, the JVM target, and the Kotlin language and API versions. A module that misses an update compiles for another version than the rest.
- Without `-Xjsr305=strict`, a wrong use of a Java API with JSR-305 null annotations is only a warning, and the null fails at run time. The plugin sets the flag.
- Without `-Xconsistent-data-class-copy-visibility`, `copy` stays public on a data class with a private constructor, so callers can skip the checks in its factory. The plugin sets the flag.
- Without `-Xmx`, the Gradle daemon gets 512 MiB, and a larger build runs out of memory. A setting in a user's Gradle home can also lower the heap on one machine. `checkDaemonHeap` reports both.

## Usage

Apply `conventions.kotlin-jvm` in each Kotlin module, next to the Kotlin plugin. The `kotlinJvm` extension belongs to that module only:

| Setting | Default |
| --- | --- |
| `javaVersion` | `25` |
| `languageVersion` | `"2.3"` |
| `apiVersion` | the language version |
| `contextParameters` | `false` |
| `compilerFlags`, `disabledCompilerFlags` | empty |
| `explicitApi()`, `serialization()` | not called |
| `daemonHeapFloor` | `"2g"`; `daemonHeapFloor` in `gradle.properties` takes precedence |
| `daemonHeapCheckEnabled` | `true`, or `daemonHeapCheckEnabled` in `gradle.properties` |

The toolchain resolver downloads the JDK for `javaVersion` when it is not installed.

The plugin adds `checkDaemonHeap` to `check`. It fails when the root `gradle.properties` has no `-Xmx` in `org.gradle.jvmargs`, or when that value or the running daemon's heap is below the floor. It runs once per build, so without a floor in `gradle.properties` the highest `daemonHeapFloor` of any module applies.

`serialization()` needs `alias(conventions.plugins.kotlin.serialization) apply false` in the `plugins` block.

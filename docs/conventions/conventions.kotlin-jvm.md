## Why

- Each module otherwise repeats the Java toolchain, the JVM target, and the Kotlin language and API versions. A module that misses an update compiles for another version than the rest.
- Without `-Xjsr305=strict`, a wrong use of a Java API with JSR-305 null annotations is only a warning, and the null can fail at run time. The plugin sets the flag.
- Without `-Xmx`, the Gradle daemon gets 512 MiB, and a larger build can run out of memory. A setting in a user's Gradle home can also lower the heap on one machine. `checkDaemonHeap` reports both.
- `kotlin.Result` has no type for its error, so a caller cannot see which failures to handle. The plugin adds a result type that names the error, so projects do not each write their own.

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

## Result

The plugin adds the type `dev.pmcb.result.Result<T, E>` to the `api` configuration of the module. It is either `Result.Ok(value)` or `Result.Err(error)`, and has the functions `map`, `flatMap`, `mapError` and `getOrElse`. Import it by name, because Kotlin otherwise resolves `Result` to `kotlin.Result`:

```kotlin
import dev.pmcb.result.Result

sealed interface OrderError {
    data class NotFound(val id: Long) : OrderError
}

fun quantity(quantities: Map<Long, Int>, id: Long): Result<Int, OrderError> =
    quantities[id]?.let { Result.Ok(it) } ?: Result.Err(OrderError.NotFound(id))
```

[`conventions.kotlin-lint`](conventions.kotlin-lint.md) requires `E` to be a sealed type. The library has the coordinates `dev.pmcb:result`, but the plugin adds the file from its checkout, because no remote repository has the library yet. A POM or a Gradle module that you publish therefore does not name it.

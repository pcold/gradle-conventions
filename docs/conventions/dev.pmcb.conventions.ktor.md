## Why

- `queryParameters["limit"]?.toIntOrNull()` is `null` both when the parameter is absent and when its value is malformed. A request with `limit=five` then gets the default limit instead of an error.
- Ktor has no function that parses an optional query parameter and reports a malformed value in the return type. The plugin adds one, so projects do not each write their own.
- [`dev.pmcb.conventions.kotlin-lint`](dev.pmcb.conventions.kotlin-lint.md) reports the unsafe form and recommends this function. With this plugin, the recommended function is there without any detekt configuration.

## Usage

Apply `dev.pmcb.conventions.ktor` next to the Kotlin plugin in each module that reads query parameters. It has no settings. It adds these libraries to the `api` configuration of the module:

- `ktor-server-core`, in the version of the shared catalog.
- The query parameter functions in the package `dev.pmcb.conventions.ktor`.
- The type [`dev.pmcb.conventions.result.Result`](dev.pmcb.conventions.kotlin-jvm.md#result), which the functions return.

## Query parameters

Both functions extend `ApplicationCall`. They take the name of the parameter and a function that parses its text, and that returns `null` for a malformed value:

| Function | Absent | Malformed | Valid |
| --- | --- | --- | --- |
| `optionalQueryParam` | `Result.Ok(null)` | `Result.Err(QueryParamError.Invalid(name))` | `Result.Ok(value)` |
| `requiredQueryParam` | `Result.Err(QueryParamError.Missing(name))` | `Result.Err(QueryParamError.Invalid(name))` | `Result.Ok(value)` |

An empty value, as in `?limit=`, is not absent. The parse function gets the empty text. If a parameter occurs more than once, the functions read the first value. The errors hold the name of the parameter and not the submitted text:

```kotlin
import dev.pmcb.conventions.ktor.optionalQueryParam
import dev.pmcb.conventions.result.Result
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingContext
import io.ktor.server.routing.get

fun Route.itemRoutes() {
    get("/items") { listItems() }
}

private suspend fun RoutingContext.listItems() {
    when (val limit = call.optionalQueryParam("limit", String::toIntOrNull)) {
        is Result.Ok -> call.respondText("At most ${limit.value ?: 50} items")
        is Result.Err -> call.respondText("Invalid parameter ${limit.error.name}", status = HttpStatusCode.BadRequest)
    }
}
```

The function library is a file in the plugin checkout, so a POM or a Gradle module that you publish does not name it.

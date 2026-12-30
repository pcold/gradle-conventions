Apply `conventions.kotlin-lint` in each Kotlin module, next to the Kotlin plugin, `alias(conventions.plugins.detekt)` and `alias(conventions.plugins.ktlint)`. In a multi-module build, the root project can declare those three with `apply false`. `check` fails on every detekt or ktlint violation, and also when detekt has no classpath or meets code that does not resolve. The `kotlinLint` extension belongs to that module only:

| Setting | Default |
| --- | --- |
| `analyzedSourceSets` | every source set with a directory that is not generated |
| `testSourceSets` | `"test"`; add your other test source sets with `testSourceSets.add`, whatever their directories |
| `generatedDirectories` | the build directory; code inside these directories is not analyzed or formatted |
| `additionalSources("main")` | empty; directories to analyze and format with that source set |
| `additionalLintClasspath` | empty; added to the compile classpath of each source set |
| `detektJvmTarget` | the JVM target of `compileKotlin` |
| `detektConfig` | empty; files layered over the shared detekt configuration |
| `baseline` | `detekt-baseline.xml` in the module |
| `formattingOverrides` | empty; `.editorconfig` properties that replace or extend the [shared formatting rules](../../src/main/resources/conventions/formatting.properties) |
| `testDependsOnDetekt`, `testDependsOnKtlint` | `true` |

`detekt` runs one task per source set, such as `detektMain`. `detektBaseline` writes one baseline per source set, such as `detekt-baseline-main.xml`. A source set without its own file uses `baseline`. The build fails when a module changes `detekt.config` or `ktlint.additionalEditorconfig` directly, because that would drop the shared rules.

The shared detekt configuration turns on these rules in the `conventions` rule set:

| Rule | Reports | Options |
| --- | --- | --- |
| `ApplyOnDataClass` | `apply` on a data class | |
| `CaughtExceptionLogging` | a `catch` with neither a `throw` nor a log at `warn` or `error` that carries the throwable, except in test sources; `error()` drops the cause, so it does not count | `loggerTypes`: replaces the logger types, by default those of kotlin-logging and SLF4J |
| `ChainDepth` | a chain with too many `?.` operators, or too many of the scope functions `let`, `also`, `run`, `apply` and `with` in a row | `maxLinks`: the highest number allowed of each, `3` by default |
| `ElseIfChain` | an `if` / `else if` chain with too many branches | `maxBranches`: the highest number allowed, `2` by default |
| `ForbiddenSuppress/Waiver` | a `@Suppress` that covers a rule of the `conventions` or `NoComments` rule set, or `all`, by name, prefix or alias, without a reason that `conventions.no-comments` accepts | `additionalRuleSetIds`: more rule sets whose suppressions need a reason, such as your own; an unknown ID fails the build |
| `ListIndexing` | `list[index]`, except in test sources | |
| `MoneyAsBinaryFloat` | a property, parameter, function or destructured value of type `Double` or `Float` with a money word in its name | `moneyTokens`: replaces the [default words](../../src/main/resources/conventions/money-tokens.txt); `additionalMoneyTokens`: adds to them |
| `PositionalBoolean` | a Boolean argument without its name, unless the parameter is a `vararg`, is declared with a generic type, has no stable name or belongs to `require` or `check` | |
| `VarInProduction` | `var`, except in test sources | |

Each rule also takes detekt's `active` and `excludes` options. An `excludes` list replaces the shared one. Test sources are `src/test`, `src/*Test`, `src/testFixtures` and every source set in `testSourceSets`. `@Suppress` cannot silence `ForbiddenSuppress/Waiver`:

```yaml
conventions:
  ForbiddenSuppress/Waiver:
    additionalRuleSetIds: ['my-rules']
  MoneyAsBinaryFloat:
    additionalMoneyTokens: ['payout']
  VarInProduction:
    excludes: []
```

To read the default money words in tests, add `testRuntimeOnly(kotlinLint.moneyTokenResources)` to `dependencies` and load `/conventions/money-tokens.txt` from the classpath.

These further rules of the `conventions` rule set are off until a `detektConfig` file turns them on:

| Rule | Reports | Options |
| --- | --- | --- |
| `RouteDispatcherShape` | in `routing { }`, anything but a call to a route function, directly or inside `route(...) { }` or an `if` without `else`; in a `Route.xxxRoutes()` or `Routing.xxxRoutes()` function, a verb such as `get` whose lambda is not one call to a private `RoutingContext` function in the same file | `routeFunctionSuffix`: `"Routes"` |
| `SealedResultError` | a result type whose last type argument, the error, is a class that is neither sealed nor a final subtype of a sealed type; a function that returns `kotlin.Result` | `resultType`, `resultTypes` |
| `SilentQueryParam` | a call chained with `?.` on `queryParameters[...]` | `queryParserFunction`, `queryParserFunctions`: the functions that the message recommends |
| `TransactorInWithContext` | a call to a member of the transaction type, declared or inherited, in the lambda of `kotlinx.coroutines.withContext` | `transactionType`, `transactionTypes` |

The last three need the option with the singular name, and detekt fails without it. The plural option adds more names, for example from other modules. Every name must be fully qualified. A type must be a class or an interface, because a type alias matches nothing, and neither does a type that a module cannot resolve. `TransactorInWithContext` ignores a smart cast to the transaction type when the original type already has the method. Exclude the file that defines a query parser yourself:

```yaml
conventions:
  RouteDispatcherShape:
    active: true
  SealedResultError:
    active: true
    resultType: 'sample.result.Result'
    resultTypes: ['sample.jobs.JobResult']
  SilentQueryParam:
    active: true
    excludes: ['**/QueryParams.kt']
    queryParserFunction: 'sample.http.optionalQueryParam'
  TransactorInWithContext:
    active: true
    transactionType: 'sample.db.Transactor'
```

To run other rule sets next to the shared one, add them to `detektPlugins`, for example `detektPlugins(project(":my-rules"))`, and turn on their rules in a `detektConfig` file. Compile such a module for the Java version that runs Gradle or an older one, because detekt loads it into the Gradle process.

ktlint gets the shared formatting rules without an `.editorconfig` file. When an `.editorconfig` file sets one of them to another value, `checkEditorConfig` fails.

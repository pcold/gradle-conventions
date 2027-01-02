## Why

- Each project otherwise maintains its own detekt and ktlint configuration, and a rule that one project adds after a bug does not reach the others.
- detekt without a classpath skips the rules that need types and still passes. Here the build fails.
- In production code, the rules reject code that compiles and then fails or misleads at run time, such as money in a `Double`, a cast that throws, or a `catch` that drops the exception.
- A `@Suppress` without a reason leaves the next reader unable to tell whether it is still needed. The build rejects one on a rule of the `conventions` rule set.

## Usage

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
| `enableKtorRules` | `true`; forbids Ktor's dependency injection plugin and its Gson and Jackson converters |
| `enableJooqRules` | `true`; forbids opening jOOQ transactions directly |
| `baseline` | `detekt-baseline.xml` in the module |
| `formattingOverrides` | empty; `.editorconfig` properties that replace or extend the [shared formatting rules](../../src/main/resources/conventions/formatting.properties) |
| `testDependsOnDetekt`, `testDependsOnKtlint` | `true` |

`detekt` runs one task per source set, such as `detektMain`. `detektBaseline` writes one baseline per source set, such as `detekt-baseline-main.xml`. A source set without its own file uses `baseline`. The build fails when a module changes `detekt.config` or `ktlint.additionalEditorconfig` directly, because that would drop the shared rules.

The [shared detekt rules](../../src/main/resources/conventions/detekt.yml) extend detekt's default configuration. They forbid Spring, Jackson, Arrow, JPA, the Koin, Kodein, Dagger and Guice dependency injection frameworks, the `javax.inject` and `jakarta.inject` packages, and the assertions of JUnit, `kotlin.test`, AssertJ and Hamcrest. They also forbid `@Throws` and the Java annotations that Kotlin replaces, such as `java.lang.Deprecated`. `!!` is reported in all sources, including tests. Outside test sources they forbid imports of reflection APIs, `CompletableFuture` and `Executors`, calls to `runBlocking`, `runCatching`, `thread` and `CoroutineScope`, direct jOOQ transactions, and `first` and `single` on collections and sequences. Each of these bans has a name, such as `ForbiddenImport/arrow`. detekt prints it with the violation, and `@Suppress("ForbiddenImport/arrow")` needs the full name.

A file in `detektConfig` changes only the entries and options that it names, so it can add bans, turn off single entries and change thresholds. A list option replaces the shared list:

```yaml
complexity:
  LargeClass:
    excludes: ['**/test/**']
coroutines:
  InjectDispatcher:
    dispatcherNames: [IO, Default, Main, Unconfined]
style:
  CanBeNonNullable:
    active: false
  ForbiddenImport/arrow:
    active: false
  ForbiddenImport/local:
    active: true
    forbiddenImports:
      - value: java.util.Vector
        reason: Use a list.
```

`ForbiddenAnnotation` with `annotations` and `ForbiddenMethodCall` with `methods` work in the same way. Give an added ban a name that the shared rules do not use, so that it does not replace a shared list. Set `active: true` and check the option names, because detekt does not validate the options of a named entry. A rule or rule set that detekt does not know fails the build.

The shared detekt configuration also turns on these rules in the `conventions` rule set:

| Rule | Reports | Options |
| --- | --- | --- |
| `ApplyOnDataClass` | `apply` on a data class | |
| `CaughtExceptionLogging` | a `catch` with neither a `throw` nor a log at `warn` or `error` that carries the throwable, except in test sources; `error()` drops the cause, so it does not count | `loggerTypes`: replaces the logger types, by default those of kotlin-logging and SLF4J |
| `ChainDepth` | a chain with too many `?.` operators, or too many of the scope functions `let`, `also`, `run`, `apply` and `with` in a row | `maxLinks`: the highest number allowed of each, `3` by default |
| `ElseIfChain` | an `if` / `else if` chain with too many branches | `maxBranches`: the highest number allowed, `2` by default |
| `ForbiddenSuppress/Waiver` | a `@Suppress` that covers a rule of the `conventions` or `NoComments` rule set, or `all`, by name, prefix or alias, without a reason that `conventions.no-comments` accepts | `additionalRuleSetIds`: more rule sets whose suppressions need a reason, such as your own; an unknown ID fails the build |
| `FullyQualifiedReference` | a type, function or property written with its package instead of an import | `allowedReferences`: names that may be written with their package, such as `java.sql.Date`; for a nested type, name the outermost one |
| `ListIndexing` | `list[index]`, except in test sources | |
| `MoneyAsBinaryFloat` | a property, parameter, function or destructured value of type `Double` or `Float` with a money word in its name | `moneyTokens`: replaces the [default words](../../src/main/resources/conventions/money-tokens.txt); `additionalMoneyTokens`: adds to them |
| `NonLocalReturn` | an unlabeled `return` that leaves the enclosing function from inside a lambda, unless it is the lambda's only statement | |
| `PositionalBoolean` | a Boolean argument without its name, unless the parameter is a `vararg`, is declared with a generic type, has no stable name or belongs to `require` or `check` | |
| `RouteDispatcherShape` | except in test sources: in `routing { }`, anything but a call to a route function, directly or inside `route(...) { }` or an `if` without `else`; in a `Route.xxxRoutes()` or `Routing.xxxRoutes()` function, a verb such as `get`, called without a receiver or on `this`, whose lambda is not one call to a private `RoutingContext` function in the same file | `routeFunctionSuffix`: `"Routes"` |
| `SealedResultError` | except in test sources: a result type whose last type argument, the error, is a class that is neither sealed nor a final subtype of a sealed type; a function that returns `kotlin.Result` | `resultType`: `conventions.result.Result`, which [`conventions.kotlin-jvm`](conventions.kotlin-jvm.md#result) adds; `resultTypes`: more result types |
| `SilentQueryParam` | a call chained with `?.` on `queryParameters[...]` | `queryParserFunction`: the function that the message recommends, by default `conventions.ktor.optionalQueryParam`, which [`conventions.ktor`](conventions.ktor.md) adds; `queryParserFunctions`: more functions to recommend |
| `ThrowingCast` | `as` instead of `as?`, except in test sources | |
| `TransactorInWithContext` | a call to a member of the transaction type, declared or inherited, in the lambda of `kotlinx.coroutines.withContext`, unless its context is a single element that is not a dispatcher, such as `NonCancellable` | `transactionType`: `dev.pmcb.jooq.Transactor`, which [`conventions.jooq`](conventions.jooq.md#transactor) adds; `transactionTypes`: more transaction types |
| `TypeEncodedName` | a property, parameter or variable whose name starts with `m_`, or has another word next to one that names its type: `lst` or `str` at the start, or `list`, `map`, `set`, `array`, `str`, `string` or `opt` (nullable or `Optional`) at the end | `additionalPrefixes`, `additionalSuffixes`: more words, as `date=java.time.LocalDate` for values of that type or as `tmp` for any value; a type alias stands for the class it expands to, and a type that the module cannot resolve matches nothing |
| `UnsafeMessageInterpolation` | a log or failure message that is neither a constant nor a single string literal, or that interpolates a value that is neither a constant nor of a safe type, except in test sources | `additionalMessageCalls`: more functions to check, as `name=index`; `additionalSafeTypes`: more types to accept; a subtype or a type alias does not count |
| `VarInProduction` | `var`, except in test sources | |

Each rule also takes detekt's `active` and `excludes` options. An `excludes` list replaces the shared one. Test sources are `src/test`, `src/*Test`, `src/testFixtures` and every source set in `testSourceSets`. `@Suppress` cannot silence `ForbiddenSuppress/Waiver`:

```yaml
conventions:
  ForbiddenSuppress/Waiver:
    additionalRuleSetIds: ['my-rules']
  MoneyAsBinaryFloat:
    additionalMoneyTokens: ['payout']
  TypeEncodedName:
    additionalSuffixes: ['date=java.time.LocalDate']
  UnsafeMessageInterpolation:
    additionalMessageCalls: ['sample.reject=1', 'io.temporal.failure.ApplicationFailure.new*=0']
    additionalSafeTypes: ['sample.Version']
  VarInProduction:
    excludes: []
```

`UnsafeMessageInterpolation` checks the messages of `error`, `require`, `check`, `requireNotNull` and `checkNotNull`, and of the level and event builder functions of kotlin-logging. It does not check constructors, such as those of exceptions, and no option adds them. In `additionalMessageCalls`, the index is the position of the message parameter in the declaration, from 0, and a `*` at the end of the name matches every function that starts with it. Names must be fully qualified, such as `sample.Failure.Companion.of` for a companion function. detekt fails on a malformed entry, and a name that a module cannot resolve matches nothing there. These types are safe:

- `Byte`, `Short`, `Int`, `Long`, `Float`, `Double`, `Boolean`, `java.util.UUID`, `KClass` and its `simpleName`, enums
- `kotlin.time.Duration`, and the dates, times, durations and zones of `java.time`
- a value class over a `String` or a safe type
- a `Collection`, `Iterable`, `List`, `Set`, `Map`, `Array` or `Sequence` of safe types, also when mutable

To read the default money words in tests, add `testRuntimeOnly(kotlinLint.moneyTokenResources)` to `dependencies` and load `/conventions/money-tokens.txt` from the classpath.

`SealedResultError`, `SilentQueryParam` and `TransactorInWithContext` have an option with a plural name that adds more names, for example from other modules. Setting `resultType` or `transactionType` replaces the type that the plugin sets, and the rule then ignores that type, so put your own types in the plural option. detekt fails when the option with the singular name is empty. Every name must be fully qualified. A type must be a class or an interface, because a type alias matches nothing, and neither does a type that a module cannot resolve. `TransactorInWithContext` ignores a smart cast to the transaction type when the original type already has the method. It also accepts a `withContext` in the body of the transaction type or of a subtype, because that is where the type picks its dispatcher. `SilentQueryParam` skips the file `conventions/ktor/QueryParams.kt`, which defines the shared parser. If you write your own parser, exclude its file too:

```yaml
conventions:
  SealedResultError:
    resultTypes: ['sample.jobs.JobResult']
  SilentQueryParam:
    excludes: ['**/sample/http/QueryParams.kt']
    queryParserFunction: 'sample.http.optionalQueryParam'
  TransactorInWithContext:
    transactionTypes: ['sample.db.Transactor']
```

To run other rule sets next to the shared one, add them to `detektPlugins`, for example `detektPlugins(project(":my-rules"))`, and turn on their rules in a `detektConfig` file. Compile such a module for the Java version that runs Gradle or an older one, because detekt loads it into the Gradle process.

ktlint gets the shared formatting rules without an `.editorconfig` file. When an `.editorconfig` file sets one of them to another value, `checkEditorConfig` fails.

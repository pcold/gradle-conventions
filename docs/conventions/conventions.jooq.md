Apply `conventions.jooq` in the module that owns the generated jOOQ code, next to the Kotlin plugin, and add `implementation(conventions.bundles.jooq)`. `generateJooq` starts a temporary Postgres container, runs the Flyway migrations and generates Kotlin records and data-class POJOs into `build/generated/jooq` of that module, which is part of its main sources. `conventions.coverage` does not count the generated package. Attributes of `NOT NULL` columns are non-null, unless the database can supply the value, as with a default, an identity or a generated column. It needs Docker, unless the build cache has the output, and a Java toolchain of 21 or higher. The `jooqConventions` extension belongs to that module only:

| Setting | Default |
| --- | --- |
| `migrationsDirectory` | required, for example `layout.projectDirectory.dir("db/migration")` |
| `schemaName` | required; the schema to generate from |
| `packageName` | required; the package of the generated code |
| `flywaySchema` | `schemaName`; the schema that Flyway creates, migrates by default and keeps its history in |
| `postgresImage` | `"library/postgres:18-alpine"`; keep `library/` for official images, because the image mirror needs it |
| `postgresPortRange` | not set, so Docker picks a free port; a range of host ports such as `"20000-29999"` limits the choice |
| `includedTables` | empty, which generates every table and view; add regular expressions to generate only the matching ones |
| `excludedTables` | empty; regular expressions of tables and views to leave out, which wins over `includedTables`. The Flyway history table is always left out |
| `flywayPlaceholders` | empty; values for the `${name}` placeholders in the migrations |
| `forcedTypes` | empty; `JooqForcedType` entries that map columns to your own types |
| `deprecationOnUnknownTypes` | `true`; `false` generates columns of a type that jOOQ does not know without `@Deprecated` |
| `schemaDumpFile` | not set; the tracked file of the schema dump, for example `layout.projectDirectory.file("db/schema.sql")` |
| `schemaDumpEnabled` | `true` when `schemaDumpFile` is set; `false` leaves out the schema dump tasks |
| `schemaDumpHeader` | a line that names `updateSchemaDump`; the text of the SQL comment at the top of the dump |
| `schemaDumpRestrictKey` | `"schemadump"`; letters and digits for the `\restrict` line, which `pg_dump` otherwise makes random |
| `excludeFlywayHistory` | `true`; `false` keeps the Flyway history table in the dump |
| `schemaDumpDiffLimit` | `100`; the number of difference lines that a failed check shows |

A forced type needs `import conventions.JooqForcedType`, a user type, `includeTypes` or `includeExpression`, and either a `converter` or a `binding`:

```kotlin
jooqConventions {
    forcedTypes.add(JooqForcedType("sample.Money", includeTypes = "numeric.*", converter = "sample.MoneyConverter"))
    forcedTypes.add(JooqForcedType("sample.Payload", includeExpression = ".*\\.payload", binding = "sample.PayloadBinding"))
}
```

`includeTypes` matches the SQL type and `includeExpression` the column name; a column must match both when both are set. Every pattern is a jOOQ regular expression: it ignores case and unescaped spaces, and must match the whole name, with or without the schema. The table patterns filter only tables and views, so enum types and functions are always generated. The migrations directory is searched recursively. `conventions.kotlin-lint` does not check the generated code, even when you replace its `generatedDirectories`.

## Schema dump

Set `schemaDumpFile` to track the schema that the migrations add up to:

```kotlin
jooqConventions {
    schemaDumpFile = layout.projectDirectory.file("db/schema.sql")
}
```

After you change a migration, run `./gradlew updateSchemaDump` and commit the file. `check` runs `checkSchemaDump`, which fails when the file is missing or does not match the migrations, and shows the difference and the command to run. `./gradlew updateSchemaDump check` does both.

`generateSchemaDump` runs `pg_dump --schema-only --no-owner` in the migrated container. The dump covers every schema of the database, with grants and row-level security policies, and leaves out the version lines of `pg_dump`. The Postgres image needs a `pg_dump` that knows `--restrict-key`: 13.22, 14.19, 15.14, 16.10, 17.6, 18 or higher. Keep the file out of the migrations directory and out of the source sets, because other tasks read those.

## Failures and containers

The build fails at configuration when a required setting is missing. `generateJooq` fails on an SQL file whose name Flyway does not recognize. Tests can read `image` and `portRange`, which is empty when not set, from the generated test resource `conventions/postgres.properties` to start the same container. On GitHub Actions, `generateJooq` and `generateSchemaDump` pull Docker Hub images through `mirror.gcr.io/`. To change that, apply `conventions.testing` in the module and set `testcontainersImagePrefix` or `testcontainersMirrorMode` there; both tasks use them.

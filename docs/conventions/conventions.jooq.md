Apply `conventions.jooq` in the module that owns the generated jOOQ code, next to the Kotlin plugin, and add `implementation(conventions.bundles.jooq)`. `generateJooq` starts a temporary Postgres container, runs the Flyway migrations and generates Kotlin records and data-class POJOs into `build/generated/jooq` of that module, which is part of its main sources. `conventions.coverage` does not count the generated package. Attributes of `NOT NULL` columns are non-null, unless the database can supply the value, as with a default, an identity or a generated column. It needs Docker, unless the build cache has the output, and a Java toolchain of 21 or higher. The `jooqConventions` extension belongs to that module only:

| Setting | Default |
| --- | --- |
| `migrationsDirectory` | required, for example `layout.projectDirectory.dir("db/migration")` |
| `schemaName` | required; the schema to generate from |
| `packageName` | required; the package of the generated code |
| `flywaySchema` | `schemaName`; the schema that Flyway creates, migrates by default and keeps its history in |
| `postgresImage` | `"library/postgres:18-alpine"`; keep `library/` for official images, because the image mirror needs it |
| `postgresPortRange` | not set, so Docker picks a free port; a range of host ports such as `"20000-29999"` limits the choice |

The build fails at configuration when a required setting is missing. `generateJooq` fails on an SQL file whose name Flyway does not recognize. Tests can read `image` and `portRange`, which is empty when not set, from the generated test resource `conventions/postgres.properties` to start the same container. On GitHub Actions, `generateJooq` pulls Docker Hub images through `mirror.gcr.io/`. To change that, apply `conventions.testing` in the module and set `testcontainersImagePrefix` or `testcontainersMirrorMode` there; `generateJooq` uses both.

Apply `conventions.migrations` in each module that owns versioned SQL migrations. Register every migrations directory by name in the `migrations` block, for example `register("main") { directory.set("db/migration") }`. Paths are relative to the root of the Git repository:

| Setting | Default |
| --- | --- |
| `directory` | required |
| `latestMigrationFile` | not set; when set, its only line must be the path, inside `directory`, of the migration with the highest version |
| `baseRef` | `"origin/main"` |
| `modeChangePolicy` | `ModeChangePolicy.REJECT`; `ModeChangePolicy.ALLOW` accepts a landed migration when only its file mode changed, and needs `import conventions.ModeChangePolicy` |

The plugin adds one task per directory to `check`, such as `checkMainMigrations`. The task fails when a migration that landed before the branch was edited, deleted or renamed, in the current commit or in the working tree, and when a new migration has a malformed name, a version that is already taken or a version that is not above the landed ones. Names must have the form `V<integer>__<description>.sql`. The history of `baseRef` must be available, so fetch it in full in CI.

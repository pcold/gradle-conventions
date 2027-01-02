## Why

- A repository can hold npm projects besides the front end, such as a documentation site. When `check` does not run their scripts, a lint or formatting error there stays unnoticed until someone runs the scripts by hand.
- Each npm project otherwise needs its own installation task and a task per script. When those tasks do not declare the lockfile as an input, the scripts run with the old dependencies after an update.
- `npm ci` deletes `node_modules` first, so two tasks that install in the same directory can break each other. Here the build fails when two registrations share a directory.

## Usage

Apply `dev.pmcb.conventions.npm-checks` next to `alias(conventions.plugins.node.gradle)` to check npm projects other than the front end. Register each one by name in the `npmChecks` block, for example `register("docs") { directory = file("docs"); scripts = listOf("lint", "format:check") }`:

| Setting | Default |
| --- | --- |
| `directory` | required; holds `package.json` and the lockfile |
| `scripts` | required; the npm scripts that `check` runs |
| `taskPrefix` | the registered name |
| `installArgs` | empty; added after `npm ci` |
| `installInputs` | empty; other files the installation reads, such as patches |
| `sourcePatterns` | `**`; files in `directory` that the scripts read |
| `excludePatterns` | empty; files that `sourcePatterns` matches but the scripts do not read |
| `nodeVersion` | the shared catalog's version; must meet the security floor of its major version |

The example adds `docsInstall`, `docsLint` and `docsFormatCheck`. A script runs again when the manifest, the lockfile, `.npmrc`, `.gitignore`, the module's or the root `.editorconfig`, an `installInputs` file or a source file changes. Installed dependencies and the module's build directory are never source files. Exclude other generated files, such as coverage reports, with `excludePatterns`. Environment variables and files outside `directory` are not tracked, so declare those a script reads with `tasks.named { it == "docsLint" }.configureEach { inputs.file("shared.json") }`. Files that the installation reads belong in `installInputs`, so that the scripts run again too.

The build fails when two tasks would get the same name, when a registration shares its directory with another one or with a front end in any module, and when `package.json` does not define a script. Projects with the front end's Node version use the front end's installation, and every other version is installed once per module with the npm it bundles, not `node.npmVersion`. The Node download repository and the proxy settings work as they do for [`dev.pmcb.conventions.frontend`](dev.pmcb.conventions.frontend.md).

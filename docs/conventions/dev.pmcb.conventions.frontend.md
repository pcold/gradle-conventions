## Why

- Each front end otherwise needs its own tasks for the installation, build, tests, lint and formatting. When such a task does not declare a file that its script reads, Gradle skips the task after that file changes, and `check` passes without a new run.
- By default, the Node Gradle plugin runs the Node that is installed on the machine, so a front-end build can pass on one machine and fail on another. This plugin downloads one version for all of them.
- A Node version that a project pins stays in place after a security release until someone notices. Here the default comes with the shared catalog, and the build fails when the version is below the security floor.
- When a build script starts to write to another directory, the old bundle stays in place and can be packaged again. `uiBuild` clears the output directory first and fails when the script writes nothing there.

## Usage

Apply `dev.pmcb.conventions.frontend` next to `alias(conventions.plugins.node.gradle)` for a front end in `ui/`. It downloads Node and adds `uiInstall` (`npm ci`), `uiBuild`, `uiTest`, `uiLint` and `uiFormatCheck`; `check` runs the last three. The `frontend` extension has these settings:

| Setting | Default |
| --- | --- |
| `nodeVersion` | the shared catalog's version; fails the build unless its major version has a security floor and it meets that floor |
| `directory` | `ui` |
| `installArgs` | empty; added after `npm ci` |
| `installInputs` | empty; other files the installation reads, such as patches |
| `sourceDirs` | `src` in the front-end directory |
| `extraInputs` | empty; files or file trees that every script reads |
| `ignoredFiles` | `.DS_Store` and `.eslintcache`; names of files that scripts write directly into the front-end directory |
| `build`, `test`, `lint`, `formatCheck` | `script` is `build`, `test:coverage`, `lint` or `format:check`; `inputs` is empty |
| `outputDir` | `dist` in the front-end directory; `uiBuild` clears it before the script runs |
| `resourcePath` | unset; set it to bundle `outputDir` into the main resources under that path |
| `lcovReport` | `coverage/lcov.info` in the front-end directory; `uiTest` fails if the script does not write it. Add its name to `ignoredFiles` if it is directly in the front-end directory and does not end in `.info` |
| `additionalTestOutputs` | empty; other directories the tests write, such as `ui/test-report` |

Files directly in the front-end directory, `public/`, and the `.editorconfig` files of the module and of the root project are inputs when they exist, except `ignoredFiles` and files that end in `.info` or `.tsbuildinfo`. List other files that a script reads in `extraInputs` or in the `inputs` of that script. Environment variables are not inputs, so declare those a script reads with `inputs.property` on its task.

When the settings file declares repositories or sets a `repositoriesMode` that overrides project repositories, `dev.pmcb.conventions.settings` adds the Node download repository there and `node.distBaseUrl` is locked. Declare a Node mirror as a repository in the settings file instead, or in the module when the module has repositories of its own, because Gradle then ignores the ones in settings by default.

The front-end tasks pass Gradle's `http.proxy*` and `https.proxy*` settings to npm and ignore `node.nodeProxySettings`. Each proxy uses the `proxyUser` and `proxyPassword` of its own scheme. When the environment already has a proxy variable for npm, even an empty one, the Gradle settings are not used.

Name hosts that must bypass the proxy, such as an internal registry, in `http.nonProxyHosts`. Use whole names, domains such as `*.example.com`, which for npm also cover `example.com`, or `*` alone, which turns the proxy off for npm. npm does not match other wildcards, such as `10.*`, the way Gradle does. The tasks add `localhost`, `127.0.0.1` and `[::1]` to the list. `NO_PROXY` or `NPM_CONFIG_NOPROXY` in the environment, or `noproxy` in `.npmrc`, replaces the list, but not a `*` alone.

A task that sets an input from `frontend.nodeExecutable` runs after `uiInstall` and uses the same Node.

When more than one module applies the plugin, set `conventions.frontend.taskPrefix` in the `gradle.properties` of the others. The prefix `admin` gives `adminUiInstall`.

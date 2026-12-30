## Why

- By default, the Node Gradle plugin runs the Node that is installed on the machine, so a front-end build can pass on one machine and fail on another. This plugin downloads one version for all of them.
- A pinned Node version stays in place after a security release until someone notices. Here the build fails when the version is below the security floor.
- Each project otherwise looks up and updates the Node version itself. Here it comes with the shared catalog.

## Usage

Apply `conventions.frontend` in a module with `com.github.node-gradle.node`. It downloads Node at `nodeVersion` in the `frontend` extension, by default the version in the shared catalog. The build fails when that version is below the security floor for its major version, or when the catalog has no floor for that major version.

## Why

- A build ID made from a timestamp or a commit hash changes when the artifact does not, so an unchanged application looks like a new version.
- An ID that covers only the module's own classes stays the same when a dependency changes, so two different artifacts share one ID.
- A project otherwise writes its own hashing task. The ID then differs between machines if the task forgets to sort the files or hashes absolute paths.

## Usage

Apply `dev.pmcb.conventions.build-id` in a module with the `java` plugin. `generateBuildId` hashes the classes, resources and runtime dependencies of the module, including other projects in the build, and `jar` packages the hash as a resource. The same inputs always give the same ID. In the `buildId` extension, `resourcePath` is the relative path in the jar, by default `build-id.txt`. `idLength` is the length of the ID, from 1 to 64 and by default 16. `additionalInputs` adds other files to the hash.

## Why

- Without `useJUnitPlatform()`, Gradle runs none of the Kotest specs. Each module otherwise repeats that call, the dependencies and the logging settings.
- A fixed test order hides a test that passes only because another one ran first. The shared configuration shuffles the order and logs the seed, so you can replay a failure.
- Gradle does not pass `-Dkotest.filter.specs` to the test process, so the filter has no effect and the whole suite runs. The plugin passes it on.
- Container tests in CI fail when Docker Hub limits the image pulls. With `testcontainersEnabled`, the tests pull through a mirror on GitHub Actions.

## Usage

Apply `dev.pmcb.conventions.testing` in each module with Kotest specs. It adds the `kotest` bundle to `testImplementation`, runs every `Test` task on the JUnit Platform with full exception logging, and passes `-Dkotest.filter.specs` and `-Dkotest.filter.tests` on to the tests. The `testConventions` extension belongs to that module only. Set it before anything creates the tasks, because a value cannot change once a task has read it.

| Setting | Default |
| --- | --- |
| `defaultTestForks` | `2`; `-PtestForks` takes precedence |
| `testMaxHeapSize` | Gradle's default |
| `testInputs` | empty; other files that the tests read |
| `forwardedSystemProperties`, `forwardedEnvironmentVariables` | empty; names to pass from the Gradle invocation to the tests and track as inputs |
| `sharedKotestConfigEnabled` | `true` |
| `kotestExtensions` | empty; names of Kotest extension classes with a public no-argument constructor |
| `testcontainersEnabled` | `false`, or `true` with `testcontainersPostgresEnabled` |
| `testcontainersPostgresEnabled` | `false`; adds the Testcontainers 2 Postgres module |
| `testcontainersImagePrefix` | `"mirror.gcr.io/"`; must end with a slash |
| `testcontainersMirrorMode` | `GITHUB_ACTIONS`; `ALWAYS` also uses the prefix elsewhere, and `NEVER` turns it off; import `dev.pmcb.conventions.TestcontainersMirrorMode` |

The shared Kotest configuration runs specs, and the top-level tests in each spec, in random order. Each `Test` task logs its `KOTEST_ORDER_SEED`, and each spec prints it to the test report. Set that environment variable to the printed value, with the same number of forks, to replay the order. A spec that sets its own test order keeps it, and the tests of an `AnnotationSpec` are not shuffled. The build fails if the module has another Kotest project configuration. A `Test` task with its own source set needs that source set to extend `testRuntimeOnly`, which holds the shared configuration.

With `testcontainersEnabled`, the module gets Testcontainers 2 and the Kotest extension for it, and every `Test` and `JavaExec` task gets the image prefix and, where the raw Docker Desktop socket exists on macOS, the settings to use it. The prefix takes precedence over `testcontainers.properties`, so with `ALWAYS` that file does not need one. A `TESTCONTAINERS_HUB_IMAGE_NAME_PREFIX` environment variable takes precedence over the setting, and the socket settings are left out when `DOCKER_HOST` is set. Another convention plugin can reuse this through `Testcontainers.configure`.

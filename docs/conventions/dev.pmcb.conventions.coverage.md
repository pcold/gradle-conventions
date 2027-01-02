## Why

- Kover without a verification rule accepts any coverage, so each module otherwise needs its own rule. A module with code but no tests is easy to miss.
- Kover measures extra test source sets, such as `integrationTest`, as if they were production code, which distorts the percentage. The plugin leaves out each source set that a `Test` task runs.
- Generated code that no test calls lowers the percentage until someone excludes its package by hand. `dev.pmcb.conventions.jooq` registers its package, so nobody has to exclude it.

## Usage

Apply `dev.pmcb.conventions.coverage` in each Kotlin module, next to the Kotlin plugin and `alias(conventions.plugins.kover)`. In a multi-module build, the root project can declare those two with `apply false`. `check` writes the Kover XML report to `build/reports/kover/report.xml` and fails when the line coverage of the module is below its minimum, also when the module has code but no tests. Run `koverXmlReport` to write only the report. The `coverage` extension belongs to that module only:

| Setting | Default |
| --- | --- |
| `minLineCoverage` | `85`; a whole number from 0 to 100 |
| `excludedPackages` | empty; each package is excluded with its subpackages |
| `excludedClasses`, `excludedAnnotations` | empty; JVM class names, with `$` before the name of a nested class; `*` matches any characters, so `sample.Launcher*` also excludes the classes nested in `sample.Launcher` |
| `htmlReportEnabled` | `false`; `true` adds the HTML report to `check` |

The minimum and the exclusions still apply when a `kover` block outside `afterEvaluate` sets its own rules and filters, and a violation is always a failure, never a warning. `kover { disable() }` turns off both the report and the verification, so `check` then passes at any coverage. Source sets that a `Test` task runs are not measured. Add other source sets that must not count, such as `testFixtures`, to `kover.currentProject.sources.excludedSourceSets`. A plugin that generates code excludes it from coverage with `GeneratedPackages.of(project).add("sample.generated")`, which needs `import dev.pmcb.conventions.GeneratedPackages`, whether or not the module applies `dev.pmcb.conventions.coverage`.

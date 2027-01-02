## Why

- A minimum for the whole module lets an untested change pass while older tests keep the total above it. This task measures only the changed lines.
- A project otherwise writes a script that matches `git diff` with the Kover and LCOV reports. When two modules have a file with the same package and name, such a script can read the wrong report and miss uncovered lines.
- A script that treats a missing or empty report as nothing to measure passes when the tests did not run. This task fails instead.

## Usage

Apply `dev.pmcb.conventions.diff-coverage` in a module, such as the root project, to fail `diffCoverage` when the tests cover too few of the changed lines in that module and the modules nested in it. The task compares the working tree, including untracked files, with the merge base of `HEAD` and `baseRef`, so fetch that history in CI. Lines that no report lists, such as blank lines, and files marked `linguist-generated` do not count. The `diffCoverage` extension belongs to that module only:

| Setting | Default |
| --- | --- |
| `baseRef` | `"origin/main"` |
| `minDiffCoverage` | `80`; a whole number from 0 to 100; the `DIFF_COVERAGE_FLOOR` environment variable takes precedence |
| `checkEnabled` | `false`; `true` adds `diffCoverage` to `check` |
| `kotlinReports` | module path to Kover XML report; the report of `koverXmlReport` for this module and each nested module that applies the Kover plugin |
| `kotlinSources` | the `.kt` files in `src/main/kotlin` and `src/main/java` of this module, its nested modules and every module in `kotlinReports` |
| `lcovReports` | front-end directory, relative to this module, to LCOV report; empty, so no front-end file is measured |
| `frontendSources` | the `.ts`, `.tsx`, `.js` and `.jsx` files in `src` in each front-end directory, without `*.test.*` and `*.spec.*` |

```kotlin
diffCoverage {
    kotlinReports.put(":services:api", layout.projectDirectory.file("services/api/build/reports/kover/report.xml"))
    lcovReports.put("ui", layout.projectDirectory.file("ui/coverage/lcov.info"))
}
```

An entry in `kotlinReports` replaces all of its defaults, so then list every module. A Kotlin file belongs to the module with the closest directory above it, and is matched in the report of that module by its declared package and its name. Relative paths in an LCOV report start from its front-end directory, or else from the root of the Git repository.

`kotlinSources` and `frontendSources` are source directory sets. Add the directory of another production source set with `kotlinSources.srcDir("services/api/src/app/kotlin")`, replace them all with `setSrcDirs`, and leave files out with `exclude("**/Launcher.kt")`. `diffCoverage` runs only the tasks that produce the selected reports, so set each value from the output of a task, such as the front-end test task, or add that task with `dependsOn`. It fails when:

- no report is set, or a report is missing, empty or cut short
- a Kotlin file changed in a module without a report in `kotlinReports`
- a changed Kotlin file is outside every module of the build
- `kotlinReports` names a module that is not in the build
- an LCOV report measures no file of its front-end directory in the checkout

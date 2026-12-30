Apply `conventions.diff-coverage` in a module to fail `diffCoverage` when the tests cover too few of the module's changed lines. The task compares the working tree, including untracked files, with the merge base of `HEAD` and `baseRef`, so fetch that history in CI. Lines that no report lists, such as blank lines, and files marked `linguist-generated` do not count. The `diffCoverage` extension belongs to that module only:

| Setting | Default |
| --- | --- |
| `baseRef` | `"origin/main"` |
| `minDiffCoverage` | `80`; a whole number from 0 to 100; the `DIFF_COVERAGE_FLOOR` environment variable takes precedence |
| `checkEnabled` | `false`; `true` adds `diffCoverage` to `check` |
| `kotlinReport` | the XML report of `koverXmlReport` when the module applies the Kover plugin; otherwise not set |
| `kotlinSources` | the `.kt` files in `src/main/kotlin` and `src/main/java` |
| `lcovReport` | not set; no front-end file is measured without it |
| `frontendDirectory` | `ui`; relative paths in the LCOV report start from here, or else from the root of the Git repository |
| `frontendSources` | the `.ts`, `.tsx`, `.js` and `.jsx` files in `src` in the front-end directory, without `*.test.*` and `*.spec.*` |

`kotlinSources` and `frontendSources` are source directory sets. Add a directory with `kotlinSources.srcDir("src/app/kotlin")`, replace them all with `setSrcDirs`, and leave files out with `exclude("**/Launcher.kt")`. `diffCoverage` runs only the tasks that produce the selected reports, so set `lcovReport` from the output of the front-end test task, or add that task with `dependsOn`. It fails when no report is set, when a report is missing or empty, and when a Kotlin file changed but `kotlinReport` is not set.

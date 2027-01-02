## Why

- When the first convention that a project applies fails, the cause can be the setup or the project's own code. This plugin checks no project code, so a failure means that the setup is wrong.
- A plugin checkout at another tag than `conventions.version` otherwise builds the project with rules that it did not choose, and nothing reports it. Here the build fails.

## Usage

Apply `dev.pmcb.conventions.placeholder` to check that a build can load these plugins. It adds nothing to the project. Like every project plugin here, it fails on a JDK that is too old, on a checkout whose tag does not match `conventions.version`, and on a shared catalog from another version than the plugins.

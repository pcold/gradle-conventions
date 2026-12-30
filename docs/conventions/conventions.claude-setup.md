## Why

- When `.claude/settings.json` lacks a required plugin, Claude Code starts without the skills of that plugin, and the build does not report it.
- A plugin in `enabledPlugins` does not load on a new machine when its marketplace is not declared. The author, who added the marketplace by hand, does not see the problem.
- Without the check, a reviewer has to compare the plugin and marketplace keys by eye in each repository.

## Usage

Apply `conventions.claude-setup` in the root project. It adds `checkClaudeSetup` to `check`, which fails unless `.claude/settings.json` next to `settings.gradle.kts` is valid JSON, declares the `cursor/plugins` marketplace as `cursor-plugins` in `extraKnownMarketplaces`, and sets every required plugin to `true` in `enabledPlugins`. The error lists the keys to add. The required plugins default to `pstack@cursor-plugins`. Add another with `claudeSetup { requiredPlugins.add("name@marketplace") }`, or replace the list with `requiredPlugins.set(listOf(...))`. The check does not look for the marketplaces of other plugins.

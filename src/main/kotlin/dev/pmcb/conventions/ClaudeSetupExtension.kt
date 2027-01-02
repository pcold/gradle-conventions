package dev.pmcb.conventions

import org.gradle.api.provider.ListProperty

abstract class ClaudeSetupExtension {
    abstract val requiredPlugins: ListProperty<String>
}

package dev.pmcb.conventions

import org.gradle.api.Named
import org.gradle.api.provider.Property
import javax.inject.Inject

abstract class MigrationChain @Inject constructor(private val chainName: String) : Named {
    abstract val directory: Property<String>
    abstract val latestMigrationFile: Property<String>
    abstract val baseRef: Property<String>
    abstract val modeChangePolicy: Property<ModeChangePolicy>

    override fun getName(): String = chainName
}

enum class ModeChangePolicy { REJECT, ALLOW }

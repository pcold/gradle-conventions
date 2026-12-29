package conventions

import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty

abstract class VersionLiteralsExtension {
    abstract val includePatterns: ListProperty<String>
    abstract val excludePatterns: ListProperty<String>
    abstract val allowlistFile: RegularFileProperty
    abstract val baseRef: Property<String>
    abstract val catalogNames: SetProperty<String>
    abstract val sharedVersion: Property<String>
}

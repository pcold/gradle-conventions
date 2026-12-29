package conventions

import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal

abstract class VersionLiteralsExtension {
    @get:Input abstract val includePatterns: ListProperty<String>
    @get:Input abstract val excludePatterns: ListProperty<String>
    @get:Internal abstract val allowlistFile: RegularFileProperty
    @get:Input abstract val baseRef: Property<String>
    @get:Input abstract val catalogNames: SetProperty<String>
    @get:Input abstract val sharedVersion: Property<String>
}

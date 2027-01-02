package dev.pmcb.conventions

import org.gradle.api.GradleException
import org.gradle.api.NamedDomainObjectContainer
import org.gradle.api.Project
import org.gradle.api.reflect.TypeOf

class MigrationsPlugin : ConventionPlugin() {
    override fun applyConvention(project: Project) {
        val chains = project.objects.domainObjectContainer(MigrationChain::class.java)
        project.extensions.add(object : TypeOf<NamedDomainObjectContainer<MigrationChain>>() {}, "migrations", chains)
        project.pluginManager.apply("base")
        val names = project.provider { chains.names.toList() }
        val checkMigrations = project.tasks.register("checkMigrations") {
            inputs.property("chains", names)
            outputs.upToDateWhen { true }
            doLast {
                if (names.get().isEmpty()) {
                    throw GradleException("migrations has no configured directory. Register one in the migrations block.")
                }
            }
        }
        chains.all {
            val chain = this
            chain.baseRef.convention("origin/main")
            chain.modeChangePolicy.convention(ModeChangePolicy.REJECT)
            val check = project.tasks.register(
                "check${chain.name.replaceFirstChar { it.uppercaseChar() }}Migrations",
                CheckMigrationsTask::class.java,
            ) {
                directory.set(chain.directory)
                latestMigrationFile.set(chain.latestMigrationFile)
                baseRef.set(chain.baseRef)
                modeChangePolicy.set(chain.modeChangePolicy)
                projectDirectory.set(project.layout.projectDirectory)
            }
            checkMigrations.configure { dependsOn(check) }
        }
        project.tasks.named("check").configure { dependsOn(checkMigrations) }
    }
}

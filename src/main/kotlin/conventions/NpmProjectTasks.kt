package conventions

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.FileTree

internal class NpmProjectTasks(private val project: Project) {
    private val installations = NodeInstallations(project)
    private val owners = mutableMapOf<String, String>()

    fun register(npmProjects: List<NpmProject>) {
        npmProjects.forEach(::requireComplete)
        npmProjects.groupBy { it.directory.get().asFile.canonicalFile }.forEach { (directory, sharing) ->
            if (sharing.size > 1) {
                val names = sharing.joinToString { it.name }
                throw GradleException("npmChecks projects $names share $directory. Register it once with all scripts.")
            }
        }
        npmProjects.forEach(::registerTasks)
    }

    private fun requireComplete(npmProject: NpmProject) {
        listOf(npmProject.directory, npmProject.scripts).forEach { it.finalizeValue() }
        if (!npmProject.directory.isPresent || npmProject.scripts.get().isEmpty()) {
            throw GradleException("npmChecks project ${npmProject.name} needs a directory and at least one script.")
        }
        NodeFloor.require(project, npmProject.nodeVersion.get())
    }

    private fun registerTasks(npmProject: NpmProject) {
        val prefix = npmProject.taskPrefix.get()
        val node = installations.of(npmProject.nodeVersion.get())
        val installName = claim("${prefix}Install", "the installation of ${npmProject.name}")
        val install = project.tasks.register(installName, NpmInstallTask::class.java) {
            description = "Installs the locked dependencies of ${npmProject.name}."
            configure(this, npmProject, node)
            installedLockfile.set(npmProject.directory.file("node_modules/.package-lock.json"))
        }
        npmProject.scripts.get().forEach { scriptName ->
            val suffix = scriptName.split(Regex("[^A-Za-z0-9]+")).joinToString("") { it.replaceFirstChar(Char::uppercaseChar) }
            val taskName = claim(prefix + suffix, "script '$scriptName' of ${npmProject.name}")
            val check = project.tasks.register(taskName, NpmScriptTask::class.java) {
                description = "Runs the npm script '$scriptName' of ${npmProject.name}."
                dependsOn(install)
                configure(this, npmProject, node)
                script.set(scriptName)
                sources.from(sources(npmProject))
                manifests.from(npmProject.directory.file(".gitignore"), project.rootDir.resolve(".editorconfig"))
                successStamp.set(project.layout.buildDirectory.file("npm-checks/$taskName/passed"))
            }
            project.tasks.named("check") { dependsOn(check) }
        }
    }

    private fun configure(task: NpmProjectTask, npmProject: NpmProject, node: NodeInstallation) {
        task.group = "npm checks"
        task.dependsOn(node.setupTasks)
        task.directory.set(npmProject.directory)
        task.installArgs.set(npmProject.installArgs)
        task.nodeVersion.set(npmProject.nodeVersion)
        task.nodeExecutable.set(node.executable)
        task.npmScript.set(node.npmScript)
        node.searchPath.forEach(task.searchPath::add)
        task.manifests.from(
            listOf("package.json", "package-lock.json", "npm-shrinkwrap.json", ".npmrc").map { npmProject.directory.file(it) },
        )
    }

    private fun sources(npmProject: NpmProject): FileTree {
        val buildDirectory = project.layout.buildDirectory.get().asFile
        return project.fileTree(npmProject.directory) {
            include(npmProject.sourcePatterns.get())
            exclude(npmProject.excludePatterns.get())
            exclude("**/node_modules/**", "**/.gradle/**")
            exclude { it.file.startsWith(buildDirectory) }
        }
    }

    private fun claim(taskName: String, owner: String): String {
        val other = owners.put(taskName, owner) ?: "another plugin or build script".takeIf { taskName in project.tasks.names }
        if (other != null) {
            throw GradleException(
                "npmChecks task $taskName is registered by $other and by $owner. Set a different taskPrefix or script name.",
            )
        }
        return taskName
    }
}

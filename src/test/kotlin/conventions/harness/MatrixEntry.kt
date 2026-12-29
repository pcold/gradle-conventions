package conventions.harness

import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.nameWithoutExtension

interface MatrixEntry {
    val plugin: PluginUnderTest

    companion object {
        private const val PACKAGE = "conventions.matrix"

        fun all(): List<PluginUnderTest> = RunnerUses.compiledClassDirs()
            .map { it.resolve(PACKAGE.replace('.', '/')) }
            .filter { it.isDirectory() }
            .flatMap { it.listDirectoryEntries("*.class") }
            .map { Class.forName("$PACKAGE.${it.nameWithoutExtension}") }
            .filter { MatrixEntry::class.java.isAssignableFrom(it) }
            .map { (it.getDeclaredConstructor().newInstance() as MatrixEntry).plugin }
            .sortedBy { it.id }
    }
}

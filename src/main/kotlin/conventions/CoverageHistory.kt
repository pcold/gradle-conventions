package conventions

import org.gradle.api.GradleException
import java.io.File

internal class CoverageHistory(private val root: File, baseRef: String) {
    private val mergeBase = output("merge-base", "HEAD", "$baseRef^{commit}")?.trim()
        ?: throw GradleException(
            "The coverage threshold check cannot find the merge base with '$baseRef'. " +
                "Fetch the default branch; a shallow clone may omit it.",
        )

    fun source(path: String): String? =
        output("rev-parse", "--verify", "--quiet", "$mergeBase:$path")
            ?.let { Git.require(root, *fixedOptions(), "cat-file", "blob", it.trim()) }

    fun candidates(): List<String> {
        val search = arrayOf("grep", "--no-color", "--no-recurse-submodules", "-l", "-z", "-F", "-e", "thresholds", mergeBase, "--")
        val result = Git.run(root, *fixedOptions(), *search, *scripts)
        if (result.code > 1) throw GradleException("The coverage threshold check cannot search the merge base: ${result.error.trim()}")
        return result.output.split('\u0000').filter { it.isNotEmpty() }.map { it.removePrefix("$mergeBase:") }
    }

    private fun output(vararg args: String): String? = Git.run(root, *fixedOptions(), *args).takeIf { it.code == 0 }?.output

    private fun fixedOptions(): Array<String> =
        arrayOf("--no-replace-objects", "--git-dir=${root.resolve(".git").absolutePath}")

    companion object {
        val lookupOrder = listOf("vitest", "vite").flatMap { name -> listOf("ts", "mts", "cts", "js", "mjs", "cjs").map { "$name.config.$it" } }
        private val scripts = listOf("ts", "mts", "cts", "js", "mjs", "cjs").map { "*.$it" }.toTypedArray()
    }
}

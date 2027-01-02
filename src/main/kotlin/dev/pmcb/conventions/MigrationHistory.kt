package dev.pmcb.conventions

import org.gradle.api.GradleException
import java.io.File
import java.math.BigInteger

internal class MigrationHistory(private val root: File, private val directory: String, baseRef: String) {
    private val baseTip = revision("rev-parse", "--verify", "--quiet", "$baseRef^{commit}")
        ?: throw GradleException("migrations cannot resolve base ref '$baseRef'. Fetch the default branch; a shallow clone may omit it.")
    private val mergeBase = revision("merge-base", "HEAD", baseTip)
        ?: throw GradleException("migrations cannot find the merge base with '$baseRef'. Fetch the default branch; a shallow clone may omit it.")

    val landed = versionedFiles(mergeBase)
    val tip = versionedFiles(baseTip)
    val head = versionedFiles("HEAD")

    private fun revision(vararg args: String): String? =
        Git.run(root, *fixedOptions(), *args).takeIf { it.code == 0 }?.output?.trim()?.ifEmpty { null }

    private fun versionedFiles(commit: String): Map<String, Entry> =
        Git.require(root, *fixedOptions(), "ls-tree", "-r", "-z", "--full-tree", commit, "$directory/")
            .split('\u0000')
            .filter { it.isNotEmpty() }
            .associate { record ->
                val (mode, _, id) = record.substringBefore('\t').split(' ')
                record.substringAfter('\t').removePrefix("$directory/") to Entry(mode == "100755", id)
            }
            .filterKeys { version(it) != null }

    private fun fixedOptions(): Array<String> =
        arrayOf("--no-replace-objects", "--git-dir=${root.resolve(".git").absolutePath}")

    data class Entry(val executable: Boolean, val id: String)

    companion object {
        private val versioned = Regex("V([0-9]+)__.+\\.sql")
        private val intended = Regex("[v0-9].*\\.sql", RegexOption.IGNORE_CASE)

        fun version(path: String): BigInteger? =
            versioned.matchEntire(path.substringAfterLast('/'))?.groupValues?.get(1)?.toBigInteger()

        fun malformed(path: String): Boolean = version(path) == null && intended.matches(path.substringAfterLast('/'))
    }
}

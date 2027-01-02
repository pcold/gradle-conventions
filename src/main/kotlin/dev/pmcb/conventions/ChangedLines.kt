package dev.pmcb.conventions

import org.gradle.api.GradleException
import java.io.File

internal object ChangedLines {
    private val diffOptions = arrayOf(
        "-U0", "--text", "--no-color", "--no-ext-diff", "--no-textconv", "--no-prefix", "--submodule=short",
        "--diff-algorithm=myers", "--indent-heuristic", "--find-renames", "-l1000",
    )

    fun since(root: File, baseRef: String, sources: Set<String>): Map<String, List<Int>> {
        val mergeBase = Git.run(root, "merge-base", "HEAD", baseRef)
        if (mergeBase.code != 0) {
            throw GradleException(
                "diff-coverage cannot find the merge base of HEAD and base ref '$baseRef'. Fetch its history; a shallow clone may omit it.",
            )
        }
        val diff = Git.require(root, "-c", "core.quotePath=false", "diff", *diffOptions, mergeBase.output.trim(), "--")
        val untracked = Git.require(root, "ls-files", "--others", "--exclude-standard", "-z").split('\u0000')
            .filter { it in sources }
            .associateWith { path -> (1..root.resolve(path).readText().count { it == '\n' } + 1).toList() }
        val changed = parse(diff).filterKeys { it in sources } + untracked
        return changed - generated(root, changed.keys)
    }

    private fun parse(diff: String): Map<String, List<Int>> {
        val changed = mutableMapOf<String, MutableList<Int>>()
        var inHeader = false
        var path = ""
        var number = 0
        diff.splitToSequence('\n').forEach { line ->
            when {
                line.startsWith("diff --git ") -> inHeader = true
                inHeader && line.startsWith("+++ ") -> path = unquote(line.removePrefix("+++ ").removeSuffix("\t"))
                line.startsWith("@@ ") -> {
                    inHeader = false
                    number = line.split(' ')[2].removePrefix("+").substringBefore(',').toInt()
                }
                line.startsWith("+") -> changed.getOrPut(path) { mutableListOf() } += number++
                line.isEmpty() || line.startsWith(" ") -> number++
            }
        }
        return changed
    }

    @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
    private fun unquote(path: String): String =
        if (path.startsWith('"')) (path.removeSurrounding("\"") as java.lang.String).translateEscapes() else path

    private fun generated(root: File, paths: Set<String>): Set<String> =
        paths.chunked(500).flatMap { chunk ->
            Git.require(root, "check-attr", "-z", "linguist-generated", "--", *chunk.toTypedArray()).split('\u0000').chunked(3)
        }.filter { it.last() == "set" || it.last() == "true" }.map { it.first() }.toSet()
}

package dev.pmcb.conventions.nocomments

import com.intellij.openapi.util.TextRange

internal object CommentRemoval {
    fun strip(text: String, comments: List<TextRange>): String =
        comments.sortedByDescending { it.startOffset }.fold(text, ::remove)

    private fun remove(text: String, comment: TextRange): String {
        val lineStart = text.substring(0, comment.startOffset).lastIndexOf('\n') + 1
        val lineEnd = text.indexOf('\n', comment.endOffset).let { if (it < 0) text.length else it }
        val head = text.substring(0, lineStart)
        val before = text.substring(lineStart, comment.startOffset)
        val after = text.substring(comment.endOffset, lineEnd)
        val tail = text.substring(lineEnd)
        return when {
            before.isBlank() && after.isBlank() -> joinLines(head, tail.removePrefix("\n"))
            before.isBlank() -> head + before + after.trimStart() + tail
            after.isBlank() -> head + before.trimEnd() + tail
            else -> head + joinCode(before.trimEnd(), after.trimStart()) + tail
        }
    }

    private fun joinLines(head: String, tail: String): String {
        val gapAbove = head.removeSuffix("\n").substringAfterLast('\n').isBlank()
        return when {
            !gapAbove -> head + tail
            tail.isBlank() -> if (head.isBlank()) "" else head.replace(trailingBlankLines, "\n")
            tail.substringBefore('\n').isBlank() -> head + tail.substringAfter('\n')
            else -> head + tail
        }
    }

    private fun joinCode(before: String, after: String): String {
        val touching = before.last() != ';' && (before.last() in "([" || after.first() in ",;)]")
        return before + (if (touching) "" else " ") + after
    }

    private val trailingBlankLines = Regex("""\n\s*\z""")
}

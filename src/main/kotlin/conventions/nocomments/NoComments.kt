package conventions.nocomments

import com.intellij.psi.PsiComment
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiFile
import dev.detekt.api.AutoCorrectable
import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import dev.detekt.api.RuleName
import dev.detekt.api.config
import dev.detekt.api.modifiedText
import org.jetbrains.kotlin.kdoc.psi.api.KDoc
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.psiUtil.collectDescendantsOfType
import java.nio.file.FileSystems
import java.nio.file.Path

class NoComments(config: Config) :
    Rule(config, "Reports every comment that is not on the allowlist."),
    AutoCorrectable {
    override val ruleName = RuleName("ForbiddenSuppress")

    private val generated: List<String> by config(
        listOf("**/generated/**", "**/build/generated/**"),
    )

    private val marker: String by config("")

    override fun visitKtFile(file: KtFile) {
        if (isGenerated(file)) return
        val comments = comments(file)
        if (marker.isNotEmpty()) {
            reportMarked(comments, Regex(marker))
            return
        }
        val forbidden = comments.filterNot(::allowed)
        if (!autoCorrect) {
            forbidden.forEach { report(Finding(Entity.from(it), "NoComments: comment is not allowed.")) }
        } else if (forbidden.isNotEmpty()) {
            file.virtualFile?.run { detectedLineSeparator = detectedLineSeparator ?: "\n" }
            file.modifiedText = CommentRemoval.strip(file.text, forbidden.map { it.textRange })
        }
    }

    private fun reportMarked(comments: List<PsiElement>, pattern: Regex) {
        comments.forEachIndexed { index, comment ->
            if (!pattern.containsMatchIn(comment.text)) return@forEachIndexed
            val block = mutableListOf(comment)
            for (next in comments.drop(index + 1)) {
                if (!continues(block.last(), next) || pattern.containsMatchIn(next.text)) break
                block += next
            }
            report(Finding(Entity.from(comment), block.joinToString("\n") { it.text }))
        }
    }

    private fun continues(previous: PsiElement, next: PsiElement): Boolean {
        val between = next.containingFile.text.substring(previous.textRange.endOffset, next.textRange.startOffset)
        return previous.text.startsWith("//") && next.text.startsWith("//") && lineBreak.matches(between)
    }

    private fun comments(file: PsiFile): List<PsiElement> =
        file.collectDescendantsOfType<PsiComment> { it.parent !is KDoc && !it.text.startsWith("#!") }
            .sortedBy { it.textRange.startOffset }

    private fun allowed(comment: PsiElement): Boolean =
        isLicenseHeader(comment) || isSuppressionWithReason(comment)

    private fun isGenerated(file: KtFile): Boolean {
        val raw = (file.virtualFile?.path ?: file.name).replace('\\', '/')
        val relative = relativePath(raw, file.name)
        val path = Path.of(relative)
        val name = Path.of(file.name)
        return generated.any { glob ->
            val matcher = FileSystems.getDefault().getPathMatcher("glob:$glob")
            matcher.matches(path) || matcher.matches(name)
        }
    }

    private fun relativePath(raw: String, name: String): String {
        for (marker in listOf("/src/", "/build/")) {
            val at = raw.lastIndexOf(marker)
            if (at >= 0) return raw.substring(at + 1)
        }
        return if (raw.startsWith("src/") || raw.startsWith("build/")) raw else name
    }

    private fun isLicenseHeader(comment: PsiElement): Boolean {
        if (!isLeading(comment)) return false
        val header = leadingComments(comment.containingFile)
        if (header.none(::hasLicenseMarker) || todo.containsMatchIn(comment.text)) return false
        return hasLicenseMarker(comment) ||
            licenseLine.containsMatchIn(commentBody(comment.text)) ||
            continuation.containsMatchIn(comment.text) ||
            isCopyrightProse(comment, header)
    }

    private fun hasLicenseMarker(comment: PsiElement): Boolean =
        licenseMarker.containsMatchIn(comment.text) && !todo.containsMatchIn(comment.text)

    private fun isCopyrightProse(comment: PsiElement, header: List<PsiElement>): Boolean {
        val above = (header.takeWhile { it != comment } + comment).takeIf { lines -> lines.all { it.text.startsWith("//") } }.orEmpty()
        return above.any(::hasLicenseMarker) && above.none { it.text.contains("SPDX-License-Identifier", ignoreCase = true) }
    }

    private fun isLeading(comment: PsiElement): Boolean =
        leadingComments(comment.containingFile).any { it.textRange == comment.textRange }

    private fun leadingComments(file: PsiFile): List<PsiElement> {
        val text = file.text
        val block = mutableListOf<PsiElement>()
        var cursor = if (text.startsWith("#!")) text.substringBefore('\n').length else 0
        for (comment in comments(file)) {
            val between = text.substring(cursor, comment.textRange.startOffset)
            if (between.any { !it.isWhitespace() }) break
            if (block.isNotEmpty() && blankLine.containsMatchIn(between)) {
                if (block.any(::hasLicenseMarker)) break
                block.clear()
            }
            block += comment
            cursor = comment.textRange.endOffset
        }
        return block
    }

    private fun isSuppressionWithReason(comment: PsiElement): Boolean {
        val body = commentBody(comment.text)
        if (directive.containsMatchIn(body) && hasReason(directiveReason(body), directiveSeparator)) return true
        return attachedToSuppress(comment) && hasReason(body, separator)
    }

    private fun attachedToSuppress(comment: PsiElement): Boolean {
        val before = codeBefore(comment).trim()
        if (suppressOnly.matches(before)) return true
        if (before.isNotEmpty()) return false
        return suppressOnly.matches(previousLine(comment).trim())
    }

    private fun lineStart(comment: PsiElement): Int {
        val start = comment.textRange.startOffset
        val at = comment.containingFile.text.lastIndexOf('\n', (start - 1).coerceAtLeast(0))
        return if (at < 0) 0 else at + 1
    }

    private fun codeBefore(comment: PsiElement): String =
        comment.containingFile.text.substring(lineStart(comment), comment.textRange.startOffset)

    private fun previousLine(comment: PsiElement): String =
        comment.containingFile.text.substring(0, lineStart(comment)).removeSuffix("\n").substringAfterLast('\n')

    private fun commentBody(text: String): String =
        text.removePrefix("//").removePrefix("/*").removePrefix("*").removeSuffix("*/").trim()

    private fun directiveReason(body: String): String {
        val match = directive.find(body) ?: return body
        return body.substring(match.range.last + 1)
    }

    private fun hasReason(body: String, markers: Regex): Boolean {
        val match = markers.find(body) ?: return false
        val reason = body.substring(match.range.last + 1).trim().trim('*', '/', '-', ':', ' ')
        return reason.any { it.isLetterOrDigit() }
    }

    companion object {
        private val licenseMarker = Regex(
            """(?i)SPDX-License-Identifier|SPDX-FileCopyrightText|\bcopyright\b(?:[^\n]*\d{4}|[^\n]*\(c\)|[^\n]*©)|(?:\(c\)|©)[^\n]*\bcopyright\b""",
        )
        private val licenseLine = Regex(
            """(?i)^(?:SPDX-|copyright\b|licensed\b|all rights reserved\b|permission is hereby\b)""",
        )
        private val todo = Regex("""(?i)\b(?:TODO|FIXME)\b""")
        private val directive = Regex(
            """(?i)^(?:ktlint-(?:disable|enable)(?:-next-line|-line)?\b|detekt:(?:disable|enable)(?:-next-line)?\b)""",
        )
        private val suppressOnly = Regex(
            """^@(?:file:)?Suppress(?:Warnings)?\s*\((?:[^()"]|"(?:\\.|[^"\\])*")*\)\s*$""",
        )
        private val continuation = Regex("""(?m)^\s*\*""")
        private val lineBreak = Regex("""[ \t]*\n[ \t]*""")
        private val blankLine = Regex("""\n\s*\n""")
        private val separator = Regex("""^(?:--|—|:|because\b)""")
        private val directiveSeparator = Regex("""(?:--|—|(?i:\bbecause\b))""")
    }
}

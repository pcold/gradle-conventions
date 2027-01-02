package dev.pmcb.conventions.nocomments

import com.intellij.openapi.util.TextRange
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
        if (marker.isNotEmpty()) {
            reportMarked(comments(file), Regex(marker))
            return
        }
        val findings = findings(file)
        if (autoCorrect) delete(file, findings) else findings.forEach(::report)
    }

    private fun findings(file: KtFile): List<Finding> =
        comments(file).filterNot(::allowed).map { Finding(Entity.from(it), "NoComments: comment is not allowed.") }

    private fun delete(file: KtFile, findings: List<Finding>) {
        if (findings.isEmpty()) return
        file.virtualFile?.run { detectedLineSeparator = detectedLineSeparator ?: "\n" }
        file.modifiedText = CommentRemoval.strip(file.text, findings.map { it.entity.location.text }.map { TextRange(it.start, it.end) })
    }

    private fun reportMarked(comments: List<PsiElement>, pattern: Regex) {
        val runs = mutableListOf<MutableList<PsiElement>>()
        for (comment in comments) {
            if (runs.isEmpty() || !continues(runs.last().last(), comment)) runs += mutableListOf<PsiElement>()
            runs.last() += comment
        }
        for (run in runs) {
            val marked = run.filter { pattern.containsMatchIn(it.text) }
            if (marked.isEmpty()) continue
            val first = run.first()
            val lines = if (first in marked || codeBefore(first).isBlank()) run else run.drop(1)
            report(Finding(Entity.from(lines.first()), lines.joinToString("\n") { it.text }))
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
        if (todo.containsMatchIn(comment.text)) return false
        return hasLicenseMarker(comment) ||
            licenseLine.containsMatchIn(commentBody(comment.text)) ||
            continuation.containsMatchIn(comment.text) ||
            isLineHeader(comment, header)
    }

    private fun hasLicenseMarker(comment: PsiElement): Boolean =
        licenseMarker.containsMatchIn(comment.text) && !todo.containsMatchIn(comment.text)

    private fun isLineHeader(comment: PsiElement, header: List<PsiElement>): Boolean =
        comment.text.startsWith("//") && header.any { it.text.startsWith("//") && hasLicenseMarker(it) }

    private fun isLeading(comment: PsiElement): Boolean =
        leadingComments(comment.containingFile).any { it.textRange == comment.textRange }

    private fun leadingComments(file: PsiFile): List<PsiElement> {
        val text = file.text
        val blocks = mutableListOf<MutableList<PsiElement>>()
        var cursor = if (text.startsWith("#!")) text.substringBefore('\n').length else 0
        for (comment in comments(file)) {
            val between = text.substring(cursor, comment.textRange.startOffset)
            if (between.any { !it.isWhitespace() }) break
            if (blocks.isEmpty() || blankLine.containsMatchIn(between)) blocks += mutableListOf<PsiElement>()
            blocks.last() += comment
            cursor = comment.textRange.endOffset
        }
        return blocks.filter { it.any(::hasLicenseMarker) }.flatten()
    }

    private fun isSuppressionWithReason(comment: PsiElement): Boolean {
        val body = commentBody(comment.text)
        if (directive.containsMatchIn(body) && hasReason(directiveReason(body), directiveSeparator)) return true
        return isReasonForSuppress(comment)
    }

    internal fun isReasonForSuppress(comment: PsiElement): Boolean =
        attachedToSuppress(comment) && hasReason(commentBody(comment.text), separator)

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
            """(?i)SPDX-License-Identifier|SPDX-FileCopyrightText|\bcopyright\b(?:[^\n]*\d{4}|[^\n]*\(c\)|[^\n]*©)|(?:\(c\)|©)[^\n]*\bcopyright\b|(?:^|\n)[/*\s]*licensed\s+(?:to|under)\b""",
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

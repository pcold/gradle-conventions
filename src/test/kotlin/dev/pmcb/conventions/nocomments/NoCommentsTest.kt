package dev.pmcb.conventions.nocomments

import dev.detekt.test.TestConfig
import dev.detekt.test.lint
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NoCommentsTest {
    private val rule = NoComments(TestConfig("autoCorrect" to false))

    @Test
    fun reportsLineComment() {
        assertEquals(1, rule.lint("val n = 1\n// hidden\n").size)
    }

    @Test
    fun reportsBlockComment() {
        assertEquals(1, rule.lint("val n = 1\n/* hidden */\n").size)
    }

    @Test
    fun reportsKDoc() {
        assertEquals(1, rule.lint("/** hidden */\nfun f() = 1\n").size)
    }

    @Test
    fun reportsTrailingComment() {
        assertEquals(1, rule.lint("val n = 1 // hidden\n").size)
    }

    @Test
    fun ignoresSlashSlashInsideString() {
        assertTrue(rule.lint("""val s = "http://example.com // not a comment"""").isEmpty())
    }

    @Test
    fun ignoresBlockMarkersInsideString() {
        assertTrue(rule.lint("""val s = "/* not a comment */"""").isEmpty())
    }

    @Test
    fun ignoresMarkersInsideRawString() {
        val code = "val s = \"\"\"\n  // not a comment\n  /* still not */\n\"\"\"\n"
        assertTrue(rule.lint(code).isEmpty())
    }

    @Test
    fun ignoresMarkersInsideStringTemplate() {
        val code = "val n = 1\nval s = \"value \${\"// nested /* x */\"}\"\n"
        assertTrue(rule.lint(code).isEmpty())
    }

    @Test
    fun ignoresMarkersInsideRawStringTemplate() {
        val code = "val s = \"\"\"\n  \${\"// nested\"}\n  /* not a comment */\n\"\"\"\n"
        assertTrue(rule.lint(code).isEmpty())
    }

    @Test
    fun allowsSpdxLicenseHeader() {
        val code = "// SPDX-License-Identifier: MIT\nval n = 1\n"
        assertTrue(rule.lint(code).isEmpty())
    }

    @Test
    fun allowsCopyrightYearHeader() {
        val code = "/*\n * Copyright 2026 Example\n */\nval n = 1\n"
        assertTrue(rule.lint(code).isEmpty())
    }

    @Test
    fun allowsCopyrightCHeader() {
        val code = "// Copyright (c) Example\nval n = 1\n"
        assertTrue(rule.lint(code).isEmpty())
    }

    @Test
    fun reportsCopyrightWithoutYearOrC() {
        val code = "// Copyright Example\nval n = 1\n"
        assertEquals(1, rule.lint(code).size)
    }

    @Test
    fun reportsCommentAfterLicenseHeader() {
        val code = "// SPDX-License-Identifier: MIT\n\n// hidden\nval n = 1\n"
        assertEquals(1, rule.lint(code).size)
    }

    @Test
    fun reportsLicenseTextThatIsNotAtTop() {
        val code = "val n = 1\n// Copyright 2026 Example\n"
        assertEquals(1, rule.lint(code).size)
    }

    @Test
    fun allowsSuppressWithReasonAfterSeparator() {
        val code = "@Suppress(\"UNUSED\") // -- kept for the adapter\nval n = 1\n"
        assertTrue(rule.lint(code).isEmpty())
    }

    @Test
    fun allowsSuppressWithBecauseReason() {
        val code = "@Suppress(\"UNUSED\") // because the adapter needs it\nval n = 1\n"
        assertTrue(rule.lint(code).isEmpty())
    }

    @Test
    fun allowsKtlintSuppressionWithReason() {
        val code = "// ktlint-disable standard:filename -- generated type name\nval n = 1\n"
        assertTrue(rule.lint(code).isEmpty())
    }

    @Test
    fun allowsDetektSuppressionWithReason() {
        val code = "// detekt:disable NoComments -- fixture keeps a marker\nval n = 1\n"
        assertTrue(rule.lint(code).isEmpty())
    }

    @Test
    fun reportsSuppressWithoutReason() {
        val code = "@Suppress(\"UNUSED\") //\nval n = 1\n"
        assertEquals(1, rule.lint(code).size)
    }

    @Test
    fun reportsSuppressWithoutSeparator() {
        val code = "@Suppress(\"UNUSED\") // kept for the adapter\nval n = 1\n"
        assertEquals(1, rule.lint(code).size)
    }

    @Test
    fun reportsCodeAfterAnnotationAsNotAReason() {
        val code = "@Suppress(\"UNUSED\") val n = 1 // -- kept for the adapter\n"
        assertEquals(1, rule.lint(code).size)
    }

    @Test
    fun reportsCodeAfterAnnotationThatEndsInParenthesis() {
        val code = "@Suppress(\"UNUSED\") val n = listOf(1) // TODO: remove\n"
        assertEquals(1, rule.lint(code).size)
    }

    @Test
    fun reportsNextLineCommentAfterAnnotationAndCall() {
        val code = "@Suppress(\"UNUSED\") fun f() = g()\n// Note: leftover\nfun g() = 1\n"
        assertEquals(1, rule.lint(code).size)
    }

    @Test
    fun reportsCommentsWhenSuppressHasNoReason() {
        val code = "@Suppress(\"NoComments\")\nfun f() {\n    // hidden\n}\n"
        assertEquals(1, rule.lint(code).size)
    }

    @Test
    fun reportsCommentsWhenFileSuppressHasNoReason() {
        val code = "@file:Suppress(\"NoComments\")\n// hidden\nval n = 1\n"
        assertEquals(1, rule.lint(code).size)
    }

    @Test
    fun reportsTodoDirectlyUnderSpdxHeader() {
        val code = "// SPDX-License-Identifier: MIT\n// TODO: hack\nval n = 1\n"
        assertEquals(1, rule.lint(code).size)
    }

    @Test
    fun allowsSpdxFileCopyrightThenLicenseIdentifier() {
        val code = "// SPDX-FileCopyrightText: 2026 Example\n// SPDX-License-Identifier: MIT\nval n = 1\n"
        assertTrue(rule.lint(code).isEmpty())
    }

    @Test
    fun allowsMultilineSlashSlashLicenseHeader() {
        val code = "// Copyright 2026 Example\n// Licensed under the MIT license\nval n = 1\n"
        assertTrue(rule.lint(code).isEmpty())
    }

    @Test
    fun allowsSuppressReasonOnNextLine() {
        val code = "@Suppress(\"UNUSED\")\n// -- kept for the adapter\nval n = 1\n"
        assertTrue(rule.lint(code).isEmpty())
    }

    @Test
    fun reportsTodoAfterSuppressOnNextLine() {
        val code = "@Suppress(\"UNUSED\")\n// TODO: remove hack\nval n = 1\n"
        assertEquals(1, rule.lint(code).size)
    }

    @Test
    fun reportsSuppressReasonAfterBlankLine() {
        val code = "@Suppress(\"UNUSED\")\n\n// -- kept for the adapter\nval n = 1\n"
        assertEquals(1, rule.lint(code).size)
    }

    @Test
    fun reportsSuppressProseWithoutAnnotation() {
        val code = "// Suppress retries here because the server is slow\nval n = 1\n"
        assertEquals(1, rule.lint(code).size)
    }

    @Test
    fun reportsKtlintSuppressionWithoutReason() {
        val code = "// ktlint-disable standard:filename\nval n = 1\n"
        assertEquals(1, rule.lint(code).size)
    }

    @Test
    fun skipsGeneratedPathWhenGlobMatches() {
        val generated = NoComments(TestConfig("autoCorrect" to false, "generated" to listOf("*.kt")))
        assertTrue(generated.lint("// hidden\nval n = 1\n").isEmpty())
    }

    @Test
    fun reportsCommentWhenGeneratedGlobDoesNotMatch() {
        val generated = NoComments(TestConfig("autoCorrect" to false, "generated" to listOf("**/generated/**")))
        assertEquals(1, generated.lint("// hidden\nval n = 1\n").size)
    }

    @Test
    fun ignoresShebangAndAllowsTheLicenseBelowIt() {
        val code = "#!/usr/bin/env kotlin\n\n// SPDX-License-Identifier: MIT\nval n = 1\n"
        assertTrue(rule.lint(code, compile = false).isEmpty())
    }

    @Test
    fun allowsHeaderLineThatNamesTheProjectBeforeTheCopyright() {
        val code = "// Example, Copyright 2026 Example\n// Licensed under the MIT license\nval n = 1\n"
        assertTrue(rule.lint(code).isEmpty())
    }

    @Test
    fun reportsHeaderLinesWhenOnlyATodoHasTheMarker() {
        val code = "// TODO: Copyright 2026 Example\n// All rights reserved\nval n = 1\n"
        assertEquals(2, rule.lint(code).size)
    }

    @Test
    fun markerReportsTheTextOfMatchingCommentsEvenWhenAllowed() {
        val marked = NoComments(TestConfig("autoCorrect" to true, "marker" to "TODO|HACK"))
        val code = "// TODO: first\n// more detail\n// HACK: second\nval n = 1 // plain\n" +
            "// ktlint-disable standard:filename -- TODO rename\n"
        assertEquals(
            listOf("// TODO: first\n// more detail\n// HACK: second", "// ktlint-disable standard:filename -- TODO rename"),
            marked.lint(code).map { it.message },
        )
    }

    @Test
    fun markerReportsTheWholeRunFromItsFirstLine() {
        val marked = NoComments(TestConfig("autoCorrect" to true, "marker" to "TODO|workaround"))
        val code = "val a = 1 // plain\n// The first call is dropped, so retry\n// as a workaround.\n\n// apart\n" +
            "val b = 2 // TODO: trailing\n// and its detail\n"
        val findings = marked.lint(code)
        assertEquals(
            listOf("// The first call is dropped, so retry\n// as a workaround.", "// TODO: trailing\n// and its detail"),
            findings.map { it.message },
        )
        assertEquals(listOf(2, 6), findings.map { it.entity.location.source.line })
    }
}

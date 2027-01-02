package dev.pmcb.conventions.nocomments

import com.intellij.psi.PsiComment
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiWhiteSpace
import dev.detekt.api.modifiedText
import dev.detekt.test.TestConfig
import dev.detekt.test.lint
import dev.detekt.test.utils.compileContentForTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class NoCommentsAutoCorrectTest {
    @Test
    fun removesWholeLineComments() {
        assertFixed("val a = 1\n// x\n/* y\n z */\nval b = 2\n", "val a = 1\nval b = 2\n")
    }

    @Test
    fun removesKDocAndKeepsIndentation() {
        assertFixed("class A {\n    /**\n     * x\n     */\n    fun f() = 1\n}\n", "class A {\n    fun f() = 1\n}\n")
    }

    @Test
    fun removesTrailingCommentWithItsSpaces() {
        assertFixed("val a = 1  // x\nval b = 2 /* y */ // z\n", "val a = 1\nval b = 2\n")
    }

    @Test
    fun mergesTheBlankLinesAroundARemovedComment() {
        assertFixed("val a = 1\n\n// x\n// y\n\n// z\n\nval b = 2\n", "val a = 1\n\nval b = 2\n")
    }

    @Test
    fun keepsBlankLinesThatNoCommentLeft() {
        assertFixed("val a = 1\n\n\nval b = 2\n// x\n\nval c = 3\n", "val a = 1\n\n\nval b = 2\n\nval c = 3\n")
    }

    @Test
    fun removesBlankLinesLeftAtTheEdgesOfTheFile() {
        assertFixed("// x\n\nval a = 1\n\n// y\n", "val a = 1\n")
        assertFixed("val a = 1\n// y", "val a = 1\n")
        assertFixed("// x\n\n// y\n", "")
    }

    @Test
    fun removesACommentWithTrailingSpacesAboveTheLastComment() {
        assertFixed("val a = 1 // x  \n\n// y\n", "val a = 1\n")
        assertFixed("val a = 1\n// x  \n  \n\n// y", "val a = 1\n")
    }

    @Test
    fun keepsTokensApartWhenACommentSeparatedThem() {
        assertFixed("val/* x */a = 1 /* y */ + 2\n", "val a = 1 + 2\n")
        assertFixed("val a = maxOf(/* x */1, /* y */ 2 /* z */)\n", "val a = maxOf(1, 2)\n")
        assertFixed("/* x */ val a = 1\n", "val a = 1\n")
        assertFixed("val a = 1 + /*\n*/ 2\n", "val a = 1 + 2\n")
        assertFixed("fun f() { val a = 1; /* x */ ; val b = 2 }\n", "fun f() { val a = 1; ; val b = 2 }\n")
        assertFixed("fun f() { val a = 1 /* x */; val b = 2 }\n", "fun f() { val a = 1; val b = 2 }\n")
    }

    @Test
    fun removesOnlyCommentsInsideStringTemplates() {
        val code = "val a = \"  // s \${/* x */1}  \"\nval b = \"\"\"\n\n  /* s */\n\${\n  // x\n  1\n}\n\n\"\"\" // y\n"
        val fixed = "val a = \"  // s \${ 1}  \"\nval b = \"\"\"\n\n  /* s */\n\${\n  1\n}\n\n\"\"\"\n"
        assertFixed(code, fixed)
    }

    @Test
    fun keepsAllowedComments() {
        assertUnchanged("// SPDX-License-Identifier: MIT\n\n@Suppress(\"UNUSED\") // -- kept for the adapter\nval a = 1\n")
        assertUnchanged("#!/usr/bin/env kotlin\nval a = 1\n")
        assertUnchanged("@Suppress(\"UNUSED\")\n// -- kept for the adapter\nval a = 1\n")
        assertUnchanged("// Copyright 2026 Example\n//\n// Use of this code is governed by a license\n// in the LICENSE file.\nval a = 1\n")
        assertFixed("// x\n\n/* Copyright 2026 Example */\nval a = 1\n", "/* Copyright 2026 Example */\nval a = 1\n")
        assertUnchanged("// Part of Example.\n//\n// Copyright (C) 2026 A\n// SPDX-License-Identifier: MIT\n//\n// You may not use this file.\nval a = 1\n")
        assertUnchanged("/* Licensed to Example under one or more\n   agreements regarding copyright ownership. */\nval a = 1\n")
        assertUnchanged("/*\n * Copyright The Authors.\n *\n * Licensed under MIT\n */\nval a = 1\n")
        assertFixed(
            "// Copyright 2026 A\n\n// x\n\n// Licensed under MIT\n// as in the LICENSE file\n\n// y\nval a = 1\n",
            "// Copyright 2026 A\n\n// Licensed under MIT\n// as in the LICENSE file\n\nval a = 1\n",
        )
        assertFixed("// Copyright 2026 A\n/** x */\nval a = 1\n", "// Copyright 2026 A\nval a = 1\n")
        assertFixed("// Copyright 2026 A\n// TODO: x\n// Licensed under MIT\nval a = 1\n", "// Copyright 2026 A\n// Licensed under MIT\nval a = 1\n")
    }

    private fun assertFixed(code: String, expected: String) {
        assertEquals(expected, fix(code))
        assertEquals(codeOf(code), codeOf(expected))
        assertUnchanged(expected)
    }

    private fun assertUnchanged(code: String) = assertEquals(null, fix(code))

    private fun fix(code: String): String? {
        val file = compileContentForTest(code)
        assertEquals(0, NoComments(TestConfig("autoCorrect" to true)).lint(file).size)
        return file.modifiedText
    }

    private fun codeOf(code: String): List<String> {
        val nodes = mutableListOf<String>()
        fun visit(element: PsiElement, depth: Int) {
            if (element is PsiComment || element is PsiWhiteSpace) return
            val text = if (element.firstChild == null) element.text else ""
            nodes += "$depth ${element.node.elementType} $text"
            generateSequence(element.firstChild) { it.nextSibling }.forEach { visit(it, depth + 1) }
        }
        visit(compileContentForTest(code), 0)
        return nodes
    }
}

package dev.pmcb.conventions

import dev.pmcb.conventions.harness.ConsumerBuild
import dev.pmcb.conventions.harness.WarmTestKit
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

@ExtendWith(WarmTestKit::class)
class UiNoCommentsPluginTest {
    @TempDir
    lateinit var projectDir: Path

    @BeforeEach
    fun writeProject() {
        projectDir.resolve("settings.gradle.kts").writeText("rootProject.name = \"sample\"\n")
        configure("")
        EslintInstall.linkInto(projectDir.resolve("ui"))
    }

    @Test
    fun allowsOnlyTheDocumentedComments() {
        val allowed = mapOf(
            "spdx.ts" to "// SPDX-License-Identifier: MIT\nexport const n = 1;\n",
            "spdx-pair.ts" to "// SPDX-FileCopyrightText: 2026 Example\n// SPDX-License-Identifier: MIT\nexport {};\n",
            "copyright-lines.ts" to "// Copyright 2026 Example\n// Licensed under the MIT license\nexport {};\n",
            "copyright-block.tsx" to "/*\n * Sample\n * Copyright (c) Example\n */\nexport const a = <p />;\n",
            "copyright-unstarred.ts" to "/*\nCopyright 2026 Example\nMore terms\n*/\nexport {};\n",
            "copyright-indented.ts" to "/*\n  Sample\n  Copyright 2026 Example\n*/\nexport {};\n",
            "apache-lines.ts" to
                "// Copyright 2026 Example\n// Licensed under the Example License;\n// you may not use this file\nexport {};\n",
            "licensed-block.ts" to "/* Licensed to Example under one license */\nexport {};\n",
            "two-headers.ts" to "// SPDX-License-Identifier: MIT\n\n/* Copyright 2026 Example */\nexport {};\n",
            "line-below-second-header.ts" to
                "// SPDX-License-Identifier: MIT\n\n/* Copyright 2026 Example */\n// see the license file\nexport {};\n",
            "license-text-block.ts" to
                "// Copyright (c) 2026 Example\n/*\n * Example License\n *\n * Permission is hereby granted\n */\nexport {};\n",
            "shebang.ts" to "#!/usr/bin/env node\n// SPDX-License-Identifier: MIT\nexport {};\n",
            "disable-next-line.ts" to "// eslint-disable-next-line no-console -- startup banner\nconsole.log(1);\n",
            "disable-line.ts" to "console.log(1); // eslint-disable-line -- startup banner\n",
            "disable-block.ts" to
                "/* eslint-disable no-console --\n startup banner */\nconsole.log(1);\n/* eslint-enable no-console -- end */\n",
            "disable-jsx.tsx" to
                "export const a = <p>{/* eslint-disable-next-line sample/rule -- fixture text */}{1}</p>;\n",
            "expect-dashes.ts" to "// @ts-expect-error -- the types lag\nexport const n: string = 1;\n",
            "expect-colon.ts" to "// @ts-expect-error: the types lag\nexport const n: string = 1;\n",
            "expect-because.ts" to "/* @ts-expect-error because the types lag */\nexport const n: string = 1;\n",
            "strings.ts" to "export const s = 'http://example.com // no' + \"/* no */\";\n",
            "template.ts" to "export const s = `// no \${'/* no */'} /* no */\n// no`;\n",
            "regex.ts" to "export const r = [/\\/\\/ no/, /[/*] no [*/]/, /https?:[/][/]/];\n",
            "jsx-text.tsx" to "export const a = <a href=\"//example.com\">// no /* no */ http://example.com</a>;\n",
            "generated/client.ts" to "// hidden\nexport {};\n",
            "src/generated/client.ts" to "// hidden\nexport {};\n",
        )
        val reported = mapOf(
            "line.ts" to "// hidden\nexport {};\n",
            "block.ts" to "export {};\n/* hidden */\n",
            "doc.ts" to "/** hidden */\nexport const n = 1;\n",
            "trailing.ts" to "export const n = 1; // hidden\n",
            "only-comment.ts" to "// hidden\n",
            "module.mts" to "// hidden\nexport {};\n",
            "common.cts" to "// hidden\nexport {};\n",
            "jsx-child.tsx" to "export const a = <p>{/* hidden */}</p>;\n",
            "jsx-attribute.tsx" to "export const a = <p /* hidden */ id=\"a\" />;\n",
            "template-expression.ts" to "export const s = `\${1 /* hidden */}`;\n",
            "after-string.ts" to "export const s = '// no'; // hidden\n",
            "after-regex.ts" to "export const r = /\\/\\//; // hidden\n",
            "reference.ts" to "/// <reference types=\"node\" />\nexport {};\n",
            "copyright-prose.ts" to "// Copyright Example\nexport {};\n",
            "license-below-code.ts" to "export {};\n// Copyright 2026 Example\n",
            "license-then-gap.ts" to "// SPDX-License-Identifier: MIT\n\n// Licensed code below\nexport {};\n",
            "license-then-prose.ts" to "// SPDX-License-Identifier: MIT\n/** hidden */\nexport {};\n",
            "license-with-todo.ts" to "// Copyright 2026 Example TODO: hidden\nexport {};\n",
            "disable-bare.ts" to "// eslint-disable-next-line no-console\nconsole.log(1);\n",
            "disable-empty-reason.ts" to "// eslint-disable-next-line no-console -- .\nconsole.log(1);\n",
            "disable-block-bare.ts" to "/* eslint-disable */\nexport {};\n",
            "disable-inert.ts" to "// eslint-disable no-console -- a line comment has no effect\nexport {};\n",
            "expect-bare.ts" to "// @ts-expect-error\nexport const n: string = 1;\n",
            "expect-no-separator.ts" to "// @ts-expect-error hidden\nexport const n: string = 1;\n",
            "expect-prose.ts" to "/* @ts-expect-error: hidden\n more */\nexport {};\n",
            "ignore.ts" to "// @ts-ignore -- the types lag\nexport const n: string = 1;\n",
            "nocheck.ts" to "// @ts-nocheck -- the types lag\nexport {};\n",
        )
        (allowed + reported).forEach { (name, source) -> write(name, source) }
        write(
            "self-disable.ts",
            "/* eslint-disable conventions/no-comments -- fixture */\n// hidden\nexport {};\n// hidden\n",
        )
        write("todo-marker.ts", "// TODO: Copyright 2026 Example\n// All rights reserved\nexport {};\n")

        build().succeedsOnce("uiNoCommentsBaseline")

        val expected = reported.mapValues { 1 } + mapOf("self-disable.ts" to 2, "todo-marker.ts" to 2)
        assertEquals(expected.toSortedMap(), baselineCounts())
    }

    @Test
    fun checkFailsOnNewCommentsAndOnAStaleBaseline() {
        write("src/App.ts", "// first\nexport {};\n")
        val failed = build().fails(NOT_ALLOWED, "check")
        assertEquals(TaskOutcome.FAILED, failed.task(":uiNoComments")!!.outcome)

        build().succeedsOnce("uiNoCommentsBaseline")
        val passed = build().succeeds("check")
        assertEquals(TaskOutcome.SUCCESS, passed.task(":uiNoComments")!!.outcome)

        write("src/App.ts", "// first\n// second\nexport {};\n")
        build().failsOnce(NOT_ALLOWED, "check")

        write("src/App.ts", "export {};\n")
        val stale = build().failsOnce("run uiNoCommentsBaseline", "check")
        assertFalse(NOT_ALLOWED in stale.output, stale.output)
        build().succeedsOnce("check", "uiNoCommentsBaseline")
        assertEquals(emptyMap<String, Int>(), baselineCounts())
    }

    @Test
    fun checkFailsWhenTheBaselineListsAFileThatIsNotChecked() {
        write("src/App.ts", "// hidden\nexport {};\n")
        write("src/Kept.ts", "// hidden\nexport {};\n")
        build().succeedsOnce("uiNoCommentsBaseline")
        configure("uiNoComments { generated.add(\"src/App.ts\") }")
        build().failsOnce(NOT_CHECKED, "check")
        configure("")
        build().succeedsOnce("check")

        projectDir.resolve("ui/src/App.ts").deleteExisting()
        build().failsOnce(NOT_CHECKED, "check")
        build().succeedsOnce("uiNoCommentsBaseline", "check")
        assertEquals(mapOf("src/Kept.ts" to 1), baselineCounts())
    }

    @Test
    fun aParseErrorFailsAndKeepsTheBaseline() {
        write("src/App.ts", "// hidden\nexport {};\n")
        build().succeedsOnce("uiNoCommentsBaseline")
        write("src/Broken.ts", "export const = ;\n")
        build().failsOnce("Parsing error", "uiNoCommentsBaseline")
        assertEquals(mapOf("src/App.ts" to 1), baselineCounts())
    }

    @Test
    fun leavesTheFrontEndLintSetupAlone() {
        write("eslint.config.js", "throw new Error('loaded');\n")
        write("eslint-suppressions.json", "{\"src/App.ts\":{\"no-console\":{\"count\":1}}}\n")
        write("src/App.ts", "export {};\n")
        write("dist/bundle.d.ts", "// hidden\nexport {};\n")
        build().succeedsOnce("check")
        assertFalse(projectDir.resolve("ui-no-comments-baseline.json").exists())
    }

    @Test
    fun honorsTheConfiguredDirectoryAndGeneratedGlobs() {
        configure("uiNoComments { directory = file(\"web\"); generated.add(\"**/*.gen.ts\") }")
        Files.move(projectDir.resolve("ui"), projectDir.resolve("web"))
        listOf("src/routes.gen.ts", "src/generated/client.ts", "dist/bundle.d.ts", "coverage/report.ts").forEach {
            write(it, "// hidden\nexport {};\n", "web")
        }
        write("src/App.ts", "export {};\n", "web")
        build().succeedsOnce("check")
        write("src/App.ts", "// hidden\nexport {};\n", "web")
        val failed = build().failsOnce(NOT_ALLOWED, "check")
        assertTrue("App.ts" in failed.output, failed.output)
        assertFalse("routes.gen.ts" in failed.output, failed.output)
    }

    @Test
    fun passesWhenEveryTypeScriptFileIsGenerated() {
        write("src/generated/client.ts", "// hidden\nexport {};\n")
        build().succeedsOnce("check", "uiNoCommentsBaseline")
        assertEquals(emptyMap<String, Int>(), baselineCounts())
    }

    @Test
    fun failsWhenEslintIsNotInstalled() {
        projectDir.resolve("ui/node_modules").deleteExisting()
        write("src/App.ts", "export {};\n")
        build().failsOnce("ESLint is not installed in", "check")
    }

    private fun configure(extra: String) {
        projectDir.resolve("build.gradle.kts").writeText("plugins { id(\"dev.pmcb.conventions.ui-no-comments\") }\n$extra\n")
    }

    private fun write(name: String, source: String, directory: String = "ui") {
        val file = projectDir.resolve(directory).resolve(name)
        file.parent.createDirectories()
        file.writeText(source)
    }

    private fun baselineCounts(): Map<String, Int> =
        Regex(""""([^"]+)": \{\s*"conventions/no-comments": \{\s*"count": (\d+)""")
            .findAll(projectDir.resolve("ui-no-comments-baseline.json").readText())
            .associate { it.groupValues[1] to it.groupValues[2].toInt() }
            .toSortedMap()

    private fun build() = ConsumerBuild(projectDir, injectPlugins = true, alwaysRuns = ALWAYS_RUNS)

    companion object {
        private const val NOT_CHECKED = "lists files that are gone or no longer checked"
        const val NOT_ALLOWED = "Comment is not allowed."
        val ALWAYS_RUNS = mapOf(
            "uiNoComments" to "Its ESLint comes from front-end dependencies that Gradle does not track.",
            "check" to "It depends on uiNoComments.",
        )
    }
}

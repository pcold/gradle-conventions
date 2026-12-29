package conventions

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CoverageThresholdsTest {
    @Test
    fun readsFlatGlobAndPerFileThresholds() {
        val source = """
            export default defineConfig(({ mode }) => {
              const slash = /["'{]\/[/{]/g;
              const half = total / 2 / 1;
              const text = `${'$'}{half} { "`;
              return {
                fs: mode === 'test' ? { allow: ['.'] } : undefined,
                test: {
                  // coverage: { thresholds: { lines: 1 } },
                  coverage: {
                    ...coverageConfigDefaults,
                    'thresholds': {
                      perFile: true,
                      autoUpdate: (value) => Math.floor(value),
                      lines: 80.5, /* lines: 2, */
                      "branches": -1_0,
                      lines: 81,
                      'src/{a,b}/**.ts': { functions: 70, perFile: false },
                      "src/core/index.ts": { 100: true },
                    } as const,
                  },
                } satisfies InlineConfig,
              };
            });
        """.trimIndent()
        val expected = mapOf(
            "perFile" to "1",
            "lines" to "81",
            "branches" to "-10",
            "'src/{a,b}/**.ts' functions" to "70",
            "'src/core/index.ts' lines" to "100",
            "'src/core/index.ts' functions" to "100",
            "'src/core/index.ts' branches" to "100",
            "'src/core/index.ts' statements" to "100",
        )
        assertEquals(expected, read(source))
    }

    @Test
    fun ignoresUnrelatedProperties() {
        val sources = listOf(
            "",
            "export default { thresholds: { lines: 80 }, coverage: { thresholds: { lines: 80 } } }",
            "export default { plugins: [budget({ thresholds: { lines: 80 } })], test: { thresholds: { lines: 80 } } }",
            "export default { test: { coverage: { lines: 80, watermarks: { thresholds: { lines: 80 } } } } }",
            "export default { groups: [{ name: 'vendor', test: vendorPattern }, { test: new RegExp('x') }, { test: /x/ }] }",
            "const groups = [{ name: 'vendor', test: vendorPattern }];\nexport default defineConfig({ build: { groups } })",
            "export default defineConfig(({ mode }) => { const groups = [{ test: /x/ }]; return { build: { groups } } })",
            "export default { plugins: [{ config() { return { test: shared } } }] }",
        )
        sources.forEach { assertEquals(emptyMap<String, String>(), read(it), it) }
    }

    @Test
    fun readsDeclaredConfigurations() {
        val sources = listOf(
            "const config = { test: { coverage: { thresholds: { lines: 80 } } } } satisfies UserConfig;\nexport default config;",
            "export default mergeConfig(viteConfig, defineConfig({ test: { coverage: { thresholds: { lines: 80 } } } }))",
            "module.exports = async () => { const port = 1; return { test: { coverage: { thresholds: { lines: 80 } } } } }",
        )
        sources.forEach { assertEquals(mapOf("lines" to "80"), read(it), it) }
    }

    @Test
    fun ignoresSharedSettingsOfOtherProjects() {
        val source = "export default { test: { projects: [{ test: { ...shared } }], coverage: { thresholds: { lines: 80 } } } }"
        assertEquals(mapOf("lines" to "80"), read(source))
        val declared = "const unit = defineProject({ ...shared, test: { name: 'unit' } });\n"
        assertEquals(mapOf("lines" to "80"), read(declared + source.replace("{ test: { ...shared } }", "unit")))
    }

    @Test
    fun rejectsThresholdsItCannotRead() {
        val sources = mapOf(
            "export default { test: { coverage: { thresholds: { lines: 80 } } }" to "a bracket is not closed",
            "export default { test: [ }" to "brackets do not match",
            "export default { a: 'b }" to "string is not closed",
            config("lines: minimum") to "lines is not a number literal",
            config("lines: ci ? 80 : 70") to "lines is not a number literal",
            config("lines") to "lines is not a number literal",
            config("perFile: strict") to "perFile is not true or false",
            config("...shared, lines: 80") to "a spread or a computed key",
            config("'src/**': { [metric]: 80 }") to "'src/**' thresholds contain",
            config("'src/**': shared") to "'src/**' is not an object literal",
            config("lines: 80") + config("lines: 70") to "more than once",
            "export default { test: { coverage: { thresholds } } }" to "must be object literals",
            "export default { test: { coverage: { thresholds: { lines: 80 }, ...shared } } }" to "must be object literals",
            "export default { test: { coverage: shared } }" to "must be object literals",
            config("lines: 80") + "mergeConfig(base, { test: { coverage: shared } })" to "more than once",
            config("lines: 80") + "mergeConfig(base, { test: { coverage: { ...shared } } })" to "more than once",
            "export default { test: mode === 'ci' ? { coverage: { thresholds: { lines: 80 } } } : {} }" to "must be object literals",
            "const config: UserConfig = { test: shared };\nexport default config" to "must be object literals",
            "const config = defineConfig(() => { return { test: shared } });\nmodule.exports = config" to "must be object literals",
            "const base = ${config("lines: 80").removePrefix("export default ")}export default { ...base, test: { css: true } }" to "after any spread",
            "const base = ${config("lines: 80").removePrefix("export default ")}export default { ...base, test: { coverage: { all: true } } }" to
                "after any spread",
            "export default defineConfig(() => { if (ci) { return { test: ciTest } } return { test: { coverage: { thresholds: { lines: 80 } } } } })" to
                "more than once",
            "export default defineConfig(() => { const test = shared; return { test } })" to "must be object literals",
            "export default { test }" to "must be object literals",
        )
        sources.forEach { (source, reason) ->
            val failure = assertThrows(UnreadableThresholds::class.java, { read(source) }, source)
            assertTrue(failure.message!!.contains(reason), "$source: ${failure.message}")
        }
    }

    private fun config(thresholds: String): String = "export default { test: { coverage: { thresholds: { $thresholds } } } };\n"

    private fun read(source: String): Map<String, String> = CoverageThresholds.read(source).mapValues { it.value.toPlainString() }
}

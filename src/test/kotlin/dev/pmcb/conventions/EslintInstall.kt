package dev.pmcb.conventions

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createSymbolicLinkPointingTo

object EslintInstall {
    private val directory: Path by lazy {
        val install = Files.createTempDirectory("eslint")
        Runtime.getRuntime().addShutdownHook(Thread { install.toFile().deleteRecursively() })
        listOf("package.json", "package-lock.json").forEach { name ->
            Files.copy(Path.of(System.getProperty("user.dir"), "src/test/resources/ui", name), install.resolve(name))
        }
        val process = ProcessBuilder("npm", "ci", "--ignore-scripts", "--no-audit", "--no-fund")
            .directory(install.toFile())
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { output }
        install
    }

    fun linkInto(frontEnd: Path) {
        frontEnd.createDirectories()
        listOf("package.json", "node_modules").forEach {
            frontEnd.resolve(it).createSymbolicLinkPointingTo(directory.resolve(it))
        }
    }

    fun forwardingModules(): Map<String, String> {
        val installed = "require(\"node:module\").createRequire(\"$directory/package.json\")"
        return mapOf(
            "node_modules/eslint/bin/eslint.js" to "require(\"$directory/node_modules/eslint/bin/eslint.js\");\n",
            "node_modules/typescript-eslint/index.js" to "module.exports = $installed(\"typescript-eslint\");\n",
        )
    }
}

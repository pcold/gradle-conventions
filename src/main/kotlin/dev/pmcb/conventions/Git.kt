package dev.pmcb.conventions

import org.gradle.api.GradleException
import java.io.File

internal object Git {
    fun run(directory: File, vararg args: String): Result {
        val process = ProcessBuilder(listOf("git", "-C", directory.absolutePath) + args).start()
        val error = StringBuilder()
        val drain = Thread {
            process.errorStream.bufferedReader().use { error.append(it.readText()) }
        }
        drain.start()
        val output = process.inputStream.bufferedReader().readText()
        drain.join()
        return Result(process.waitFor(), output, error.toString())
    }

    fun require(directory: File, vararg args: String): String {
        val result = run(directory, *args)
        if (result.code != 0) {
            throw GradleException(result.error.trim().ifEmpty { result.output.trim() }.ifEmpty { "git ${args.joinToString(" ")} failed." })
        }
        return result.output
    }

    data class Result(val code: Int, val output: String, val error: String)
}

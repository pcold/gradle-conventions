package conventions

import org.gradle.api.GradleException
import java.io.File

internal object Git {
    fun run(directory: File, vararg args: String): Result {
        val process = ProcessBuilder(listOf("git", "-C", directory.absolutePath) + args).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        return Result(process.waitFor(), output)
    }

    fun require(directory: File, vararg args: String): String {
        val result = run(directory, *args)
        if (result.code != 0) {
            throw GradleException(result.output.trim().ifEmpty { "git ${args.joinToString(" ")} failed." })
        }
        return result.output
    }

    data class Result(val code: Int, val output: String)
}

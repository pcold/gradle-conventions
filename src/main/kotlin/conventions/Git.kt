package conventions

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

    fun repositoryRoot(directory: File, check: String): File {
        val top = run(directory, "rev-parse", "--show-toplevel")
        if (top.code != 0 || top.output.isBlank()) {
            throw GradleException("$check requires a git repository.")
        }
        return File(top.output.trim())
    }

    fun mergeBase(root: File, ref: String, check: String): String {
        if (run(root, "rev-parse", "--verify", "--quiet", ref).code != 0) {
            throw GradleException("$check cannot resolve base ref '$ref'. Fetch the default branch; a shallow clone may omit it.")
        }
        val mergeBase = run(root, "merge-base", "HEAD", ref)
        if (mergeBase.code != 0 || mergeBase.output.isBlank()) {
            throw GradleException("$check cannot find the merge base with '$ref'. Fetch the default branch; a shallow clone may omit it.")
        }
        return mergeBase.output.trim()
    }

    data class Result(val code: Int, val output: String, val error: String)
}

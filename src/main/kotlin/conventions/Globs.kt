package conventions

import java.nio.file.FileSystems
import java.nio.file.Path

internal object Globs {
    fun matchesAny(path: String, globs: List<String>): Boolean {
        val candidate = Path.of(path)
        return globs.any { glob ->
            matches(candidate, glob) || (glob.startsWith("**/") && matches(candidate, glob.removePrefix("**/")))
        }
    }

    private fun matches(path: Path, glob: String): Boolean =
        FileSystems.getDefault().getPathMatcher("glob:$glob").matches(path)
}

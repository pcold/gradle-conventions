package conventions

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories

class ProducerCheckout(private val tempDir: Path) {
    fun tagged(tag: String): Path {
        val producer = tempDir.resolve("producer")
        copyProducer(Path.of(System.getProperty("user.dir")), producer)
        commitAndTag(producer, tag)
        return producer
    }

    fun commitAndTag(repository: Path, tag: String) {
        git(repository, "init")
        git(repository, "config", "user.name", "dev")
        git(repository, "config", "user.email", "dev@example.com")
        git(repository, "add", "-A")
        git(repository, "commit", "-m", "producer")
        git(repository, "tag", tag)
    }

    fun clone(producer: Path, tag: String, checkout: Path): Path {
        checkout.parent.createDirectories()
        git(tempDir, "clone", "--branch", tag, producer.toUri().toString(), checkout.toString())
        return checkout
    }

    fun git(dir: Path, vararg args: String) {
        val emptyConfig = tempDir.resolve("empty-gitconfig")
        if (!Files.exists(emptyConfig)) {
            Files.createFile(emptyConfig)
        }
        val process = ProcessBuilder(
            listOf("git", "-c", "commit.gpgsign=false", "-c", "tag.gpgSign=false", "-c", "maintenance.auto=false") + args,
        )
            .directory(dir.toFile())
            .apply {
                environment()["GIT_CONFIG_GLOBAL"] = emptyConfig.toAbsolutePath().toString()
                environment()["GIT_CONFIG_NOSYSTEM"] = "1"
            }
            .inheritIO()
            .start()
        check(process.waitFor() == 0)
    }

    private fun copyProducer(from: Path, to: Path) {
        Files.walk(from).use { paths ->
            paths.forEach { path ->
                val relative = from.relativize(path)
                val first = relative.firstOrNull()?.toString().orEmpty()
                if (first == ".git" || first == ".gradle" || first == ".kotlin" || first == "build") {
                    return@forEach
                }
                val target = to.resolve(relative)
                if (Files.isDirectory(path)) {
                    target.createDirectories()
                } else {
                    target.parent.createDirectories()
                    Files.copy(path, target)
                }
            }
        }
    }
}

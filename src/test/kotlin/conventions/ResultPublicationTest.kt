package conventions

import conventions.harness.ConsumerBuild
import conventions.harness.WarmTestKit
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

@ExtendWith(WarmTestKit::class)
class ResultPublicationTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun aBuildWithoutTheConventionUsesThePublishedLibrary() {
        val repository = tempDir.resolve("repository")
        val producer = ProducerCheckout(tempDir).tagged("0.1.0")
        ConsumerBuild(producer, buildCache = true).succeedsOnce("publishToMavenLocal", "-Dmaven.repo.local=$repository")

        val consumer = tempDir.resolve("consumer")
        consumer.resolve("src/main/java/sample").createDirectories().resolve("Main.java").writeText(
            """
            package sample;
            import dev.pmcb.result.Result;
            public class Main {
                public static void main(String[] args) {
                    System.out.println(new Result.Ok<>(1) + " " + new Result.Ok<>(1).equals(new Result.Ok<>(1)));
                }
            }
            """.trimIndent() + "\n",
        )
        consumer.resolve("settings.gradle.kts").writeText("rootProject.name = \"consumer\"\n")
        consumer.resolve("build.gradle.kts").writeText(
            """
            plugins { application }
            repositories {
                maven(uri("${repository.toUri()}"))
                mavenCentral()
            }
            dependencies { implementation("dev.pmcb:result:0.1.0") }
            application { mainClass = "sample.Main" }
            """.trimIndent() + "\n",
        )
        val output = ConsumerBuild(consumer).succeedsOnce("run").output
        assertTrue("Ok(value=1) true" in output, output)
    }
}

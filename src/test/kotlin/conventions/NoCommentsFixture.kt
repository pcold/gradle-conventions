package conventions

import conventions.harness.Consumer
import conventions.harness.PluginUnderTest
import conventions.harness.WarmTestKit
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

@ExtendWith(WarmTestKit::class)
abstract class NoCommentsFixture {
    @TempDir
    lateinit var tempDir: Path

    protected fun consumer() = Consumer(
        tempDir.resolve("consumer"),
        PluginUnderTest("conventions.no-comments"),
    )
}

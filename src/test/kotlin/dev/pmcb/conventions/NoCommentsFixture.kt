package dev.pmcb.conventions

import dev.pmcb.conventions.harness.Consumer
import dev.pmcb.conventions.harness.PluginUnderTest
import dev.pmcb.conventions.harness.WarmTestKit
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

@ExtendWith(WarmTestKit::class)
abstract class NoCommentsFixture {
    @TempDir
    lateinit var tempDir: Path

    protected fun consumer() = Consumer(
        tempDir.resolve("consumer"),
        PluginUnderTest("dev.pmcb.conventions.no-comments"),
    )
}

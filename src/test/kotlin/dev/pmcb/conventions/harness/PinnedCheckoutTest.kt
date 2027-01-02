package dev.pmcb.conventions.harness

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor

class PinnedCheckoutTest {
    @Test
    fun threadsNeverShareTheCheckoutThatNestedBuildsWriteTo() {
        val other = CompletableFuture.supplyAsync<Path>({ PinnedCheckout.path }, Executor { Thread(it).start() }).get()
        assertNotEquals(PinnedCheckout.path, other)
        assertEquals(PinnedCheckout.path, PinnedCheckout.path)
    }
}

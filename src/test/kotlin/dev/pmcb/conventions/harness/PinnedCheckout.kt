package dev.pmcb.conventions.harness

import dev.pmcb.conventions.ProducerCheckout
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger

object PinnedCheckout {
    const val VERSION = "0.1.0"

    private val next = AtomicInteger()
    private val root by lazy {
        Files.createTempDirectory("pinned").also { Runtime.getRuntime().addShutdownHook(Thread { it.toFile().deleteRecursively() }) }
    }
    private val producers by lazy { ProducerCheckout(root) }
    val producer: Path by lazy { producers.tagged(VERSION) }
    private val checkout = ThreadLocal.withInitial {
        producers.clone(producer, VERSION, root.resolve("${next.getAndIncrement()}/gradle-conventions"))
    }

    val path: Path get() = checkout.get()
}

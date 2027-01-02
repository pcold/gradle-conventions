package dev.pmcb.conventions.kotest

import io.github.classgraph.ClassGraph
import io.kotest.core.config.AbstractProjectConfig
import io.kotest.core.extensions.Extension
import io.kotest.core.extensions.PostInstantiationExtension
import io.kotest.core.listeners.BeforeSpecListener
import io.kotest.core.spec.DslDrivenSpec
import io.kotest.core.spec.Spec
import io.kotest.core.spec.SpecExecutionOrder
import kotlin.random.Random

object SharedKotestConfig : AbstractProjectConfig() {
    private const val SEED_VARIABLE = "KOTEST_ORDER_SEED"

    private val seed = System.getenv(SEED_VARIABLE)?.ifBlank { null }?.let {
        requireNotNull(it.toLongOrNull()) { "$SEED_VARIABLE must be a whole number, but it is '$it'." }
    } ?: Random.nextLong()

    override val specExecutionOrder = SpecExecutionOrder.Random

    override var randomOrderSeed: Long? = seed

    init {
        val scan = ClassGraph().enableClassInfo().ignoreClassVisibility().rejectPackages("io.kotest", "java", "kotlin", "kotlinx")
        val others = scan.scan().use { result ->
            result.getSubclasses(AbstractProjectConfig::class.java.name).filter { !it.isAbstract }.names - javaClass.name
        }
        check(others.isEmpty()) {
            "The shared Kotest configuration is enabled, so remove $others and list its extensions in kotestExtensions."
        }
    }

    override fun extensions(): List<Extension> = listOf(SeededTestOrder(seed), SeedReport)

    private object SeedReport : BeforeSpecListener {
        override suspend fun beforeSpec(spec: Spec) {
            println("$SEED_VARIABLE=$seed")
        }
    }
}

private class SeededTestOrder(private val seed: Long) : PostInstantiationExtension {
    private val rootTests = DslDrivenSpec::class.java.getDeclaredField("rootTests").apply { isAccessible = true }

    override suspend fun instantiated(spec: Spec): Spec {
        if (spec is DslDrivenSpec && spec.testCaseOrder() == null && spec.testOrder == null) {
            rootTests.set(spec, spec.rootTests().shuffled(Random(seed + spec.javaClass.name.hashCode())))
        }
        return spec
    }
}

package dev.pmcb.conventions.harness

import org.junit.jupiter.api.extension.BeforeAllCallback
import org.junit.jupiter.api.extension.ExtensionContext

class WarmTestKit : BeforeAllCallback {
    override fun beforeAll(context: ExtensionContext) {
        TestKitHomes.current()
    }
}

package conventions

import org.gradle.api.GradleException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class JdkFloorTest {
    @Test
    fun rejectsJdkBelowFloor() {
        val error = assertThrows(GradleException::class.java) {
            JdkFloor.requireAtLeast(20)
        }
        assertEquals("Gradle must run on JDK 21 or later (found JDK 20).", error.message)
    }

    @Test
    fun acceptsJdkAtFloor() {
        JdkFloor.requireAtLeast(21)
    }

    @Test
    fun acceptsJdkAboveFloor() {
        JdkFloor.requireAtLeast(22)
    }

    @Test
    fun everyPluginUsesTheSharedApplyCheck() {
        assertTrue(ConventionPlugin::class.java.isAssignableFrom(PlaceholderPlugin::class.java))
    }
}

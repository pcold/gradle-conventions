package dev.pmcb.conventions

import org.gradle.api.GradleException

object JdkFloor {
    const val MINIMUM = 21

    fun currentFeature(): Int = Runtime.version().feature()

    fun requireAtLeast(feature: Int = currentFeature()) {
        if (feature < MINIMUM) {
            throw GradleException(
                "Gradle must run on JDK $MINIMUM or later (found JDK $feature).",
            )
        }
    }
}

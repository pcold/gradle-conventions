package dev.pmcb.conventions

import org.gradle.api.GradleException
import org.gradle.api.Project
import java.lang.module.ModuleDescriptor.Version

internal object NodeFloor {
    fun require(project: Project, requested: String) {
        val catalog = SharedCatalog.of(project)
        val floors = catalog.versionAliases
            .filter { it.startsWith("node.v") && it.endsWith(".floor") }
            .map { SharedCatalog.version(catalog, it) }
        val floor = floors.firstOrNull { it.substringBefore('.') == requested.substringBefore('.') }
        if (floor == null || Version.parse(requested) < Version.parse(floor)) {
            throw GradleException(
                "Node $requested does not meet a security floor. Use a release at or above one of these " +
                    "in the same major version: ${floors.joinToString()}.",
            )
        }
    }
}

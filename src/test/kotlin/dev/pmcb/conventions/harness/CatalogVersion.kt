package dev.pmcb.conventions.harness

import java.nio.file.Path
import kotlin.io.path.readText

fun catalogVersion(alias: String): String {
    val catalog = Path.of("gradle/conventions.versions.toml").readText()
    return Regex("""(?m)^$alias = "([^"]+)"$""").find(catalog)!!.groupValues[1]
}

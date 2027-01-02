package dev.pmcb.conventions

import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.google.gson.stream.MalformedJsonException
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.File
import java.io.IOException

@DisableCachingByDefault(because = "Reading one file is cheaper than a cache lookup.")
abstract class CheckClaudeSetupTask : DefaultTask() {
    @get:Input
    abstract val requiredPlugins: ListProperty<String>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val settingsFile: RegularFileProperty

    @TaskAction
    fun check() {
        val file = settingsFile.get().asFile
        val settings = if (file.isFile) parse(file) else JsonObject()
        val source = settings.child("extraKnownMarketplaces").child(MARKETPLACE).child("source")
        val declared = source?.get("source") == JsonPrimitive("github") && source.get("repo") == JsonPrimitive(REPOSITORY)
        val enabled = settings.child("enabledPlugins")
        val missing = listOfNotNull(MARKETPLACE_ENTRY.takeUnless { declared }) +
            requiredPlugins.get().filterNot { enabled?.get(it) == JsonPrimitive(true) }
                .map { "\"enabledPlugins\": { \"$it\": true }" }
        if (missing.isNotEmpty()) {
            val problem = if (file.isFile) "$file is incomplete." else "$file does not exist."
            throw GradleException("$problem Add these keys to it:\n" + missing.joinToString("\n") { "  $it" })
        }
    }

    private fun parse(file: File): JsonObject {
        val text = file.readText()
        val root = try {
            JsonReader(text.reader()).use { reader ->
                reader.strictness = Strictness.STRICT
                JsonParser.parseReader(reader).also {
                    if (reader.peek() != JsonToken.END_DOCUMENT) throw MalformedJsonException("Unexpected trailing content")
                }
            }
        } catch (exception: JsonParseException) {
            throw GradleException("$file is not valid JSON: ${exception.message}", exception)
        } catch (exception: IOException) {
            throw GradleException("$file is not valid JSON: ${exception.message}", exception)
        }
        return root as? JsonObject ?: throw GradleException("$file must contain a JSON object.")
    }

    private fun JsonObject?.child(name: String): JsonObject? = this?.get(name) as? JsonObject

    companion object {
        const val MARKETPLACE = "cursor-plugins"
        private const val REPOSITORY = "cursor/plugins"
        private const val MARKETPLACE_ENTRY = "\"extraKnownMarketplaces\": { \"$MARKETPLACE\": " +
            "{ \"source\": { \"source\": \"github\", \"repo\": \"$REPOSITORY\" } } }"
    }
}

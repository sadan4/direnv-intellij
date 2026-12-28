package io.github.sadan4.direnv

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import java.io.ByteArrayInputStream
import java.util.Base64
import java.util.zip.InflaterInputStream

/**
 * The difference direnv wants to apply to an environment: a value sets a variable, `null` unsets it.
 */
data class EnvironmentChanges(val variables: Map<String, String?>) {
    /** The variables the user cares about, without direnv's own `DIRENV_*` bookkeeping. */
    val visible: Map<String, String?> get() = variables.filterKeys { !isInternal(it) }

    fun applyTo(environment: MutableMap<String, String>) {
        for ((name, value) in variables) {
            if (value == null) environment.remove(name) else environment[name] = value
        }
    }

    fun summarize(base: Map<String, String>): ChangeSummary {
        val (removed, set) = visible.entries.partition { it.value == null }
        val (changed, added) = set.partition { it.key in base }
        return ChangeSummary(added.size, changed.size, removed.size)
    }

    companion object {
        val EMPTY = EnvironmentChanges(emptyMap())

        fun isInternal(name: String): Boolean = name.startsWith("DIRENV_")
    }
}

data class ChangeSummary(val added: Int, val changed: Int, val removed: Int)

/** The outcome of `direnv export json`. */
sealed interface ExportResult {
    /** Files that should trigger a reload when they change. */
    val watchedPaths: List<String>

    data class Loaded(
        val changes: EnvironmentChanges,
        override val watchedPaths: List<String>,
    ) : ExportResult

    /** [requiredFiles] are files the .envrc wants approved along with itself, through `require_allowed`. */
    data class Blocked(
        val path: String,
        val requiredFiles: List<String>,
        override val watchedPaths: List<String>,
    ) : ExportResult

    data class Failed(
        val message: String,
        override val watchedPaths: List<String>,
    ) : ExportResult
}

/** Parses the output of the direnv executable. */
object DirenvOutput {
    const val WATCHES = "DIRENV_WATCHES"
    const val REQUIRED = "DIRENV_REQUIRED"
    const val FILE = "DIRENV_FILE"

    private val ansiEscape = Regex("\u001B\\[[0-9;]*m")
    private val blocked = Regex("direnv: error (?<path>.+) is blocked\\.")
    private val error = Regex("^direnv: error (?<message>.+)$", RegexOption.MULTILINE)

    /**
     * @param base the environment direnv ran in. When it was already loaded there, direnv prints nothing
     * and the list of watched files is only found in that environment.
     */
    fun parseExport(exitCode: Int, stdout: String, stderr: String, base: Map<String, String>): ExportResult {
        val messages = stripAnsi(stderr)
        val variables = try {
            parseVariables(stdout)
        } catch (_: RuntimeException) {
            return ExportResult.Failed("Unexpected output from direnv", emptyList())
        }
        val watched = decodeWatches(variables[WATCHES] ?: base[WATCHES])

        blocked.find(messages)?.let {
            return ExportResult.Blocked(it.groups["path"]!!.value, emptyList(), watched)
        }
        if (exitCode != 0) {
            val message = error.findAll(messages).lastOrNull()?.groups?.get("message")?.value
                ?: messages.trim().ifEmpty { "direnv exited with code $exitCode" }
            return ExportResult.Failed(message, watched)
        }
        val required = variables[REQUIRED]
        val file = variables[FILE]
        if (!required.isNullOrEmpty() && file != null) {
            return ExportResult.Blocked(file, required.split(':'), watched)
        }
        return ExportResult.Loaded(EnvironmentChanges(variables), watched)
    }

    fun parseStatus(stdout: String): DirenvStatus {
        val found = JsonParser.parseString(stdout).asJsonObject
            .getAsJsonObject("state")
            ?.get("foundRC")
            ?.takeIf(JsonElement::isJsonObject)
            ?.asJsonObject
            ?: return DirenvStatus(null, false)
        // 0: allowed, 1: not allowed yet, 2: denied
        return DirenvStatus(found["path"].asString, found["allowed"].asString == "2")
    }

    fun stripAnsi(text: String): String = ansiEscape.replace(text, "")

    /** Decodes direnv's "gzenv" format: URL-safe base64 around zlib-compressed JSON. */
    fun decodeWatches(encoded: String?): List<String> {
        if (encoded.isNullOrEmpty()) return emptyList()
        return try {
            val compressed = Base64.getUrlDecoder().decode(encoded)
            val json = InflaterInputStream(ByteArrayInputStream(compressed)).use { it.readAllBytes().decodeToString() }
            JsonParser.parseString(json).asJsonArray.mapNotNull { watch ->
                // the key was capitalized in old versions of direnv
                watch.asJsonObject.let { it["path"] ?: it["Path"] }?.asString?.takeIf(String::isNotEmpty)
            }
        } catch (_: Exception) {
            // an internal format of direnv: do without watching rather than fail to load
            emptyList()
        }
    }

    private fun parseVariables(stdout: String): Map<String, String?> {
        if (stdout.isBlank()) return emptyMap()
        return JsonParser.parseString(stdout).asJsonObject.entrySet()
            .associate { (name, value) -> name to if (value.isJsonNull) null else value.asString }
    }
}

/** The .envrc that applies to a directory, from `direnv status --json`. */
data class DirenvStatus(val path: String?, val denied: Boolean)

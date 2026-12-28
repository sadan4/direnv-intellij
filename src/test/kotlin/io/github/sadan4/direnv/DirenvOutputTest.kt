package io.github.sadan4.direnv

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.DeflaterOutputStream

class DirenvOutputTest {
    private val watches = encode("""[{"path":"/p/.envrc","modtime":1,"exists":true},{"Path":"/p/old"}]""")

    @Test
    fun `loads set and unset variables`() {
        val result = parse(0, """{"FOO":"1","BAR":null,"DIRENV_WATCHES":"$watches"}""")
        result as ExportResult.Loaded
        assertEquals(mapOf("FOO" to "1", "BAR" to null), result.changes.visible)
        assertEquals(listOf("/p/.envrc", "/p/old"), result.watchedPaths)
    }

    @Test
    fun `treats no output as no changes`() {
        assertEquals(ExportResult.Loaded(EnvironmentChanges.EMPTY, emptyList()), parse(0, ""))
    }

    @Test
    fun `finds watched files in an environment that was already loaded`() {
        val result = parse(0, "", base = mapOf("DIRENV_WATCHES" to watches))
        assertEquals(listOf("/p/.envrc", "/p/old"), result.watchedPaths)
    }

    @Test
    fun `recognizes a blocked file in colored output`() {
        val stderr = "\u001B[31mdirenv: error /a b/.envrc is blocked. Run `direnv allow` to approve its content\u001B[0m\n"
        val result = parse(1, """{"DIRENV_WATCHES":"$watches"}""", stderr)
        assertEquals(ExportResult.Blocked("/a b/.envrc", emptyList(), listOf("/p/.envrc", "/p/old")), result)
    }

    @Test
    fun `treats files that still need approval as blocked`() {
        val result = parse(0, """{"A":"1","DIRENV_FILE":"/p/.envrc","DIRENV_REQUIRED":"x.toml:x.lock"}""")
        assertEquals(ExportResult.Blocked("/p/.envrc", listOf("x.toml", "x.lock"), emptyList()), result)
    }

    @Test
    fun `keeps watching after a failure`() {
        val result = parse(1, """{"DIRENV_WATCHES":"$watches"}""", "direnv: loading\ndirenv: error exit status 3\n")
        assertEquals(ExportResult.Failed("exit status 3", listOf("/p/.envrc", "/p/old")), result)
    }

    @Test
    fun `reports unexpected output as a failure`() {
        assertEquals(ExportResult.Failed("Unexpected output from direnv", emptyList()), parse(0, "not json"))
    }

    @Test
    fun `ignores watches it can't decode`() {
        assertEquals(emptyList<String>(), DirenvOutput.decodeWatches("AAAA"))
        assertEquals(emptyList<String>(), DirenvOutput.decodeWatches("%"))
    }

    @Test
    fun `summarizes changes without internal variables`() {
        val changes = EnvironmentChanges(mapOf("NEW" to "1", "PATH" to "/x", "GONE" to null, "DIRENV_DIR" to "-/p"))
        assertEquals(ChangeSummary(1, 1, 1), changes.summarize(mapOf("PATH" to "/bin", "GONE" to "1")))
    }

    private fun parse(exitCode: Int, stdout: String, stderr: String = "", base: Map<String, String> = emptyMap()) =
        DirenvOutput.parseExport(exitCode, stdout, stderr, base)

    private fun encode(json: String): String {
        val bytes = ByteArrayOutputStream()
        DeflaterOutputStream(bytes).use { it.write(json.toByteArray()) }
        return Base64.getUrlEncoder().encodeToString(bytes.toByteArray())
    }
}

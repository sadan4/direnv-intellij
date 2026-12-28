package zip.sadan.direnv.integration

import org.junit.Assert.assertEquals
import org.junit.Test
import zip.sadan.direnv.EnvironmentChanges
import java.io.File

class ProcessEnvironmentTest {
    private val parent = mapOf("PATH" to "/bin", "GONE" to "1")

    @Test
    fun `variables of the process win`() {
        val merged = EnvironmentChanges(mapOf("A" to "direnv", "B" to "direnv"))
            .merge(ProcessEnvironment(mapOf("A" to "user"), true), parent)
        assertEquals(ProcessEnvironment(mapOf("A" to "user", "B" to "direnv"), true), merged)
    }

    @Test
    fun `unsetting a variable replaces the parent environment`() {
        val merged = EnvironmentChanges(mapOf("A" to "1", "GONE" to null))
            .merge(ProcessEnvironment(emptyMap(), true), parent)
        assertEquals(ProcessEnvironment(mapOf("PATH" to "/bin", "A" to "1"), false), merged)
    }

    @Test
    fun `does not add the parent environment to a process that opted out of it`() {
        val merged = EnvironmentChanges(mapOf("A" to "1", "GONE" to null))
            .merge(ProcessEnvironment(emptyMap(), false), parent)
        assertEquals(ProcessEnvironment(mapOf("A" to "1"), false), merged)
    }

    @Test
    fun `keeps what the IDE added to a path`() {
        assertEquals(paths("venv", "new", "a", "b"), replaceInheritedPath(paths("venv", "a", "b"), paths("a", "b"), paths("new", "a", "b")))
        assertEquals(paths("new", "a", "tools"), replaceInheritedPath(paths("a", "tools"), "a", paths("new", "a")))
        assertEquals(paths("src", "new"), replaceInheritedPath("src", null, "new"))
        assertEquals("src", replaceInheritedPath(paths("src", "a"), "a", null))
    }

    @Test
    fun `replaces the inherited PATH behind the toolchain`() {
        fun path(current: String?, direnv: String?) = EnvironmentChanges(mapOf("PATH" to direnv))
            .applyToPath(if (current == null) emptyMap() else mapOf("PATH" to current), parent)["PATH"]
        assertEquals(paths("toolchain", "new", "/bin"), path(paths("toolchain", "/bin"), paths("new", "/bin")))
        assertEquals("/configured", path("/configured", paths("new", "/bin")))
        assertEquals("/bin", path("/bin", null))
        assertEquals(null, path(null, "new"))
    }

    private fun paths(vararg entries: String) = entries.joinToString(File.pathSeparator)
}

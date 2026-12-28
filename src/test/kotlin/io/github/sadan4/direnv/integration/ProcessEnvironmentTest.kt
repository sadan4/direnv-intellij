package io.github.sadan4.direnv.integration

import io.github.sadan4.direnv.EnvironmentChanges
import org.junit.Assert.assertEquals
import org.junit.Test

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
}

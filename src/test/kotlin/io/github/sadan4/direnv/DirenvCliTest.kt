package io.github.sadan4.direnv

import com.intellij.util.EnvironmentUtil
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

class DirenvCliTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private lateinit var directory: Path
    private lateinit var envrc: Path
    private lateinit var cli: DirenvCli

    @Before
    fun setUp() {
        TestDirenv.assumeInstalled()
        val root = temporary.root.toPath().toRealPath()
        directory = root.resolve("project").createDirectories()
        envrc = directory.resolve(".envrc")
        val base = EnvironmentUtil.getEnvironmentMap().filterKeys { !EnvironmentChanges.isInternal(it) }
        cli = DirenvCli("direnv", TestDirenv.isolatedEnvironment(root), base + ("PREDEFINED" to "1"))
    }

    @Test
    fun `asks before loading and loads once allowed`() = runBlocking {
        envrc.writeText("export VARIABLE=value\nunset PREDEFINED\nsource_env_if_exists .envrc.local\n")
        assertEquals(envrc.toString(), (cli.export(directory) as ExportResult.Blocked).path)

        cli.allow(envrc)
        val loaded = cli.export(directory) as ExportResult.Loaded
        assertEquals(mapOf("VARIABLE" to "value", "PREDEFINED" to null), loaded.changes.visible)
        assertTrue(directory.resolve(".envrc.local").toString() in loaded.watchedPaths)
    }

    @Test
    fun `blocks again after the file changes`() = runBlocking {
        envrc.writeText("export VARIABLE=value\n")
        cli.allow(envrc)
        envrc.writeText("export VARIABLE=other\n")
        assertTrue(cli.export(directory) is ExportResult.Blocked)
    }

    @Test
    fun `finds the file in a parent directory without allowing it`() = runBlocking {
        envrc.writeText("export VARIABLE=value\n")
        val child = directory.resolve("child").createDirectories()
        assertEquals(DirenvStatus(envrc.toString(), false), cli.status(child))
        assertTrue(cli.export(child) is ExportResult.Blocked)
    }

    @Test
    fun `reports a denied file`() = runBlocking {
        envrc.writeText("export VARIABLE=value\n")
        cli.deny(envrc)
        assertTrue(cli.status(directory).denied)
        assertTrue((cli.export(directory) as ExportResult.Loaded).changes.visible.isEmpty())
    }

    @Test
    fun `reports that there is no file`() = runBlocking {
        assertEquals(DirenvStatus(null, false), cli.status(directory))
        assertEquals(EnvironmentChanges.EMPTY, (cli.export(directory) as ExportResult.Loaded).changes)
    }

    @Test
    fun `approves required files only when asked`() = runBlocking {
        directory.resolve("lock").writeText("1")
        envrc.writeText("require_allowed lock\nexport VARIABLE=value\n")
        cli.allow(envrc)
        val blocked = cli.export(directory) as ExportResult.Blocked
        assertEquals(listOf("lock"), blocked.requiredFiles)

        cli.allow(envrc, blocked.requiredFiles)
        assertEquals("value", (cli.export(directory) as ExportResult.Loaded).changes.variables["VARIABLE"])
    }

    @Test
    fun `reports a failing file`() = runBlocking {
        envrc.writeText("exit 3\n")
        cli.allow(envrc)
        val failed = cli.export(directory) as ExportResult.Failed
        assertFalse(failed.message.isEmpty())
        assertTrue(envrc.toString() in failed.watchedPaths)
    }

    @Test
    fun `reports a missing executable`() {
        for (missing in listOf("/missing/direnv", "missing-direnv")) {
            assertThrows(DirenvNotFoundException::class.java) {
                runBlocking { DirenvCli(missing).status(directory) }
            }
        }
    }
}

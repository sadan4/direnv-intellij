package zip.sadan.direnv

import com.intellij.execution.application.ApplicationConfiguration
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.configurations.GeneralCommandLine.ParentEnvironmentType
import com.intellij.execution.configurations.JavaParameters
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.openapi.util.io.FileUtil
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.platform.eel.provider.LocalEelDescriptor
import com.intellij.testFramework.HeavyPlatformTestCase
import com.intellij.testFramework.PlatformTestUtil
import zip.sadan.direnv.integration.DirenvRunConfigurationExtension
import zip.sadan.direnv.integration.DirenvTerminalCustomizer
import zip.sadan.direnv.integration.DirenvToolsCustomizer
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

class DirenvServiceTest : HeavyPlatformTestCase() {
    private val service get() = DirenvService.getInstance(project)
    private val root get() = Path.of(project.basePath!!)
    private val envrc get() = root.resolve(".envrc")

    override fun setUp() {
        super.setUp()
        TestDirenv.assumeInstalled()
        root.createDirectories()
        val data = FileUtil.createTempDirectory("direnv", null).toPath().toRealPath()
        DirenvSettings.getInstance().state.extraEnvironment = TestDirenv.isolatedEnvironment(data).toMutableMap()
    }

    override fun tearDown() {
        try {
            DirenvSettings.getInstance().loadState(DirenvSettings.Options())
        } catch (e: Throwable) {
            addSuppressedException(e)
        } finally {
            super.tearDown()
        }
    }

    fun `test loads only after the user allows it`() {
        envrc.writeText("export VARIABLE=value\n")
        service.reload()
        val blocked = await<DirenvState.Blocked>()
        assertEquals(envrc, blocked.path)
        assertEquals(EnvironmentChanges.EMPTY, service.changes)

        service.allow(envrc)
        assertEquals(1, await<DirenvState.Loaded>().summary.added)
        assertEquals("value", terminalEnvironment()["VARIABLE"])
    }

    fun `test blocking removes the environment`() {
        load("export VARIABLE=value\n")
        service.deny(envrc)
        assertTrue(await<DirenvState.Blocked>().denied)
        assertNull(terminalEnvironment()["VARIABLE"])
    }

    fun `test empties unset variables in the terminal`() {
        load("export VARIABLE=value\nunset HOME\n")
        assertEquals("", terminalEnvironment()["HOME"])
    }

    fun `test passes the environment to Java run configurations`() {
        load("export VARIABLE=value\nexport OTHER=direnv\nunset HOME\n")
        val parameters = JavaParameters().apply { env = mapOf("OTHER" to "configured") }
        val configuration = ApplicationConfiguration("test", project)
        val extension = DirenvRunConfigurationExtension()
        assertTrue(extension.isApplicableFor(configuration))
        extension.updateJavaParameters(configuration, parameters, null)

        val environment = parameters.toCommandLineEnvironment()
        assertEquals("value", environment["VARIABLE"])
        assertEquals("configured", environment["OTHER"])
        assertFalse("HOME" in environment)
        assertTrue("PATH" in environment)
    }

    fun `test leaves run configurations on other machines alone`() {
        val configuration = ApplicationConfiguration("test", project).apply { defaultTargetName = "docker" }
        assertFalse(DirenvRunConfigurationExtension().isApplicableFor(configuration))
    }

    fun `test passes the environment to external tools`() {
        load("export VARIABLE=value\nunset HOME\n")
        val commandLine = DirenvToolsCustomizer()
            .customizeCommandLine(SimpleDataContext.getProjectContext(project), GeneralCommandLine("env"))
        assertEquals("value", commandLine.effectiveEnvironment["VARIABLE"])
        assertFalse("HOME" in commandLine.effectiveEnvironment)
        assertTrue("PATH" in commandLine.effectiveEnvironment)
    }

    fun `test reloads when a watched file appears`() {
        load("export VARIABLE=value\nsource_env_if_exists .envrc.local\n")
        val local = root.resolve(".envrc.local")
        local.writeText("export VARIABLE=local\n")
        VfsUtil.findFile(local, true)
        waitFor { service.changes.variables["VARIABLE"] == "local" }
    }

    fun `test a changed file is blocked and its environment dropped`() {
        load("export VARIABLE=value\n")
        envrc.writeText("export VARIABLE=changed\n")
        VfsUtil.findFile(envrc, true)!!.refresh(false, false)
        await<DirenvState.Blocked>()
        assertEquals(EnvironmentChanges.EMPTY, service.changes)
    }

    fun `test does not reload when watching is off`() {
        load("export VARIABLE=value\n")
        DirenvSettings.getInstance().state.watchForChanges = false
        envrc.writeText("export VARIABLE=changed\n")
        VfsUtil.findFile(envrc, true)!!.refresh(false, false)
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
        Thread.sleep(1000)
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
        assertTrue(service.status.value is DirenvState.Loaded)
    }

    fun `test loads a picked file until reset`() {
        val other = Files.createDirectories(root.resolve("other")).resolve(".envrc")
        other.writeText("export VARIABLE=other\n")
        service.loadFrom(other)
        await<DirenvState.Blocked>()
        service.allow(other)
        assertEquals(other.parent, await<DirenvState.Loaded>().directory)

        service.reset()
        await<DirenvState.Empty>()
        assertEquals(EnvironmentChanges.EMPTY, service.changes)
    }

    fun `test reports a missing executable`() {
        DirenvSettings.getInstance().state.executable = "/missing/direnv"
        service.reload()
        // the load from opening the project can fail too, because the project directory didn't exist yet
        waitFor { (service.status.value as? DirenvState.Failed)?.message.orEmpty().contains("/missing/direnv") }
    }

    private fun load(text: String) {
        envrc.writeText(text)
        service.allow(envrc)
        await<DirenvState.Loaded>()
    }

    private fun terminalEnvironment(): Map<String, String> {
        val environment = hashMapOf("HOME" to "/home/user")
        DirenvTerminalCustomizer().customizeCommandAndEnvironment(
            project, root.toString(), listOf("bash"), environment, LocalEelDescriptor,
        )
        return environment
    }

    private fun JavaParameters.toCommandLineEnvironment(): Map<String, String> = GeneralCommandLine("java")
        .withEnvironment(env)
        .withParentEnvironmentType(if (isPassParentEnvs) ParentEnvironmentType.CONSOLE else ParentEnvironmentType.NONE)
        .effectiveEnvironment

    private inline fun <reified T : DirenvState> await(): T {
        waitFor { service.status.value is T }
        return service.status.value as T
    }

    private fun waitFor(condition: () -> Boolean) =
        PlatformTestUtil.waitWithEventsDispatching({ "State is ${service.status.value}" }, condition, 20)
}

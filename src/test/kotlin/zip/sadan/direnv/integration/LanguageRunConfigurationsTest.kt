package zip.sadan.direnv.integration

import com.goide.execution.GoRunConfigurationBase
import com.goide.execution.GoRunningState
import com.goide.execution.application.GoApplicationRunConfigurationType
import com.goide.execution.extension.GoRunConfigurationExtensionsManager
import com.intellij.execution.configuration.EnvironmentVariablesData
import com.intellij.execution.configurations.ConfigurationTypeUtil.findConfigurationType
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.execution.configurations.PathEnvironmentVariableUtil
import com.intellij.execution.configurations.RunProfile
import com.intellij.execution.executors.DefaultRunExecutor
import com.intellij.execution.process.CapturingProcessRunner
import com.intellij.execution.process.ProcessHandler
import com.intellij.execution.runners.ExecutionEnvironment
import com.intellij.execution.runners.ExecutionEnvironmentBuilder
import com.intellij.execution.target.TargetProgressIndicator
import com.intellij.execution.target.TargetedCommandLineBuilder
import com.intellij.execution.target.local.LocalTargetEnvironmentRequest
import com.intellij.openapi.application.ApplicationManager
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.replaceService
import com.intellij.util.EnvironmentUtil
import com.jetbrains.nodejs.run.NodeJsRunConfiguration
import com.jetbrains.nodejs.run.NodeJsRunConfigurationType
import com.jetbrains.nodejs.run.NodeJsRunProfileState
import com.jetbrains.python.run.PythonCommandLineEnvironmentProvider
import com.jetbrains.python.run.PythonConfigurationType
import com.jetbrains.python.run.PythonRunConfiguration
import com.jetbrains.python.run.PythonScriptExecution
import com.jetbrains.python.run.target.HelpersAwareTargetEnvironmentRequest
import com.jetbrains.python.run.target.PythonCommandLineTargetEnvironmentProvider
import com.jetbrains.python.run.target.PythonHelpersMappings
import org.junit.Assume.assumeNotNull
import org.rust.cargo.project.model.CargoProjectsService
import org.rust.cargo.runconfig.ConfigurationExtensionContext
import org.rust.cargo.runconfig.RsRunConfigurationExtensionManager
import org.rust.cargo.runconfig.command.CargoCommandConfiguration
import org.rust.cargo.runconfig.command.CargoCommandConfigurationType
import zip.sadan.direnv.DirenvTestCase
import java.io.File
import java.lang.reflect.Proxy
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

/** Goes through the extension points of the language plugins, so this also covers the registration. */
class LanguageRunConfigurationsTest : DirenvTestCase() {
    fun `test passes the environment to Python`() {
        load(ENVRC)
        val environment = pythonEnvironment(mapOf("OTHER" to "configured"))
        assertEquals("value", environment["VARIABLE"])
        assertEquals("configured", environment["OTHER"])
        assertFalse("HOME" in environment)
        assertEquals("/direnv/bin", environment.path().first())
        assertEquals("1", environment["PYTHONUNBUFFERED"])
    }

    fun `test keeps the PYTHONPATH of a Python run configuration`() {
        load("export PYTHONPATH=/direnv/lib\n")
        assertEquals("/source/root${File.pathSeparator}/direnv/lib", pythonEnvironment(emptyMap())["PYTHONPATH"])
        val configured = pythonEnvironment(mapOf("PYTHONPATH" to "/configured"))
        assertEquals("/configured", configured["PYTHONPATH"])
    }

    fun `test passes the environment to the Python debugger`() {
        load("$ENVRC\nexport PYTHONPATH=/direnv/lib PYCHARM_HOSTED=direnv\n")
        val configuration = pythonConfiguration(mapOf("OTHER" to "configured"))
        // what the debugger collects before calling the extensions
        val commandLine = GeneralCommandLine().withEnvironment(EnvironmentUtil.getEnvironmentMap() + mapOf(
            "OTHER" to "configured",
            "PYCHARM_HOSTED" to "1",
            "PYTHONPATH" to "/source/root",
            "PATH" to "/venv/bin" + File.pathSeparator + EnvironmentUtil.getValue("PATH"),
        ))
        PythonCommandLineEnvironmentProvider.EP_NAME.extensionList.forEach {
            it.extendEnvironment(project, null, commandLine, configuration)
        }
        val environment = commandLine.environment
        assertEquals("value", environment["VARIABLE"])
        assertEquals("configured", environment["OTHER"])
        assertEquals("", environment["HOME"])
        assertEquals("1", environment["PYCHARM_HOSTED"])
        assertEquals("/source/root${File.pathSeparator}/direnv/lib", environment["PYTHONPATH"])
        assertEquals(listOf("/venv/bin", "/direnv/bin"), environment.path().take(2))
    }

    fun `test passes the environment to Node`() {
        val node = PathEnvironmentVariableUtil.findInPath("node")
        assumeNotNull(node)
        load(ENVRC)
        root.resolve("main.js").writeText(
            "for (const name of ['VARIABLE', 'OTHER', 'HOME', 'PATH']) console.log(name + '=' + process.env[name])\n",
        )
        val configuration = NodeJsRunConfigurationType().createTemplateConfiguration(project) as NodeJsRunConfiguration
        configuration.setNodeInterpreter(node!!.path)
        configuration.setWorkingDirectory(root.toString())
        configuration.mainScriptFilePath = root.resolve("main.js").toString()
        configuration.setEnvData(EnvironmentVariablesData.create(mapOf("OTHER" to "configured"), true))
        val state = NodeJsRunProfileState(environment(configuration), configuration)

        val handler = ApplicationManager.getApplication().executeOnPooledThread<ProcessHandler> {
            state.startProcess(null)
        }.let { PlatformTestUtil.waitForFuture(it, 20_000) }
        val output = CapturingProcessRunner(handler).runProcess(TimeUnit.SECONDS.toMillis(20).toInt()).stdoutLines
        assertContainsElements(output, "VARIABLE=value", "OTHER=configured", "HOME=undefined")
        assertTrue("$output", output.any { it.startsWith("PATH=") && "/direnv/bin" in it })
    }

    fun `test passes the environment to Go`() {
        load("$ENVRC\nexport GOPATH=/direnv/go GOROOT=/direnv/goroot\n")
        val configuration = GoApplicationRunConfigurationType.getInstance().factory
            .createTemplateConfiguration(project) as GoRunConfigurationBase<*>
        val environment = environment(configuration)
        val state = configuration.getState(environment.executor, environment) as GoRunningState<*>
        val manager = GoRunConfigurationExtensionsManager.getInstance()

        // what the Go plugin sets before and after calling the extensions
        val request = LocalTargetEnvironmentRequest()
        val builder = TargetedCommandLineBuilder(request)
        builder.setExePath("go")
        builder.addEnvironmentVariable("GOROOT", "/sdk")
        builder.addEnvironmentVariable("GOPATH", "/ide/go")
        builder.addEnvironmentVariable("PATH", EnvironmentUtil.getValue("PATH") + File.pathSeparator + "/ide/go/bin")
        val type = GoRunningState.CommandLineType.BUILD
        manager.patchCommandLine(configuration, null, builder, "Run", state, type)
        builder.addEnvironmentVariable("OTHER", "configured")

        val commandLine = GeneralCommandLine("go").withEnvironment(builder.build().environmentVariables)
        manager.patchCommandLine(configuration, null, commandLine, "Run", state, type)
        val result = commandLine.effectiveEnvironment
        assertEquals("value", result["VARIABLE"])
        assertEquals("configured", result["OTHER"])
        assertEquals("/direnv/go", result["GOPATH"])
        assertEquals("/sdk", result["GOROOT"])
        assertEquals("/direnv/bin", result.path().first())
        assertEquals("/ide/go/bin", result.path().last())
        assertFalse("HOME" in result)
    }

    fun `test passes the environment to Cargo`() {
        // like the IDE finds it: in the directory of a toolchain that isn't on the PATH
        val toolchain = root.resolve("toolchain").createDirectories()
        val cargo = toolchain.resolve("cargo")
        cargo.writeText("#!/bin/sh\nexec /usr/bin/env\n")
        cargo.toFile().setExecutable(true)
        load(ENVRC)

        fun run(directory: Path, vararg configured: Pair<String, String>): Map<String, String> {
            val path = toolchain.toString() + File.pathSeparator + EnvironmentUtil.getValue("PATH")
            val commandLine = GeneralCommandLine(cargo.toString())
                .withWorkingDirectory(directory)
                .withEnvironment(mapOf("PATH" to path) + configured)
            return ApplicationManager.getApplication().executeOnPooledThread<Map<String, String>> {
                parseEnvironment(commandLine.createProcess())
            }.let { PlatformTestUtil.waitForFuture(it, 20_000) }
        }

        val environment = run(root.resolve("toolchain"), "OTHER" to "configured")
        assertEquals("value", environment["VARIABLE"])
        assertEquals("configured", environment["OTHER"])
        assertFalse("HOME" in environment)
        assertEquals(listOf("$toolchain", "/direnv/bin"), environment.path().take(2))

        assertEquals("/configured", run(root, "PATH" to "/configured")["PATH"])
        assertEquals("/configured", run(root, "HOME" to "/configured")["HOME"])
        // not in the project
        assertFalse("VARIABLE" in run(root.parent))
    }

    fun `test passes the environment to Rust programs started without Cargo`() {
        load(ENVRC)
        replaceCargoProjects()
        val configuration = findConfigurationType(CargoCommandConfigurationType::class.java).factory
            .createTemplateConfiguration(project) as CargoCommandConfiguration
        val commandLine = GeneralCommandLine("target/debug/program").withEnvironment(mapOf(
            "OTHER" to "configured",
            "PATH" to "/toolchain" + File.pathSeparator + EnvironmentUtil.getValue("PATH"),
        ))
        RsRunConfigurationExtensionManager.getInstance().patchCommandLine(
            configuration, environment(configuration), commandLine, ConfigurationExtensionContext(),
        )
        val environment = commandLine.effectiveEnvironment
        assertEquals("value", environment["VARIABLE"])
        assertEquals("configured", environment["OTHER"])
        assertFalse("HOME" in environment)
        assertEquals(listOf("/toolchain", "/direnv/bin"), environment.path().take(2))
    }

    private fun pythonConfiguration(environment: Map<String, String>): PythonRunConfiguration {
        val template = PythonConfigurationType.getInstance().factory.createTemplateConfiguration(project)
        return (template as PythonRunConfiguration).apply { envs = environment }
    }

    private fun pythonEnvironment(configured: Map<String, String>): Map<String, String> {
        val configuration = pythonConfiguration(configured)
        val request = object : HelpersAwareTargetEnvironmentRequest {
            override val targetEnvironmentRequest = LocalTargetEnvironmentRequest()
            override fun preparePyCharmHelpers(): PythonHelpersMappings = error("not needed")
        }
        val execution = PythonScriptExecution()
        // what the Python plugin sets before calling the extensions
        execution.addEnvironmentVariable("PYTHONUNBUFFERED", "1")
        execution.addEnvironmentVariable("PYTHONPATH", "/source/root")
        configured.forEach { (name, value) -> execution.addEnvironmentVariable(name, value) }
        PythonCommandLineTargetEnvironmentProvider.EP_NAME.extensionList.forEach {
            it.extendTargetEnvironment(project, request, execution, configuration)
        }

        val target = request.targetEnvironmentRequest.prepareEnvironment(TargetProgressIndicator.EMPTY)
        val builder = TargetedCommandLineBuilder(target.request)
        builder.setExePath("env")
        execution.envs.forEach { (name, value) -> builder.addEnvironmentVariable(name, value.apply(target)) }
        return parseEnvironment(target.createProcess(builder.build()))
    }

    /** In tests, the Rust plugin looks for an implementation that it doesn't ship. */
    private fun replaceCargoProjects() {
        val type = CargoProjectsService::class.java
        val empty = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, _ ->
            when (method.returnType) {
                Collection::class.java -> emptyList<Any>()
                Boolean::class.java -> false
                else -> null
            }
        }
        project.replaceService(type, type.cast(empty), testRootDisposable)
    }

    private fun parseEnvironment(process: Process): Map<String, String> =
        process.inputReader().readLines().filter { '=' in it }
            .associate { it.substringBefore('=') to it.substringAfter('=') }

    private fun environment(profile: RunProfile): ExecutionEnvironment =
        ExecutionEnvironmentBuilder(project, DefaultRunExecutor.getRunExecutorInstance()).runProfile(profile).build()

    private fun Map<String, String>.path() = getValue("PATH").split(File.pathSeparatorChar)

    private companion object {
        const val ENVRC = "export VARIABLE=value OTHER=direnv\nPATH_add /direnv/bin\nunset HOME\n"
    }
}

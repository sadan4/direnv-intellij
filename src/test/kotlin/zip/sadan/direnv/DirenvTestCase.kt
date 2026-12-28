package zip.sadan.direnv

import com.intellij.openapi.util.io.FileUtil
import com.intellij.testFramework.HeavyPlatformTestCase
import com.intellij.testFramework.PlatformTestUtil
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

/** Runs the real direnv in a temporary project. */
abstract class DirenvTestCase : HeavyPlatformTestCase() {
    protected val service get() = DirenvService.getInstance(project)
    protected val root get() = Path.of(project.basePath!!)
    protected val envrc get() = root.resolve(".envrc")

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

    protected fun load(text: String) {
        envrc.writeText(text)
        service.allow(envrc)
        await<DirenvState.Loaded>()
    }

    protected inline fun <reified T : DirenvState> await(): T {
        waitFor { service.status.value is T }
        return service.status.value as T
    }

    protected fun waitFor(condition: () -> Boolean) =
        PlatformTestUtil.waitWithEventsDispatching({ "State is ${service.status.value}" }, condition, 20)
}

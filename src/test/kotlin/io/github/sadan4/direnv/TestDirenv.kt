package io.github.sadan4.direnv

import com.intellij.execution.configurations.PathEnvironmentVariableUtil
import org.junit.Assume.assumeNotNull
import java.nio.file.Path

/** Runs the real direnv, but keeps the files it allows apart from the user's. */
object TestDirenv {
    fun assumeInstalled() = assumeNotNull(PathEnvironmentVariableUtil.findInPath("direnv"))

    fun isolatedEnvironment(directory: Path): Map<String, String> =
        listOf("XDG_DATA_HOME", "XDG_CONFIG_HOME", "XDG_CACHE_HOME").associateWith { directory.resolve(it).toString() }
}

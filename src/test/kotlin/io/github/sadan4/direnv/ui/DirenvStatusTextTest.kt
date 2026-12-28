package io.github.sadan4.direnv.ui

import io.github.sadan4.direnv.ChangeSummary
import io.github.sadan4.direnv.DirenvState
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Path

class DirenvStatusTextTest {
    private val root = Path.of("/project").toAbsolutePath()

    @Test
    fun `shows counts only if configured`() {
        val state = DirenvState.Loaded(ChangeSummary(1, 2, 3), null)
        assertEquals("direnv +1/~2/-3", DirenvStatusBarWidget.text(state, true, root))
        assertEquals("direnv", DirenvStatusBarWidget.text(state, false, root))
    }

    @Test
    fun `shows a picked directory relative to the project`() {
        val state = DirenvState.Loaded(ChangeSummary(0, 0, 0), root.resolve("sub"))
        assertEquals("direnv sub", DirenvStatusBarWidget.text(state, false, root))
    }
}

package jp.nuits.echomuse.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PanelFrameTest {
    @Test
    fun theEchoIsNotScaled() = assertEquals(1f, PanelFrame.fit(960, 480), 0f)

    @Test
    fun aTallerScreenIsFilledFromSideToSide() = assertEquals(4 / 3f, PanelFrame.fit(1280, 800), 0.001f)
}

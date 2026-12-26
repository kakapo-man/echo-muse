package jp.nuits.echomuse.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PanelFrameTest {
    @Test
    fun theEchoKeepsItsOwnPixels() = assertEquals(480, PanelFrame.panelHeight(960, 480))

    @Test
    fun aTallerScreenIsFilled() = assertEquals(600, PanelFrame.panelHeight(1280, 800))

    @Test
    fun aScreenHeldUprightGetsBars() = assertEquals(720, PanelFrame.panelHeight(800, 1280))
}

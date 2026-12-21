package jp.nuits.echomuse.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfficeFileTest {
    @Test
    fun knowsWhatCanBecomeAPdf() {
        assertEquals("スライド", OfficeFile.kind("workspace/a.b/報告.PPTX"))
        assertEquals("表（Excel）", OfficeFile.kind("売上.xlsx"))
        assertNull(OfficeFile.kind("workspace/a.pdf/archive.zip"))
        assertNull(OfficeFile.kind("workspace/no.dots/file"))
        assertTrue(OfficeFile.isPdf("x/Y.Pdf"))
        assertTrue(OfficeFile.request("workspace/報告.pptx").startsWith("「報告.pptx」（場所: workspace/報告.pptx）"))
    }
}

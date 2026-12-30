package com.wynsmart.looklab.lut

import com.wynsmart.looklab.media.LogType
import org.junit.Assert.assertEquals
import org.junit.Test

class LutInputTypeTest {
    @Test
    fun recognizesOfficialDlog2Names() {
        val (type, explicit) = inferLutInputType(
            "DJI OSMO Pocket 4P D-Log2 to Rec.709 V1.0 size65.cube",
        )
        assertEquals(LogType.D_LOG2, type)
        assertEquals(true, explicit)
    }

    @Test
    fun recognizesDlogAndRejectsDlogM() {
        assertEquals(LogType.D_LOG to true, inferLutInputType("D-Log to Rec.709 V2.0.cube"))
        assertEquals(LogType.OTHER to true, inferLutInputType("DJI D-Log M to Rec.709.cube"))
    }

    @Test
    fun legacyUnlabelledLutDefaultsToDlog() {
        val (type, explicit) = inferLutInputType("my_film_look.cube")
        assertEquals(LogType.D_LOG, type)
        assertEquals(false, explicit)
        val meta = LutMeta("my_film_look.cube", "my_film_look", 33, type, explicit)
        assertEquals("D-Log（未标注）", meta.inputLabel)
    }
}

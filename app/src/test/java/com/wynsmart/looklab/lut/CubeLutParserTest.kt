package com.wynsmart.looklab.lut

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CubeLutParserTest {
    private fun identityCube(size: Int = 2, withDomain: Boolean = false): String {
        val lines = ArrayList<String>()
        lines.add("# test cube")
        lines.add("TITLE \"identity\"")
        lines.add("LUT_3D_SIZE $size")
        if (withDomain) {
            lines.add("DOMAIN_MIN 0.0 0.0 0.0")
            lines.add("DOMAIN_MAX 1.0 1.0 1.0")
        }
        for (b in 0 until size) {
            for (g in 0 until size) {
                for (r in 0 until size) {
                    lines.add(
                        "${r.toFloat() / (size - 1)} ${g.toFloat() / (size - 1)} ${b.toFloat() / (size - 1)}",
                    )
                }
            }
        }
        return lines.joinToString("\n")
    }

    @Test
    fun parsesIdentityAndSamplesTrilinearly() {
        val lut = CubeLutParser.parse("identity", identityCube(2, withDomain = true))
        assertEquals(2, lut.size)
        val out = FloatArray(3)
        lut.sample(0.25f, 0.75f, 0.5f, out)
        assertEquals(0.25f, out[0], 1e-5f)
        assertEquals(0.75f, out[1], 1e-5f)
        assertEquals(0.5f, out[2], 1e-5f)
    }

    @Test
    fun clampsOutsideLutDomain() {
        val lut = CubeLutParser.parse("identity", identityCube(2))
        val out = FloatArray(3)
        lut.sample(-1f, 2f, 0.5f, out)
        assertEquals(0f, out[0], 1e-5f)
        assertEquals(1f, out[1], 1e-5f)
        assertEquals(0.5f, out[2], 1e-5f)
    }

    @Test
    fun rejectsMissingDataRows() {
        assertThrows(LutParseException::class.java) {
            CubeLutParser.parse(
                "broken",
                """
                LUT_3D_SIZE 2
                0 0 0
                1 0 0
                """.trimIndent(),
            )
        }
    }

    @Test
    fun rejectsOneDimensionalLut() {
        assertThrows(LutParseException::class.java) {
            CubeLutParser.parse(
                "one-d",
                """
                LUT_1D_SIZE 4
                0 0 0
                """.trimIndent(),
            )
        }
    }

    @Test
    fun ignoresCommentsAndBlankLines() {
        val text = """
            # comment
            LUT_3D_SIZE 2

            0 0 0 # inline
            1 0 0
            0 1 0
            1 1 0
            0 0 1
            1 0 1
            0 1 1
            1 1 1
        """.trimIndent()
        val lut = CubeLutParser.parse("comments", text)
        assertEquals(2, lut.size)
        assertEquals(24, lut.data.size)
    }

    @Test
    fun parsesSize65AndSamples() {
        val lut = CubeLutParser.parse("identity65", identityCube(65))
        assertEquals(65, lut.size)
        assertEquals(65 * 65 * 65 * 3, lut.data.size)
        val out = FloatArray(3)
        lut.sample(0.3f, 0.6f, 0.9f, out)
        assertEquals(0.3f, out[0], 1e-4f)
        assertEquals(0.6f, out[1], 1e-4f)
        assertEquals(0.9f, out[2], 1e-4f)
    }
}

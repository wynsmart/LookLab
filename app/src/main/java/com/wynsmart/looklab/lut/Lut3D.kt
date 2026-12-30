package com.wynsmart.looklab.lut

import kotlin.math.floor

/**
 * A 3D LUT in the order used by .cube files: red changes fastest, then green,
 * then blue. Values are RGB triples.
 */
class Lut3D(
    val name: String,
    val size: Int,
    val domainMin: FloatArray,
    val domainMax: FloatArray,
    val data: FloatArray,
) {
    init {
        require(size > 1) { "LUT size must be greater than 1" }
        require(data.size == size * size * size * 3) { "LUT data size mismatch" }
        require(domainMin.size == 3 && domainMax.size == 3) { "LUT domain must be RGB" }
    }

    /** Trilinear lookup. [out] is reused by callers that sample many pixels. */
    fun sample(r: Float, g: Float, b: Float, out: FloatArray) {
        val max = size - 1
        val fx = normalize(r, 0) * max
        val fy = normalize(g, 1) * max
        val fz = normalize(b, 2) * max
        val x0 = floor(fx).toInt().coerceIn(0, max - 1)
        val y0 = floor(fy).toInt().coerceIn(0, max - 1)
        val z0 = floor(fz).toInt().coerceIn(0, max - 1)
        val tx = (fx - x0).coerceIn(0f, 1f)
        val ty = (fy - y0).coerceIn(0f, 1f)
        val tz = (fz - z0).coerceIn(0f, 1f)
        val x1 = x0 + 1
        val y1 = y0 + 1
        val z1 = z0 + 1

        fun index(x: Int, y: Int, z: Int): Int = ((z * size + y) * size + x) * 3

        val i000 = index(x0, y0, z0)
        val i100 = index(x1, y0, z0)
        val i010 = index(x0, y1, z0)
        val i110 = index(x1, y1, z0)
        val i001 = index(x0, y0, z1)
        val i101 = index(x1, y0, z1)
        val i011 = index(x0, y1, z1)
        val i111 = index(x1, y1, z1)

        for (c in 0 until 3) {
            val c00 = data[i000 + c] + (data[i100 + c] - data[i000 + c]) * tx
            val c10 = data[i010 + c] + (data[i110 + c] - data[i010 + c]) * tx
            val c01 = data[i001 + c] + (data[i101 + c] - data[i001 + c]) * tx
            val c11 = data[i011 + c] + (data[i111 + c] - data[i011 + c]) * tx
            val c0 = c00 + (c10 - c00) * ty
            val c1 = c01 + (c11 - c01) * ty
            out[c] = c0 + (c1 - c0) * tz
        }
    }

    private fun normalize(value: Float, channel: Int): Float {
        val span = domainMax[channel] - domainMin[channel]
        if (span <= 0f) return 0f
        return ((value - domainMin[channel]) / span).coerceIn(0f, 1f)
    }
}

class LutParseException(message: String) : Exception(message)

object CubeLutParser {
    fun parse(name: String, text: String): Lut3D {
        var size = 0
        val domainMin = floatArrayOf(0f, 0f, 0f)
        val domainMax = floatArrayOf(1f, 1f, 1f)
        val values = ArrayList<Float>()
        var dataLines = 0

        for ((lineNumber, rawLine) in text.lineSequence().withIndex()) {
            val line = rawLine.substringBefore('#').trim()
            if (line.isEmpty()) continue
            val parts = line.split(Regex("\\s+"))
            when (parts[0].uppercase()) {
                "TITLE" -> Unit
                "LUT_1D_SIZE" -> throw LutParseException("不支持 1D LUT，仅支持 3D .cube")
                "LUT_3D_SIZE" -> {
                    val parsed = parts.getOrNull(1)?.toIntOrNull()
                        ?: throw LutParseException("LUT_3D_SIZE 格式错误")
                    if (parsed !in 2..129) throw LutParseException("不支持的 LUT 尺寸：$parsed")
                    size = parsed
                }
                "DOMAIN_MIN" -> {
                    if (parts.size < 4) throw LutParseException("DOMAIN_MIN 格式错误")
                    for (i in 0..2) {
                        domainMin[i] = parts[i + 1].toFloatOrNull()
                            ?: throw LutParseException("DOMAIN_MIN 不是数字")
                    }
                }
                "DOMAIN_MAX" -> {
                    if (parts.size < 4) throw LutParseException("DOMAIN_MAX 格式错误")
                    for (i in 0..2) {
                        domainMax[i] = parts[i + 1].toFloatOrNull()
                            ?: throw LutParseException("DOMAIN_MAX 不是数字")
                    }
                }
                else -> {
                    if (parts.size < 3) {
                        throw LutParseException("第 ${lineNumber + 1} 行无法解析")
                    }
                    val r = parts[0].toFloatOrNull()
                    val g = parts[1].toFloatOrNull()
                    val b = parts[2].toFloatOrNull()
                    if (r == null || g == null || b == null) {
                        throw LutParseException("第 ${lineNumber + 1} 行不是 RGB 数值")
                    }
                    if (!r.isFinite() || !g.isFinite() || !b.isFinite()) {
                        throw LutParseException("第 ${lineNumber + 1} 行包含非有限数值")
                    }
                    values.add(r)
                    values.add(g)
                    values.add(b)
                    dataLines++
                }
            }
        }

        if (size == 0) throw LutParseException("缺少 LUT_3D_SIZE")
        for (i in 0..2) {
            if (domainMax[i] <= domainMin[i]) throw LutParseException("DOMAIN_MAX 必须大于 DOMAIN_MIN")
        }
        val expected = size * size * size
        if (dataLines != expected) {
            throw LutParseException("LUT 数据量不符：期望 $expected 行，实际 $dataLines 行")
        }
        return Lut3D(name, size, domainMin, domainMax, values.toFloatArray())
    }

    fun parse(name: String, bytes: ByteArray): Lut3D = parse(name, bytes.toString(Charsets.UTF_8))
}

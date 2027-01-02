package com.wynsmart.looklab.export

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.EGLExt
import android.opengl.GLES20
import android.opengl.GLES30
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import com.wynsmart.looklab.color.LookColorMath
import com.wynsmart.looklab.lut.Lut3D
import com.wynsmart.looklab.media.LogType
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.Locale

/**
 * Zero-copy GPU color pipeline:
 *
 * MediaCodec video decoder -> SurfaceTexture (external OES texture) ->
 * GL shader (LUT or built-in D-Log -> HLG) -> MediaCodec encoder input Surface.
 *
 * The encoder input surface is 8-bit RGBA8888 for SDR and 10-bit
 * RGBA1010102 for HDR / 10-bit output. This is the same surface-color setup
 * Android's Media3 uses for feeding HDR encoders without forcing full-range
 * output.
 */
class VideoColorRenderer(
    encoderInputSurface: Surface,
    private val width: Int,
    private val height: Int,
    outputBitDepth: Int,
    private val mode: ExportMode,
    lut: Lut3D?,
    private val logType: LogType = LogType.D_LOG,
    whiteBalanceGains: FloatArray = floatArrayOf(1f, 1f, 1f),
) {
    private val tag = "LookLabRenderer"
    private val frameLock = Object()
    private var frameAvailable = false

    private val display: EGLDisplay
    private val context: EGLContext
    private val eglSurface: EGLSurface

    private val frameTextureId: Int
    private val lutTextureId: Int
    private val program: Int
    private val positionLocation: Int
    private val texCoordLocation: Int
    private val texMatrixLocation: Int
    private val frameLocation: Int
    private val lutLocation: Int
    private val lutMinLocation: Int
    private val lutMaxLocation: Int
    private val ditherLocation: Int
    private val modeLocation: Int
    private val whiteBalanceLocation: Int
    private val callbackThread: HandlerThread
    private val ditherAmount: Float
    private val whiteBalance: FloatArray = whiteBalanceGains.copyOf()
    private val whiteBalanceEnabled: Boolean = whiteBalance.any { kotlin.math.abs(it - 1f) > 1e-6f }

    private val surfaceTexture: SurfaceTexture
    val decoderSurface: Surface

    private val lutMin = lut?.domainMin ?: floatArrayOf(0f, 0f, 0f)
    private val lutMax = lut?.domainMax ?: floatArrayOf(1f, 1f, 1f)
    private val quadBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(16 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(
                floatArrayOf(
                    -1f, -1f, 0f, 0f,
                    1f, -1f, 1f, 0f,
                    -1f, 1f, 0f, 1f,
                    1f, 1f, 1f, 1f,
                ),
            )
            position(0)
        }

    init {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        checkEgl(EGL14.eglInitialize(display, version, 0, version, 1), "eglInitialize")

        val preferHighPrecision = outputBitDepth >= 10
        var config = chooseConfig(preferHighPrecision)
        if (config == null && preferHighPrecision) {
            if (mode == ExportMode.HDR) {
                throw ExportException("当前设备不支持 10-bit HDR 渲染（缺少 RGBA1010102 EGL 配置）")
            }
            Log.w(tag, "10-bit EGL config unavailable, falling back to 8-bit EGL config")
            config = chooseConfig(false)
        }
        if (config == null) {
            config = chooseConfig(false) ?: error("没有可用的 EGL 配置")
        }
        if (mode == ExportMode.HDR && !preferHighPrecision) {
            throw ExportException("HDR 渲染需要 10-bit EGL 配置")
        }
        context = EGL14.eglCreateContext(
            display,
            config,
            EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE),
            0,
        )
        if (context == EGL14.EGL_NO_CONTEXT) {
            throw ExportException("创建 EGL 上下文失败")
        }
        eglSurface = EGL14.eglCreateWindowSurface(
            display,
            config,
            encoderInputSurface,
            intArrayOf(EGL14.EGL_NONE),
            0,
        )
        if (eglSurface == EGL14.EGL_NO_SURFACE) {
            throw ExportException("无法创建编码器 EGL 窗口：0x${Integer.toHexString(EGL14.eglGetError())}")
        }
        checkEgl(EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context), "eglMakeCurrent")
        ditherAmount = if (outputBitDepth >= 10) 1f / 1023f else 0f

        val textures = IntArray(2)
        GLES20.glGenTextures(2, textures, 0)
        frameTextureId = textures[0]
        lutTextureId = textures[1]
        GLES20.glBindTexture(GL_TEXTURE_EXTERNAL_OES, frameTextureId)
        GLES20.glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        if (mode == ExportMode.SDR && lut != null) {
            uploadLut(lut)
        }

        program = createProgram(buildFragmentShader(mode == ExportMode.HDR, logType, whiteBalanceEnabled))
        positionLocation = GLES20.glGetAttribLocation(program, "aPosition")
        texCoordLocation = GLES20.glGetAttribLocation(program, "aTexCoord")
        texMatrixLocation = GLES20.glGetUniformLocation(program, "uTexMatrix")
        frameLocation = GLES20.glGetUniformLocation(program, "uFrame")
        lutLocation = GLES20.glGetUniformLocation(program, "uLut")
        lutMinLocation = GLES20.glGetUniformLocation(program, "uLutMin")
        lutMaxLocation = GLES20.glGetUniformLocation(program, "uLutMax")
        ditherLocation = GLES20.glGetUniformLocation(program, "uDither")
        modeLocation = GLES20.glGetUniformLocation(program, "uMode")
        whiteBalanceLocation = GLES20.glGetUniformLocation(program, "uWhiteBalance")

        callbackThread = HandlerThread("LookLab-FrameCallback").apply { start() }
        surfaceTexture = SurfaceTexture(frameTextureId).apply {
            setDefaultBufferSize(width, height)
            setOnFrameAvailableListener(
                { synchronized(frameLock) { frameAvailable = true; frameLock.notifyAll() } },
                Handler(callbackThread.looper),
            )
        }
        decoderSurface = Surface(surfaceTexture)
        Log.i(tag, "renderer ready ${width}x${height}, mode=$mode, egl=${if (preferHighPrecision) "10-bit" else "8-bit"}")
    }

    private fun chooseConfig(tenBit: Boolean): EGLConfig? {
        val red = if (tenBit) 10 else 8
        val green = if (tenBit) 10 else 8
        val blue = if (tenBit) 10 else 8
        val alpha = if (tenBit) 2 else 8
        val base = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_RED_SIZE, red,
            EGL14.EGL_GREEN_SIZE, green,
            EGL14.EGL_BLUE_SIZE, blue,
            EGL14.EGL_ALPHA_SIZE, alpha,
            EGL14.EGL_DEPTH_SIZE, 0,
            EGL14.EGL_STENCIL_SIZE, 0,
            EGL_RECORDABLE_ANDROID, 1,
            EGL14.EGL_NONE,
        )
        chooseConfigOrNull(base)?.let { return it }
        val withoutRecordable = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_RED_SIZE, red,
            EGL14.EGL_GREEN_SIZE, green,
            EGL14.EGL_BLUE_SIZE, blue,
            EGL14.EGL_ALPHA_SIZE, alpha,
            EGL14.EGL_DEPTH_SIZE, 0,
            EGL14.EGL_STENCIL_SIZE, 0,
            EGL14.EGL_NONE,
        )
        return chooseConfigOrNull(withoutRecordable)
    }

    private fun chooseConfigOrNull(attributes: IntArray): EGLConfig? {
        val count = IntArray(1)
        val configs = arrayOfNulls<EGLConfig>(1)
        if (!EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0)) return null
        return if (count[0] > 0) configs[0] else null
    }

    private fun uploadLut(lut: Lut3D) {
        val size = lut.size
        val rgba = FloatArray(size * size * size * 4)
        for (i in 0 until size * size * size) {
            rgba[i * 4] = lut.data[i * 3]
            rgba[i * 4 + 1] = lut.data[i * 3 + 1]
            rgba[i * 4 + 2] = lut.data[i * 3 + 2]
            rgba[i * 4 + 3] = 1f
        }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES30.GL_TEXTURE_3D, lutTextureId)
        GLES20.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_R, GLES20.GL_CLAMP_TO_EDGE)
        val lutBuffer = ByteBuffer
            .allocateDirect(rgba.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(rgba)
                position(0)
            }
        GLES30.glTexImage3D(
            GLES30.GL_TEXTURE_3D,
            0,
            GLES30.GL_RGBA16F,
            size,
            size,
            size,
            0,
            GLES20.GL_RGBA,
            GLES20.GL_FLOAT,
            lutBuffer,
        )
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
    }

    private fun createProgram(fragmentSource: String): Int {
        val vertexSource = """
            #version 300 es
            uniform mat4 uTexMatrix;
            in vec4 aPosition;
            in vec4 aTexCoord;
            out vec2 vTexCoord;
            void main() {
                gl_Position = aPosition;
                vTexCoord = (uTexMatrix * vec4(aTexCoord.xy, 0.0, 1.0)).xy;
            }
        """.trimIndent()
        val vertex = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource)
        val fragment = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vertex)
        GLES20.glAttachShader(program, fragment)
        GLES20.glLinkProgram(program)
        val status = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(program)
            GLES20.glDeleteProgram(program)
            throw ExportException("着色器链接失败：$log")
        }
        GLES20.glDeleteShader(vertex)
        GLES20.glDeleteShader(fragment)
        return program
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            throw ExportException("着色器编译失败：$log")
        }
        return shader
    }

    private fun buildFragmentShader(
        hdr: Boolean,
        logType: LogType,
        whiteBalanceEnabled: Boolean,
    ): String {
        val dlog2 = logType == LogType.D_LOG2
        val matrix = if (dlog2) LookColorMath.D_GAMUT2_TO_BT2020 else LookColorMath.D_GAMUT_TO_BT2020
        fun row(row: Int): String = String.format(
            Locale.US,
            "%.9ff, %.9ff, %.9ff",
            matrix[row * 3],
            matrix[row * 3 + 1],
            matrix[row * 3 + 2],
        )
        val matrixRow0 = row(0)
        val matrixRow1 = row(1)
        val matrixRow2 = row(2)
        val whiteBalanceMultiply = if (whiteBalanceEnabled) "linear *= uWhiteBalance;" else ""
        val sdrDecode = if (dlog2) "dlog2ToLinear" else "dlogToLinear"
        val sdrEncode = if (dlog2) "linearToDlog2" else "linearToDlog"
        val hdrBody = if (!hdr) {
            if (!whiteBalanceEnabled) {
                """
                    vec3 color = clamp((v - uLutMin) / max(uLutMax - uLutMin, vec3(1e-5)), 0.0, 1.0);
                    color = texture(uLut, color).rgb;
                """.trimIndent()
            } else {
                """
                    vec3 linear = vec3($sdrDecode(v.r), $sdrDecode(v.g), $sdrDecode(v.b));
                    linear *= uWhiteBalance;
                    vec3 balanced = clamp(
                        vec3($sdrEncode(linear.r), $sdrEncode(linear.g), $sdrEncode(linear.b)),
                        0.0,
                        1.0
                    );
                    vec3 lutColor = clamp((balanced - uLutMin) / max(uLutMax - uLutMin, vec3(1e-5)), 0.0, 1.0);
                    vec3 color = texture(uLut, lutColor).rgb;
                """.trimIndent()
            }
        } else if (dlog2) {
            """
                vec3 linear = vec3(dlog2ToLinear(v.r), dlog2ToLinear(v.g), dlog2ToLinear(v.b));
                $whiteBalanceMultiply
                vec3 bt = vec3(
                    dot(vec3($matrixRow0), linear),
                    dot(vec3($matrixRow1), linear),
                    dot(vec3($matrixRow2), linear)
                ) * ${String.format(Locale.US, "%.9ff", LookColorMath.DLOG2_HDR_GAIN)};
                float luma = dot(bt, vec3(0.2627, 0.6780, 0.0593));
                float targetY = softKnee(max(luma, 0.0));
                vec3 chroma = bt - luma;
                float upper = max(max(chroma.r, chroma.g), chroma.b) / max(1.0 - targetY, 1e-6);
                float lower = -min(min(chroma.r, chroma.g), chroma.b) / max(targetY, 1e-6);
                float reach = max(upper, lower);
                float scale = reach > 0.8 ? softKnee(reach) / reach : 1.0;
                vec3 btToneMapped = clamp(vec3(targetY) + chroma * scale, 0.0, 1.0);
                vec3 color = vec3(hlgOetf(btToneMapped.r), hlgOetf(btToneMapped.g), hlgOetf(btToneMapped.b));
            """.trimIndent()
        } else {
            """
                vec3 linear = vec3(dlogToLinear(v.r), dlogToLinear(v.g), dlogToLinear(v.b));
                $whiteBalanceMultiply
                vec3 bt = vec3(
                    dot(vec3($matrixRow0), linear),
                    dot(vec3($matrixRow1), linear),
                    dot(vec3($matrixRow2), linear)
                );
                float luma = dot(bt, vec3(0.2627, 0.6780, 0.0593));
                float targetY = softKnee(max(luma, 0.0));
                vec3 chroma = bt - luma;
                float upper = max(max(chroma.r, chroma.g), chroma.b) / max(1.0 - targetY, 1e-6);
                float lower = -min(min(chroma.r, chroma.g), chroma.b) / max(targetY, 1e-6);
                float reach = max(upper, lower);
                float scale = reach > 0.8 ? softKnee(reach) / reach : 1.0;
                vec3 btToneMapped = clamp(vec3(targetY) + chroma * scale, 0.0, 1.0);
                vec3 color = vec3(hlgOetf(btToneMapped.r), hlgOetf(btToneMapped.g), hlgOetf(btToneMapped.b));
            """.trimIndent()
        }
        return """
            #version 300 es
            #extension GL_OES_EGL_image_external_essl3 : require
            precision highp float;
            precision highp sampler3D;
            uniform samplerExternalOES uFrame;
            uniform sampler3D uLut;
            uniform vec3 uLutMin;
            uniform vec3 uLutMax;
            uniform vec3 uWhiteBalance;
            uniform float uDither;
            uniform int uMode;
            in vec2 vTexCoord;
            out vec4 fragColor;

            float dlogToLinear(float x) {
                if (x < 0.14) return (x - 0.0929) / 6.025;
                return (pow(10.0, (x - 0.58455504907396) / 0.256662970719888) - 0.0108) / 0.9892;
            }

            float dlog2ToLinear(float x) {
                const float dlog2H = 475.0;
                const float dlog2A = 16.285770761945304;
                const float dlog2K1 = 0.059439938321493;
                const float dlog2B1 = 0.304985337243402;
                const float dlog2K2 = 2.960935245492250;
                const float dlog2B2 = 0.148314799066323;
                const float dlog2Limit1 = 0.18;
                const float dlog2Limit2 = 0.028961695254132;
                if (x >= dlog2B1) {
                    return dlog2H / (exp2(dlog2A) - 1.0) * (exp2(dlog2A * x) - 1.0);
                }
                if (x >= dlog2B2) {
                    return exp2((x - dlog2B1) / dlog2K1 + log2(dlog2Limit1));
                }
                return (x - dlog2B2) / dlog2K2 + dlog2Limit2;
            }

            float linearToDlog(float x) {
                if (x < 0.0078174274) return x * 6.025 + 0.0929;
                return 0.58455504907396 + 0.256662970719888 * log(x * 0.9892 + 0.0108) / 2.302585092994046;
            }

            float linearToDlog2(float x) {
                const float dlog2H = 475.0;
                const float dlog2A = 16.285770761945304;
                const float dlog2K1 = 0.059439938321493;
                const float dlog2B1 = 0.304985337243402;
                const float dlog2K2 = 2.960935245492250;
                const float dlog2B2 = 0.148314799066323;
                const float dlog2Limit1 = 0.18;
                const float dlog2Limit2 = 0.028961695254132;
                float scale = dlog2H / (exp2(dlog2A) - 1.0);
                if (x >= dlog2Limit1) return log2(x / scale + 1.0) / dlog2A;
                if (x >= dlog2Limit2) return dlog2K1 * (log2(x) - log2(dlog2Limit1)) + dlog2B1;
                return dlog2K2 * (x - dlog2Limit2) + dlog2B2;
            }

            float softKnee(float value) {
                if (value <= 0.8) return value;
                float excess = value - 0.8;
                return 0.8 + 0.2 * excess / (0.2 + excess);
            }

            float hlgOetf(float e) {
                e = clamp(e, 0.0, 1.0);
                return e <= 0.0833333333 ? sqrt(3.0 * e) : 0.17883277 * log(12.0 * e - 0.28466892) + 0.55991073;
            }

            float noiseHash(vec2 p) {
                return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453);
            }

            void main() {
                vec3 v = texture(uFrame, vTexCoord).rgb;
                $hdrBody
                color = clamp(color, 0.0, 1.0);
                if (uDither > 0.0) {
                    float n = (noiseHash(gl_FragCoord.xy) - 0.5) * 2.0;
                    color += n * uDither;
                }
                fragColor = vec4(clamp(color, 0.0, 1.0), 1.0);
            }
        """.trimIndent()
    }

    /** Block until the decoder has delivered the next frame, then render it. */
    fun awaitAndRender(presentationTimeUs: Long, timeoutMs: Long = 15_000): Boolean {
        synchronized(frameLock) {
            val deadline = System.nanoTime() + timeoutMs * 1_000_000L
            while (!frameAvailable) {
                val remainingNs = deadline - System.nanoTime()
                if (remainingNs <= 0) return false
                val waitMs = remainingNs / 1_000_000L
                val waitNs = (remainingNs % 1_000_000L).toInt()
                frameLock.wait(waitMs, waitNs)
            }
            frameAvailable = false
        }
        surfaceTexture.updateTexImage()
        val texMatrix = FloatArray(16)
        surfaceTexture.getTransformMatrix(texMatrix)

        GLES20.glViewport(0, 0, width, height)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GL_TEXTURE_EXTERNAL_OES, frameTextureId)
        GLES20.glUniform1i(frameLocation, 0)
        GLES20.glUniformMatrix4fv(texMatrixLocation, 1, false, texMatrix, 0)
        if (mode == ExportMode.SDR) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES30.GL_TEXTURE_3D, lutTextureId)
            GLES20.glUniform1i(lutLocation, 1)
            GLES20.glUniform3fv(lutMinLocation, 1, lutMin, 0)
            GLES20.glUniform3fv(lutMaxLocation, 1, lutMax, 0)
            GLES20.glUniform1i(modeLocation, 0)
        } else {
            GLES20.glUniform1i(modeLocation, 1)
        }
        if (whiteBalanceLocation >= 0) {
            GLES20.glUniform3fv(whiteBalanceLocation, 1, whiteBalance, 0)
        }
        GLES20.glUniform1f(ditherLocation, ditherAmount)

        quadBuffer.position(0)
        GLES20.glVertexAttribPointer(positionLocation, 2, GLES20.GL_FLOAT, false, 16, quadBuffer)
        GLES20.glEnableVertexAttribArray(positionLocation)
        quadBuffer.position(2)
        GLES20.glVertexAttribPointer(texCoordLocation, 2, GLES20.GL_FLOAT, false, 16, quadBuffer)
        GLES20.glEnableVertexAttribArray(texCoordLocation)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(positionLocation)
        GLES20.glDisableVertexAttribArray(texCoordLocation)

        EGLExt.eglPresentationTimeANDROID(display, eglSurface, presentationTimeUs * 1000L)
        if (!EGL14.eglSwapBuffers(display, eglSurface)) {
            Log.w(tag, "eglSwapBuffers failed: 0x${Integer.toHexString(EGL14.eglGetError())}")
            return false
        }
        return true
    }

    fun release() {
        runCatching { EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT) }
        runCatching { decoderSurface.release() }
        runCatching { surfaceTexture.release() }
        runCatching { callbackThread.quitSafely() }
        runCatching { GLES20.glDeleteProgram(program) }
        runCatching { GLES20.glDeleteTextures(2, intArrayOf(frameTextureId, lutTextureId), 0) }
        runCatching { EGL14.eglDestroySurface(display, eglSurface) }
        runCatching { EGL14.eglDestroyContext(display, context) }
        runCatching { EGL14.eglReleaseThread() }
        runCatching { EGL14.eglTerminate(display) }
    }

    private fun checkEgl(result: Boolean, operation: String) {
        if (!result) {
            throw ExportException("$operation 失败：0x${Integer.toHexString(EGL14.eglGetError())}")
        }
    }

    private companion object {
        const val EGL_OPENGL_ES3_BIT = 0x40
        const val EGL_RECORDABLE_ANDROID = 0x3142
        const val GL_TEXTURE_EXTERNAL_OES = 0x8D65
    }
}

class ExportException(message: String) : Exception(message)

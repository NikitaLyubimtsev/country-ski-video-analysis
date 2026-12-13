package com.skicoach.ui

import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Нормализация видео через MediaCodec + OpenGL.
 *
 * Декодер отдаёт кадры в SurfaceTexture, OpenGL поворачивает их на нужный
 * угол и рисует в input-surface энкодера H.264. ПикселиPhysical поворачиваются
 * один раз, выход всегда rotation=0, 960p, 30 fps.
 *
 * Такой путь не зависит от матрицы контейнера и от того, умеет ли конкретный
 * плеер применять rotation. Поддерживает HEVC/HDR-вход, если телефон умеет
 * его декодировать.
 */
object GlVideoNormalizer {

    private const val TAG = "GlNormalizer"
    private const val TARGET_HEIGHT = 960
    private const val TARGET_FPS = 30
    private const val TIMEOUT_US = 10_000L

    fun normalize(
        source: File,
        output: File,
        startMs: Long,
        endMs: Long,
        rotationDegrees: Int,
        onProgress: (Float) -> Unit,
    ): Boolean {
        var extractor: MediaExtractor? = null
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var egl: EglCore? = null
        var texture: SurfaceTexture? = null
        var decoderSurface: Surface? = null
        var renderer: TextureRenderer? = null
        var muxerStarted = false
        var success = false

        try {
            extractor = MediaExtractor().apply { setDataSource(source.absolutePath) }
            var videoTrack = -1
            var format: MediaFormat? = null
            for (index in 0 until extractor.trackCount) {
                val candidate = extractor.getTrackFormat(index)
                val mime = candidate.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) {
                    videoTrack = index
                    format = candidate
                    break
                }
            }
            if (videoTrack < 0 || format == null) return false
            extractor.selectTrack(videoTrack)
            extractor.seekTo(startMs * 1000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val rawWidth = format.getInteger(MediaFormat.KEY_WIDTH)
            val rawHeight = format.getInteger(MediaFormat.KEY_HEIGHT)
            val rotation = ((rotationDegrees % 360) + 360) % 360
            val quarter = rotation == 90 || rotation == 270
            val outHeight = TARGET_HEIGHT
            val outWidth = even(
                if (quarter) {
                    TARGET_HEIGHT.toFloat() * rawHeight / rawWidth
                } else {
                    TARGET_HEIGHT.toFloat() * rawWidth / rawHeight
                }.roundToInt()
            )

            val durationMs = (endMs - startMs).coerceAtLeast(1L)
            val totalFrames = (durationMs / 1000f * TARGET_FPS).roundToInt().coerceAtLeast(1)

            encoder = MediaCodec.createEncoderByType("video/avc")
            val encoderFormat = MediaFormat.createVideoFormat("video/avc", outWidth, outHeight).apply {
                setInteger(
                    MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface,
                )
                setInteger(MediaFormat.KEY_BIT_RATE, 5_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, TARGET_FPS)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            encoder.configure(encoderFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val encoderSurface = encoder.createInputSurface()
            encoder.start()

            egl = EglCore().apply { setup(encoderSurface) }
            egl.makeCurrent()
            GLES20.glViewport(0, 0, outWidth, outHeight)
            val oesTexture = createOesTexture()
            texture = SurfaceTexture(oesTexture).apply {
                setDefaultBufferSize(rawWidth, rawHeight)
            }
            decoderSurface = Surface(texture)
            decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            decoder.configure(format, decoderSurface, null, 0)
            decoder.start()
            renderer = TextureRenderer(0)

            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val bufferInfo = MediaCodec.BufferInfo()
            var outputTrack = -1

            fun drainEncoder(endOfStream: Boolean) {
                if (endOfStream) encoder.signalEndOfInputStream()
                while (true) {
                    val index = encoder.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
                    when {
                        index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            outputTrack = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                        index >= 0 -> {
                            val buffer = encoder.getOutputBuffer(index)
                            if (buffer != null && bufferInfo.size > 0 && outputTrack >= 0) {
                                buffer.position(bufferInfo.offset)
                                buffer.limit(bufferInfo.offset + bufferInfo.size)
                                muxer.writeSampleData(outputTrack, buffer, bufferInfo)
                            }
                            encoder.releaseOutputBuffer(index, false)
                            if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                        }
                        else -> {
                            if (endOfStream) continue else return
                        }
                    }
                }
            }

            val frameLatch = AtomicReference<CountDownLatch?>(null)
            texture.setOnFrameAvailableListener(
                { frameLatch.get()?.countDown() },
                Handler(Looper.getMainLooper()),
            )

            var inputDone = false
            var outputDone = false
            var renderedFrames = 0
            var nextPtsUs = 0L
            var firstPts = -1L
            val frameIntervalUs = 1_000_000L / TARGET_FPS
            val info = MediaCodec.BufferInfo()

            while (!outputDone) {
                if (!inputDone) {
                    val inputIndex = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (inputIndex >= 0) {
                        val input = decoder.getInputBuffer(inputIndex)!!
                        val size = extractor.readSampleData(input, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(
                                inputIndex,
                                0,
                                0,
                                0,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputDone = true
                        } else {
                            val pts = extractor.sampleTime
                            decoder.queueInputBuffer(inputIndex, 0, size, pts, extractor.sampleFlags)
                            extractor.advance()
                        }
                    }
                }

                val outputIndex = decoder.dequeueOutputBuffer(info, TIMEOUT_US)
                when {
                    outputIndex >= 0 -> {
                        val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        val ptsUs = info.presentationTimeUs
                        if (firstPts < 0) firstPts = ptsUs
                        val relativeUs = ptsUs - firstPts
                        val shouldRender = !eos &&
                            renderedFrames < totalFrames &&
                            relativeUs >= nextPtsUs
                        if (shouldRender) {
                            val latch = CountDownLatch(1)
                            frameLatch.set(latch)
                            decoder.releaseOutputBuffer(outputIndex, true)
                            if (latch.await(1, TimeUnit.SECONDS)) {
                                texture.updateTexImage()
                                renderer.draw(oesTexture, texture, nextPtsUs * 1000L)
                                egl.setPresentationTime(nextPtsUs * 1000L)
                                egl.swapBuffers()
                                drainEncoder(false)
                                renderedFrames++
                                nextPtsUs += frameIntervalUs
                                onProgress(renderedFrames.toFloat() / totalFrames)
                            }
                        } else {
                            decoder.releaseOutputBuffer(outputIndex, false)
                        }
                        if (eos) outputDone = true
                    }
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                }
            }

            if (renderedFrames > 0) {
                drainEncoder(true)
                success = true
            }
        } catch (e: Exception) {
            Log.w(TAG, "normalize failed: ${e.message}", e)
            success = false
        } finally {
            runCatching { renderer?.release() }
            runCatching { egl?.release() }
            runCatching { texture?.release() }
            runCatching { decoderSurface?.release() }
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor?.release() }
            if (!success) runCatching { output.delete() }
        }
        return success
    }

    private fun createOesTexture(): Int {
        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textures[0])
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_MIN_FILTER,
            GLES20.GL_LINEAR,
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_MAG_FILTER,
            GLES20.GL_LINEAR,
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_WRAP_S,
            GLES20.GL_CLAMP_TO_EDGE,
        )
        GLES20.glTexParameteri(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            GLES20.GL_TEXTURE_WRAP_T,
            GLES20.GL_CLAMP_TO_EDGE,
        )
        return textures[0]
    }

    private fun even(value: Int): Int {
        val v = value.coerceAtLeast(2)
        return if (v % 2 == 0) v else v - 1
    }

    private class TextureRenderer(rotation: Int) {
        private val program: Int
        private val positionHandle: Int
        private val texCoordHandle: Int
        private val texMatrixHandle: Int
        private val samplerHandle: Int
        private val rotationHandle: Int
        private val quad: FloatBuffer
        private val texCoords: FloatBuffer
        private val matrix = FloatArray(16)
        private val rotationMatrix = FloatArray(4)

        init {
            program = createProgram(VERTEX_SHADER, FRAGMENT_SHADER)
            positionHandle = GLES20.glGetAttribLocation(program, "aPosition")
            texCoordHandle = GLES20.glGetAttribLocation(program, "aTexCoord")
            texMatrixHandle = GLES20.glGetUniformLocation(program, "uTexMatrix")
            samplerHandle = GLES20.glGetUniformLocation(program, "uTexture")
            rotationHandle = GLES20.glGetUniformLocation(program, "uRotation")
            quad = floatBuffer(
                floatArrayOf(
                    -1f, -1f,
                    1f, -1f,
                    -1f, 1f,
                    1f, 1f,
                )
            )
            texCoords = floatBuffer(
                floatArrayOf(
                    0f, 0f,
                    1f, 0f,
                    0f, 1f,
                    1f, 1f,
                )
            )
            val radians = Math.toRadians(rotation.toDouble())
            val c = cos(radians).toFloat()
            val s = sin(radians).toFloat()
            rotationMatrix[0] = c
            rotationMatrix[1] = s
            rotationMatrix[2] = -s
            rotationMatrix[3] = c
        }

        fun draw(textureId: Int, surfaceTexture: SurfaceTexture, ptsNs: Long) {
            surfaceTexture.getTransformMatrix(matrix)
            GLES20.glUseProgram(program)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
            GLES20.glUniform1i(samplerHandle, 0)
            GLES20.glUniformMatrix4fv(texMatrixHandle, 1, false, matrix, 0)
            GLES20.glUniformMatrix2fv(rotationHandle, 1, false, rotationMatrix, 0)

            quad.position(0)
            GLES20.glVertexAttribPointer(positionHandle, 2, GLES20.GL_FLOAT, false, 0, quad)
            GLES20.glEnableVertexAttribArray(positionHandle)
            texCoords.position(0)
            GLES20.glVertexAttribPointer(texCoordHandle, 2, GLES20.GL_FLOAT, false, 0, texCoords)
            GLES20.glEnableVertexAttribArray(texCoordHandle)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(positionHandle)
            GLES20.glDisableVertexAttribArray(texCoordHandle)
        }

        fun release() {
            GLES20.glDeleteProgram(program)
        }

    }

    private class EglCore {
        private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
        private var context: EGLContext = EGL14.EGL_NO_CONTEXT
        private var surface: EGLSurface = EGL14.EGL_NO_SURFACE

        fun setup(encoderSurface: Surface) {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val version = IntArray(2)
            check(EGL14.eglInitialize(display, version, 0, version, 1))
            val configAttribs = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_NONE,
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            check(
                EGL14.eglChooseConfig(
                    display, configAttribs, 0, configs, 0, 1, count, 0,
                ) && count[0] > 0
            )
            context = EGL14.eglCreateContext(
                display,
                configs[0],
                EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE),
                0,
            )
            surface = EGL14.eglCreateWindowSurface(
                display, configs[0], encoderSurface, intArrayOf(EGL14.EGL_NONE), 0,
            )
            check(EGL14.eglMakeCurrent(display, surface, surface, context))
        }

        fun makeCurrent() {
            EGL14.eglMakeCurrent(display, surface, surface, context)
        }

        fun setPresentationTime(ptsNs: Long) {
            EGLExt.eglPresentationTimeANDROID(display, surface, ptsNs)
        }

        fun swapBuffers(): Boolean = EGL14.eglSwapBuffers(display, surface)

        fun release() {
            EGL14.eglMakeCurrent(
                display,
                EGL14.EGL_NO_SURFACE,
                EGL14.EGL_NO_SURFACE,
                EGL14.EGL_NO_CONTEXT,
            )
            EGL14.eglDestroySurface(display, surface)
            EGL14.eglDestroyContext(display, context)
            EGL14.eglTerminate(display)
        }
    }

    private fun createProgram(vertex: String, fragment: String): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertex)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragment)
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vs)
        GLES20.glAttachShader(program, fs)
        GLES20.glLinkProgram(program)
        val status = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
        check(status[0] == GLES20.GL_TRUE) { "GL program link failed" }
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        return program
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        check(status[0] == GLES20.GL_TRUE) { "GL shader compile failed: ${GLES20.glGetShaderInfoLog(shader)}" }
        return shader
    }

    private fun floatBuffer(values: FloatArray): FloatBuffer =
        ByteBuffer.allocateDirect(values.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(values)
                position(0)
            }

    private const val VERTEX_SHADER = """
        attribute vec4 aPosition;
        attribute vec4 aTexCoord;
        uniform mat4 uTexMatrix;
        uniform mat2 uRotation;
        varying vec2 vTexCoord;
        void main() {
            vec2 uv = aTexCoord.xy - 0.5;
            uv = uRotation * uv + 0.5;
            vTexCoord = (uTexMatrix * vec4(uv, 0.0, 1.0)).xy;
            gl_Position = aPosition;
        }
    """

    private const val FRAGMENT_SHADER = """
        #extension GL_OES_EGL_image_external : require
        precision mediump float;
        uniform samplerExternalOES uTexture;
        varying vec2 vTexCoord;
        void main() {
            gl_FragColor = texture2D(uTexture, vTexCoord);
        }
    """
}

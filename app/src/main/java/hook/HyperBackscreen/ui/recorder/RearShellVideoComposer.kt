package hook.HyperBackscreen.ui.recorder

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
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
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import hook.HyperBackscreen.common.Constants
import java.io.File
import java.io.FileDescriptor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * 把背屏录屏套上外壳：解码原视频，逐帧用 OpenGL 把画面画进外壳的背屏区域，再把外壳图叠在上面，
 * 按原帧时间编码成 H.264。合成方式与系统背屏带壳截图相同：画面在下，外壳透明窗口露出画面。
 * 外壳四周的透明区域填黑色。
 */
internal object RearShellVideoComposer {
    private const val TAG = Constants.LOG_TAG + ":RearShell"
    private const val MIME = MediaFormat.MIMETYPE_VIDEO_AVC
    private const val TIMEOUT_US = 10_000L
    private const val FRAME_WAIT_MS = 2_500L
    private val SCALES = floatArrayOf(1f, 0.9f, 0.8f, 0.75f, 0.66f, 0.5f)

    fun compose(input: File, output: FileDescriptor, shell: RearShellAsset) {
        val shellBitmap = checkNotNull(BitmapFactory.decodeFile(shell.image.path, BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
        })) { "cannot decode ${shell.image}" }
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(input.path)
            val track = (0 until extractor.trackCount).first { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            }
            extractor.selectTrack(track)
            val inputFormat = extractor.getTrackFormat(track)
            val rotation = inputFormat.getInteger(MediaFormat.KEY_ROTATION, 0).mod(360)
            val storedWidth = inputFormat.getInteger(MediaFormat.KEY_WIDTH)
            val storedHeight = inputFormat.getInteger(MediaFormat.KEY_HEIGHT)
            val quarter = rotation == 90 || rotation == 270
            val encoder = chooseEncoder(shell.geometry,
                if (quarter) storedHeight else storedWidth, if (quarter) storedWidth else storedHeight)
            Log.i(TAG, "Compose ${storedWidth}x$storedHeight rot=$rotation into " +
                "${encoder.layout.width}x${encoder.layout.height} with ${encoder.codecName}")
            Transcoder(extractor, inputFormat, encoder, rotation, shellBitmap, output).run()
        } finally {
            extractor.release()
            shellBitmap.recycle()
        }
    }

    /** 外壳尺寸超出编码器能力时按比例缩小，直到有编码器能接受。 */
    private class EncoderChoice(val layout: RearShellLayout, val format: MediaFormat, val codecName: String)

    private fun chooseEncoder(geometry: RearShellGeometry, videoWidth: Int, videoHeight: Int): EncoderChoice {
        val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        for (scale in SCALES) {
            val layout = geometry.layout(videoWidth, videoHeight, scale)
            val format = MediaFormat.createVideoFormat(MIME, layout.width, layout.height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_FRAME_RATE, 60)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            val name = codecs.findEncoderForFormat(format) ?: continue
            val capabilities = checkNotNull(codecs.codecInfos.first { it.name == name }.getCapabilitiesForType(MIME).videoCapabilities)
            format.setInteger(MediaFormat.KEY_BIT_RATE, capabilities.bitrateRange.clamp(layout.width * layout.height * 6))
            return EncoderChoice(layout, format, name)
        }
        error("no encoder for shell size ${geometry.shellWidth}x${geometry.shellHeight}")
    }

    /** 显示坐标（左下、右下、左上、右上）对应的原始纹理坐标，按视频的旋转元数据换算。 */
    internal fun videoTexCoords(rotation: Int): FloatArray {
        val corners = arrayOf(0f to 0f, 1f to 0f, 0f to 1f, 1f to 1f)
        return corners.flatMap { (u, v) ->
            when (rotation) {
                90 -> listOf(1f - v, u)
                180 -> listOf(1f - u, 1f - v)
                270 -> listOf(v, 1f - u)
                else -> listOf(u, v)
            }
        }.toFloatArray()
    }

    private class Transcoder(
        private val extractor: MediaExtractor,
        private val inputFormat: MediaFormat,
        private val choice: EncoderChoice,
        private val rotation: Int,
        private val shellBitmap: Bitmap,
        private val output: FileDescriptor,
    ) {
        private val frameLock = Object()
        private var frameAvailable = false
        private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
        private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
        private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
        private var muxerTrack = -1
        private var muxerStarted = false
        private var writtenFrames = 0

        fun run() {
            val name = choice.codecName
            val encoder = MediaCodec.createByCodecName(name)
            var encoderSurface: Surface? = null
            var decoder: MediaCodec? = null
            var surfaceTexture: SurfaceTexture? = null
            var decoderSurface: Surface? = null
            val callbacks = HandlerThread("RearShellFrames").apply { start() }
            val muxer = MediaMuxer(output, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try {
                encoder.configure(choice.format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                encoderSurface = encoder.createInputSurface()
                setUpEgl(encoderSurface)
                val renderer = Renderer(choice.layout, rotation, shellBitmap)
                surfaceTexture = SurfaceTexture(renderer.videoTexture).apply {
                    setOnFrameAvailableListener({
                        synchronized(frameLock) {
                            frameAvailable = true
                            frameLock.notifyAll()
                        }
                    }, Handler(callbacks.looper))
                }
                decoderSurface = Surface(surfaceTexture)
                decoder = MediaCodec.createDecoderByType(checkNotNull(inputFormat.getString(MediaFormat.KEY_MIME)))
                decoder.configure(inputFormat, decoderSurface, null, 0)
                encoder.start()
                decoder.start()
                loop(decoder, encoder, muxer, surfaceTexture, renderer)
                renderer.release()
                check(muxerStarted && writtenFrames > 0) { "no frames composed" }
                muxer.stop()
                Log.i(TAG, "Composed $writtenFrames frames with $name")
            } finally {
                runCatching { decoder?.stop() }
                decoder?.release()
                runCatching { encoder.stop() }
                encoder.release()
                decoderSurface?.release()
                surfaceTexture?.release()
                releaseEgl()
                encoderSurface?.release()
                muxer.release()
                callbacks.quitSafely()
            }
        }

        private fun loop(decoder: MediaCodec, encoder: MediaCodec, muxer: MediaMuxer,
                         surfaceTexture: SurfaceTexture, renderer: Renderer) {
            val info = MediaCodec.BufferInfo()
            val matrix = FloatArray(16)
            var inputDone = false
            var decoderDone = false
            var encoderDone = false
            while (!encoderDone) {
                if (!inputDone) {
                    val index = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (index >= 0) {
                        val buffer = checkNotNull(decoder.getInputBuffer(index))
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                if (!decoderDone) {
                    val index = decoder.dequeueOutputBuffer(info, TIMEOUT_US)
                    if (index >= 0) {
                        val render = info.size > 0
                        val presentationUs = info.presentationTimeUs
                        val end = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        decoder.releaseOutputBuffer(index, render)
                        if (render) {
                            awaitFrame()
                            surfaceTexture.updateTexImage()
                            surfaceTexture.getTransformMatrix(matrix)
                            renderer.draw(matrix)
                            EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, presentationUs * 1000)
                            check(EGL14.eglSwapBuffers(eglDisplay, eglSurface)) { "eglSwapBuffers failed" }
                        }
                        if (end) {
                            encoder.signalEndOfInputStream()
                            decoderDone = true
                        }
                    }
                }
                encoderDone = drainEncoder(encoder, muxer, info, if (decoderDone) TIMEOUT_US else 0)
            }
        }

        /** 取走编码器当前所有输出；读到流结束返回 true。 */
        private fun drainEncoder(encoder: MediaCodec, muxer: MediaMuxer, info: MediaCodec.BufferInfo, timeoutUs: Long): Boolean {
            while (true) {
                val index = encoder.dequeueOutputBuffer(info, timeoutUs)
                when {
                    index == MediaCodec.INFO_TRY_AGAIN_LATER -> return false
                    index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        check(!muxerStarted) { "encoder format changed twice" }
                        muxerTrack = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                    index >= 0 -> {
                        val buffer = checkNotNull(encoder.getOutputBuffer(index))
                        val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (!config && info.size > 0) {
                            check(muxerStarted) { "encoder output before format" }
                            buffer.position(info.offset).limit(info.offset + info.size)
                            muxer.writeSampleData(muxerTrack, buffer, info)
                            writtenFrames++
                        }
                        encoder.releaseOutputBuffer(index, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true
                    }
                }
            }
        }

        private fun awaitFrame() {
            synchronized(frameLock) {
                val deadline = System.currentTimeMillis() + FRAME_WAIT_MS
                while (!frameAvailable) {
                    val left = deadline - System.currentTimeMillis()
                    check(left > 0) { "decoded frame did not arrive" }
                    frameLock.wait(left)
                }
                frameAvailable = false
            }
        }

        private fun setUpEgl(surface: Surface) {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            check(eglDisplay != EGL14.EGL_NO_DISPLAY) { "no EGL display" }
            val version = IntArray(2)
            check(EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) { "eglInitialize failed" }
            val attributes = intArrayOf(
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL_RECORDABLE_ANDROID, 1,
                EGL14.EGL_NONE,
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            check(EGL14.eglChooseConfig(eglDisplay, attributes, 0, configs, 0, 1, count, 0) && count[0] > 0) {
                "no recordable EGL config"
            }
            val config = checkNotNull(configs[0])
            eglContext = EGL14.eglCreateContext(eglDisplay, config, EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            check(eglContext != EGL14.EGL_NO_CONTEXT) { "eglCreateContext failed" }
            eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
            check(eglSurface != EGL14.EGL_NO_SURFACE) { "eglCreateWindowSurface failed" }
            check(EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) { "eglMakeCurrent failed" }
        }

        private fun releaseEgl() {
            if (eglDisplay == EGL14.EGL_NO_DISPLAY) return
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglSurface)
            if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
            EGL14.eglReleaseThread()
            EGL14.eglTerminate(eglDisplay)
            eglDisplay = EGL14.EGL_NO_DISPLAY
        }
    }

    private const val EGL_RECORDABLE_ANDROID = 0x3142

    /** 两个纹理四边形：视频画进内容区（外部纹理），外壳铺满画面（预乘透明度，叠在视频上）。 */
    private class Renderer(layout: RearShellLayout, rotation: Int, shell: Bitmap) {
        private val videoProgram = program(FRAGMENT_EXTERNAL)
        private val shellProgram = program(FRAGMENT_2D)
        val videoTexture: Int
        private val shellTexture: Int
        private val width = layout.width
        private val height = layout.height
        private val videoVertices = floats(quad(layout.video))
        private val videoCoords = floats(videoTexCoords(rotation))
        private val shellVertices = floats(quad(ShellRect(0f, 0f, layout.width.toFloat(), layout.height.toFloat())))
        // 位图第一行在纹理 t=0：左下角取 (0,1)。
        private val shellCoords = floats(floatArrayOf(0f, 1f, 1f, 1f, 0f, 0f, 1f, 0f))
        private val identity = FloatArray(16).also { android.opengl.Matrix.setIdentityM(it, 0) }

        init {
            val textures = IntArray(2)
            GLES20.glGenTextures(2, textures, 0)
            videoTexture = textures[0]
            shellTexture = textures[1]
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTexture)
            parameters(GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, shellTexture)
            parameters(GLES20.GL_TEXTURE_2D)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, shell, 0)
            checkGl("upload shell")
        }

        fun draw(videoMatrix: FloatArray) {
            GLES20.glViewport(0, 0, width, height)
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            GLES20.glDisable(GLES20.GL_BLEND)
            drawQuad(videoProgram, GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTexture, videoVertices, videoCoords, videoMatrix)
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            drawQuad(shellProgram, GLES20.GL_TEXTURE_2D, shellTexture, shellVertices, shellCoords, identity)
            checkGl("draw")
        }

        fun release() {
            GLES20.glDeleteTextures(2, intArrayOf(videoTexture, shellTexture), 0)
            GLES20.glDeleteProgram(videoProgram)
            GLES20.glDeleteProgram(shellProgram)
        }

        private fun drawQuad(program: Int, target: Int, texture: Int, vertices: FloatBuffer, coords: FloatBuffer, matrix: FloatArray) {
            GLES20.glUseProgram(program)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(target, texture)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uTexture"), 0)
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uTexMatrix"), 1, false, matrix, 0)
            val position = GLES20.glGetAttribLocation(program, "aPosition")
            val texCoord = GLES20.glGetAttribLocation(program, "aTexCoord")
            GLES20.glEnableVertexAttribArray(position)
            GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 0, vertices)
            GLES20.glEnableVertexAttribArray(texCoord)
            GLES20.glVertexAttribPointer(texCoord, 2, GLES20.GL_FLOAT, false, 0, coords)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(position)
            GLES20.glDisableVertexAttribArray(texCoord)
        }

        /** 像素矩形（原点左上）转成 NDC 下的三角形带：左下、右下、左上、右上。 */
        private fun quad(rect: ShellRect): FloatArray {
            val left = rect.left / width * 2f - 1f
            val right = rect.right / width * 2f - 1f
            val top = 1f - rect.top / height * 2f
            val bottom = 1f - rect.bottom / height * 2f
            return floatArrayOf(left, bottom, right, bottom, left, top, right, top)
        }

        private fun parameters(target: Int) {
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        }

        private companion object {
            const val VERTEX = """
                attribute vec4 aPosition;
                attribute vec4 aTexCoord;
                uniform mat4 uTexMatrix;
                varying vec2 vTexCoord;
                void main() {
                    gl_Position = aPosition;
                    vTexCoord = (uTexMatrix * aTexCoord).xy;
                }
            """
            const val FRAGMENT_EXTERNAL = """
                #extension GL_OES_EGL_image_external : require
                precision mediump float;
                varying vec2 vTexCoord;
                uniform samplerExternalOES uTexture;
                void main() { gl_FragColor = texture2D(uTexture, vTexCoord); }
            """
            const val FRAGMENT_2D = """
                precision mediump float;
                varying vec2 vTexCoord;
                uniform sampler2D uTexture;
                void main() { gl_FragColor = texture2D(uTexture, vTexCoord); }
            """

            fun floats(values: FloatArray): FloatBuffer = ByteBuffer.allocateDirect(values.size * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(values).position(0) }

            fun program(fragment: String): Int {
                val program = GLES20.glCreateProgram()
                GLES20.glAttachShader(program, shader(GLES20.GL_VERTEX_SHADER, VERTEX.trimIndent()))
                GLES20.glAttachShader(program, shader(GLES20.GL_FRAGMENT_SHADER, fragment.trimIndent()))
                GLES20.glLinkProgram(program)
                val status = IntArray(1)
                GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
                check(status[0] == GLES20.GL_TRUE) { "link failed: ${GLES20.glGetProgramInfoLog(program)}" }
                return program
            }

            fun shader(type: Int, source: String): Int {
                val shader = GLES20.glCreateShader(type)
                GLES20.glShaderSource(shader, source)
                GLES20.glCompileShader(shader)
                val status = IntArray(1)
                GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
                check(status[0] == GLES20.GL_TRUE) { "compile failed: ${GLES20.glGetShaderInfoLog(shader)}" }
                return shader
            }

            fun checkGl(step: String) {
                val error = GLES20.glGetError()
                check(error == GLES20.GL_NO_ERROR) { "GL error 0x${Integer.toHexString(error)} at $step" }
            }
        }
    }
}

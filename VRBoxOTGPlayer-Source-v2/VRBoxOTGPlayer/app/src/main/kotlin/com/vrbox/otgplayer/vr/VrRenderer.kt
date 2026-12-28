package com.vrbox.otgplayer.vr

import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Handler
import android.os.Looper
import android.view.Surface
import com.vrbox.otgplayer.sensor.Quaternion
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

data class RenderConfig(
    val splitScreen: Boolean,
    val projection: VideoProjection,
    val viewer: ViewerProfile,
    val correctsLens: Boolean,
    val ipdOffsetMm: Float,
)

/**
 * Menggambar video 360° ke layar. Tiga jalur:
 * - Mode Normal: satu viewport penuh.
 * - Split-screen dengan koreksi lensa: kedua mata dirender ke satu tekstur, lalu ditarik ke jala
 *   pra-distorsi [LensGeometry] (tampilan seperti YouTube VR).
 * - Split-screen tanpa koreksi: dua viewport langsung ke layar.
 *
 * @param onSurfaceReady dipanggil di main thread setiap kali Surface baru untuk ExoPlayer tersedia.
 */
class VrRenderer(
    private val screenDensity: ScreenDensity,
    private val headOrientation: () -> Quaternion,
    private val onSurfaceReady: (Surface) -> Unit,
) : GLSurfaceView.Renderer {

    @Volatile
    var config: RenderConfig? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val frameAvailable = AtomicBoolean(false)

    // Melindungi SurfaceTexture dari release() di main thread saat updateTexImage() berjalan.
    private val textureLock = Any()
    private var surfaceTexture: SurfaceTexture? = null
    private var surface: Surface? = null
    private var released = false

    private lateinit var sphereProgram: GlProgram
    private lateinit var lensProgram: GlProgram
    private val sphere = GlMesh(SphereMesh.vertices, SphereMesh.indices, positionSize = 3)
    private var videoTexture = 0
    private var hasVideoFrame = false

    private var width = 0
    private var height = 0
    private var maxTextureSize = 0
    private var framebuffer = 0
    private var framebufferTexture = 0
    private var framebufferWidth = 0
    private var framebufferHeight = 0

    private var geometryKey: List<Any>? = null
    private lateinit var geometry: LensGeometry
    private val lensMeshes = arrayOfNulls<GlMesh>(2)

    private val texMatrix = FloatArray(16)
    private val headMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val projectionMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    override fun onSurfaceCreated(gl: GL10?, eglConfig: EGLConfig?) {
        sphereProgram = GlProgram(Shaders.SPHERE_VERTEX, Shaders.SPHERE_FRAGMENT)
        lensProgram = GlProgram(Shaders.LENS_VERTEX, Shaders.LENS_FRAGMENT)
        sphere.upload()

        // Konteks baru: semua objek GL lama sudah hilang.
        framebuffer = 0
        framebufferTexture = 0
        geometryKey = null
        lensMeshes.fill(null)
        hasVideoFrame = false
        frameAvailable.set(false)

        val ids = IntArray(1)
        GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, ids, 0)
        maxTextureSize = ids[0]
        GLES20.glGenTextures(1, ids, 0)
        videoTexture = ids[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTexture)
        setLinearClamp(GLES11Ext.GL_TEXTURE_EXTERNAL_OES)

        synchronized(textureLock) {
            if (released) return
            surface?.release()
            surfaceTexture?.release()
            val texture = SurfaceTexture(videoTexture).apply {
                setOnFrameAvailableListener({ frameAvailable.set(true) }, mainHandler)
            }
            val newSurface = Surface(texture)
            surfaceTexture = texture
            surface = newSurface
            mainHandler.post { if (!released) onSurfaceReady(newSurface) }
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        this.width = width
        this.height = height
        geometryKey = null
    }

    override fun onDrawFrame(gl: GL10?) {
        updateVideoFrame()
        val config = config
        if (config == null || !hasVideoFrame) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            clear()
            return
        }

        headOrientation().toMatrix(headMatrix)
        Matrix.transposeM(viewMatrix, 0, headMatrix, 0)

        if (!config.splitScreen) {
            drawSingle(config)
        } else {
            updateGeometry(config)
            if (config.correctsLens) drawThroughLenses(config) else drawFlatSplit(config)
        }
    }

    /** Dipanggil dari main thread setelah ExoPlayer dilepas. */
    fun release() = synchronized(textureLock) {
        released = true
        surface?.release()
        surfaceTexture?.release()
        surface = null
        surfaceTexture = null
    }

    private fun updateVideoFrame() = synchronized(textureLock) {
        val texture = surfaceTexture ?: return@synchronized
        if (frameAvailable.getAndSet(false)) {
            texture.updateTexImage()
            texture.getTransformMatrix(texMatrix)
            hasVideoFrame = true
        }
    }

    private fun drawSingle(config: RenderConfig) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        clear()
        GLES20.glViewport(0, 0, width, height)
        val aspect = height / width.toFloat()
        val tanX = if (aspect <= 1f) NORMAL_TAN else NORMAL_TAN / aspect
        val tanY = tanX * aspect
        drawSphere(config, Eye.LEFT, EyeFrustum(tanX, tanX, tanY, tanY))
    }

    private fun drawFlatSplit(config: RenderConfig) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        clear()
        drawBothEyes(config, width, height)
    }

    private fun drawThroughLenses(config: RenderConfig) {
        ensureFramebuffer()
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffer)
        clear()
        drawBothEyes(config, framebufferWidth, framebufferHeight)

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glViewport(0, 0, width, height)
        clear()
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        lensProgram.use()
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, framebufferTexture)
        GLES20.glUniform1i(lensProgram.uniform("uTexture"), 0)
        for (eye in Eye.entries) {
            GLES20.glUniform1f(lensProgram.uniform("uAtlasOffset"), eye.ordinal * 0.5f)
            lensMeshes[eye.ordinal]?.draw(lensProgram)
        }
    }

    /** Viewport separuh kiri untuk mata kiri, separuh kanan untuk mata kanan. */
    private fun drawBothEyes(config: RenderConfig, targetWidth: Int, targetHeight: Int) {
        val half = targetWidth / 2
        for (eye in Eye.entries) {
            GLES20.glViewport(eye.ordinal * half, 0, half, targetHeight)
            drawSphere(config, eye, geometry.frustum(eye))
        }
    }

    private fun drawSphere(config: RenderConfig, eye: Eye, f: EyeFrustum) {
        Matrix.frustumM(
            projectionMatrix, 0,
            -f.left * NEAR, f.right * NEAR, -f.bottom * NEAR, f.top * NEAR, NEAR, FAR,
        )
        Matrix.multiplyMM(mvpMatrix, 0, projectionMatrix, 0, viewMatrix, 0)
        val rect = config.projection.uvRect(eye)

        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glEnable(GLES20.GL_CULL_FACE)
        sphereProgram.use()
        GLES20.glUniformMatrix4fv(sphereProgram.uniform("uMvp"), 1, false, mvpMatrix, 0)
        GLES20.glUniformMatrix4fv(sphereProgram.uniform("uTexMatrix"), 1, false, texMatrix, 0)
        GLES20.glUniform4f(sphereProgram.uniform("uEyeRect"), rect.scaleU, rect.scaleV, rect.offsetU, rect.offsetV)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTexture)
        GLES20.glUniform1i(sphereProgram.uniform("uTexture"), 0)
        sphere.draw(sphereProgram)
    }

    private fun updateGeometry(config: RenderConfig) {
        val key = listOf(config.viewer, config.ipdOffsetMm, config.correctsLens, width, height)
        if (key == geometryKey) return
        geometryKey = key
        geometry = LensGeometry(
            config.viewer,
            config.ipdOffsetMm,
            screenDensity.widthMeters(width),
            screenDensity.heightMeters(height),
        )
        for (eye in Eye.entries) {
            lensMeshes[eye.ordinal]?.delete()
            lensMeshes[eye.ordinal] = if (config.correctsLens) {
                GlMesh(geometry.meshVertices(eye), LensGeometry.meshIndices, positionSize = 2).apply { upload() }
            } else {
                null
            }
        }
    }

    private fun ensureFramebuffer() {
        // Tengah gambar diperbesar oleh jala lensa, jadi render sedikit lebih besar dari layar.
        val wantedWidth = (width * SUPERSAMPLE).toInt().coerceAtMost(minOf(MAX_FRAMEBUFFER, maxTextureSize))
        val wantedHeight = (wantedWidth.toLong() * height / width).toInt()
        if (framebuffer != 0 && framebufferWidth == wantedWidth && framebufferHeight == wantedHeight) return
        if (framebuffer != 0) {
            GLES20.glDeleteFramebuffers(1, intArrayOf(framebuffer), 0)
            GLES20.glDeleteTextures(1, intArrayOf(framebufferTexture), 0)
        }
        framebufferWidth = wantedWidth
        framebufferHeight = wantedHeight

        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        framebufferTexture = ids[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, framebufferTexture)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, framebufferWidth, framebufferHeight, 0,
            GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null,
        )
        setLinearClamp(GLES20.GL_TEXTURE_2D)

        GLES20.glGenFramebuffers(1, ids, 0)
        framebuffer = ids[0]
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffer)
        GLES20.glFramebufferTexture2D(
            GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, framebufferTexture, 0,
        )
    }

    private fun setLinearClamp(target: Int) {
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    }

    private fun clear() {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
    }

    private companion object {
        const val NEAR = 0.1f
        const val FAR = 100f
        const val NORMAL_TAN = 1f // 90 derajat horizontal
        const val SUPERSAMPLE = 1.25f
        const val MAX_FRAMEBUFFER = 2880
    }
}

// SPDX-License-Identifier: Apache-2.0
package io.github.rehaancubess.joyframe.render

import android.opengl.EGL14
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.GLES30
import io.github.rehaancubess.joyframe.render.gl.AndroidGl
import io.github.rehaancubess.joyframe.render.gl.GlSceneBackend
import io.github.rehaancubess.joyframe.render.gl.GlslDialect
import io.github.rehaancubess.joyframe.render.gpu.GpuCamera
import io.github.rehaancubess.joyframe.render.gpu.GpuSceneFrame

/**
 * Renders into a caller-owned GL framebuffer without owning a window or frame clock.
 * Use one thread and the same current context throughout. GL state is not restored.
 * The caller owns all target attachments, color encoding and synchronization.
 */
class ExternalGlRenderer private constructor(
    private val gl: AndroidGl,
    private val backend: GlSceneBackend,
    private val context: EGLContext,
    private val display: EGLDisplay,
) : AutoCloseable {
    private val owner = Thread.currentThread()
    private var closed = false

    companion object {
        fun create(): ExternalGlRenderer {
            val context = EGL14.eglGetCurrentContext()
            val display = EGL14.eglGetCurrentDisplay()
            check(context != EGL14.EGL_NO_CONTEXT && display != EGL14.EGL_NO_DISPLAY) {
                "A current EGL context is required"
            }
            val major = IntArray(1)
            GLES30.glGetIntegerv(GLES30.GL_MAJOR_VERSION, major, 0)
            check(major[0] >= 3) { "OpenGL ES 3 is required" }
            val gl = AndroidGl()
            prepareState()
            val backend = checkNotNull(GlSceneBackend.create(gl, GlslDialect.Es300)) {
                "Joyframe GL initialization failed"
            }
            return ExternalGlRenderer(gl, backend, context, display)
        }

        private fun prepareState() {
            GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
            GLES30.glDisable(GLES30.GL_STENCIL_TEST)
            GLES30.glDisable(GLES30.GL_RASTERIZER_DISCARD)
            GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
            GLES30.glDisable(GLES30.GL_SAMPLE_COVERAGE)
            GLES30.glDisable(GLES30.GL_SAMPLE_ALPHA_TO_COVERAGE)
            GLES30.glColorMask(true, true, true, true)
            GLES30.glDepthMask(true)
            GLES30.glClearDepthf(1f)
            GLES30.glDepthRangef(0f, 1f)
            GLES30.glBlendEquation(GLES30.GL_FUNC_ADD)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindBuffer(GLES30.GL_PIXEL_UNPACK_BUFFER, 0)
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ROW_LENGTH, 0)
            GLES30.glPixelStorei(GLES30.GL_UNPACK_SKIP_ROWS, 0)
            GLES30.glPixelStorei(GLES30.GL_UNPACK_SKIP_PIXELS, 0)
            GLES30.glBindSampler(0, 0)
            GLES30.glBindSampler(1, 0)
        }
    }

    private fun checkContext() {
        check(Thread.currentThread() === owner) { "Use the renderer on its owning thread" }
        check(EGL14.eglGetCurrentContext() == context && EGL14.eglGetCurrentDisplay() == display) {
            "The renderer's original context must be current"
        }
    }

    /** Clears and draws the full framebuffer. A nonzero name must already exist and be complete. */
    fun render(
        frame: GpuSceneFrame,
        framebuffer: Int,
        width: Int,
        height: Int,
        camera: GpuCamera = frame.camera,
        frustum: PerspectiveFrustum? = null,
    ) {
        check(!closed) { "Renderer is closed" }
        checkContext()
        require(width > 0 && height > 0) { "Target dimensions must be positive" }
        require(framebuffer == 0 || GLES30.glIsFramebuffer(framebuffer)) { "Unknown framebuffer" }
        gl.bindFramebuffer(framebuffer)
        require(gl.framebufferComplete()) { "Framebuffer is incomplete" }
        prepareState()
        backend.render(frame, width, height, framebuffer, camera = camera, frustum = frustum)
    }

    override fun close() {
        if (closed) return
        checkContext()
        closed = true
        backend.dispose()
    }
}

// SPDX-License-Identifier: Apache-2.0
package io.github.rehaancubess.joyframe.render

import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL33C
import org.lwjgl.opengl.GLCapabilities
import io.github.rehaancubess.joyframe.render.gl.LwjglGl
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
    private val gl: LwjglGl,
    private val backend: GlSceneBackend,
    private val capabilities: GLCapabilities,
) : AutoCloseable {
    private val owner = Thread.currentThread()
    private var closed = false

    companion object {
        fun create(): ExternalGlRenderer {
            val capabilities = GL.getCapabilities()
            check(capabilities.OpenGL33 && GL33C.glGetString(GL33C.GL_VERSION) != null) {
                "A current OpenGL 3.3 context with initialized LWJGL capabilities is required"
            }
            val gl = LwjglGl()
            try {
                prepareState()
                val backend = checkNotNull(GlSceneBackend.create(gl, GlslDialect.Core330)) {
                    "Joyframe GL initialization failed"
                }
                return ExternalGlRenderer(gl, backend, capabilities)
            } catch (failure: Throwable) {
                gl.dispose()
                throw failure
            }
        }

        private fun prepareState() {
            GL33C.glDisable(GL33C.GL_SCISSOR_TEST)
            GL33C.glDisable(GL33C.GL_STENCIL_TEST)
            GL33C.glDisable(GL33C.GL_RASTERIZER_DISCARD)
            GL33C.glDisable(GL33C.GL_POLYGON_OFFSET_FILL)
            GL33C.glDisable(GL33C.GL_SAMPLE_COVERAGE)
            GL33C.glDisable(GL33C.GL_SAMPLE_ALPHA_TO_COVERAGE)
            GL33C.glColorMask(true, true, true, true)
            GL33C.glDepthMask(true)
            GL33C.glClearDepth(1.0)
            GL33C.glDepthRange(0.0, 1.0)
            GL33C.glBlendEquation(GL33C.GL_FUNC_ADD)
            GL33C.glPolygonMode(GL33C.GL_FRONT_AND_BACK, GL33C.GL_FILL)
            GL33C.glActiveTexture(GL33C.GL_TEXTURE0)
            GL33C.glBindBuffer(GL33C.GL_PIXEL_UNPACK_BUFFER, 0)
            GL33C.glPixelStorei(GL33C.GL_UNPACK_ALIGNMENT, 1)
            GL33C.glPixelStorei(GL33C.GL_UNPACK_ROW_LENGTH, 0)
            GL33C.glPixelStorei(GL33C.GL_UNPACK_SKIP_ROWS, 0)
            GL33C.glPixelStorei(GL33C.GL_UNPACK_SKIP_PIXELS, 0)
            GL33C.glBindSampler(0, 0)
            GL33C.glBindSampler(1, 0)
        }
    }

    private fun checkContext() {
        check(Thread.currentThread() === owner) { "Use the renderer on its owning thread" }
        check(GL.getCapabilities() === capabilities && GL33C.glGetString(GL33C.GL_VERSION) != null) {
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
        require(framebuffer == 0 || GL33C.glIsFramebuffer(framebuffer)) { "Unknown framebuffer" }
        gl.bindFramebuffer(framebuffer)
        require(gl.framebufferComplete()) { "Framebuffer is incomplete" }
        prepareState()
        backend.render(frame, width, height, framebuffer, camera = camera, frustum = frustum)
    }

    override fun close() {
        if (closed) return
        checkContext()
        closed = true
        try {
            backend.dispose()
        } finally {
            gl.dispose()
        }
    }
}

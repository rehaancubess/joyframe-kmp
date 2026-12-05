// SPDX-License-Identifier: Apache-2.0
package io.github.rehaancubess.joyframe.render

import io.github.rehaancubess.joyframe.render.gpu.GpuCamera
import io.github.rehaancubess.joyframe.render.gpu.GpuSceneAssets
import io.github.rehaancubess.joyframe.render.gpu.GpuSceneFrame
import io.github.rehaancubess.joyframe.render.gpu.SceneEnvironment
import io.github.rehaancubess.joyframe.render.gpu.ModelPart
import io.github.rehaancubess.joyframe.render.gpu.Transform3D
import io.github.rehaancubess.joyframe.render.gpu.DirectionalLight
import io.github.rehaancubess.joyframe.render.math.Vec3
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.opengl.GL
import org.lwjgl.opengl.GL33C.*
import java.nio.ByteBuffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ExternalGlRendererTest {
    // Requires a real desktop context. Opt in with JOYFRAME_EXTERNAL_GL_TEST=1.
    @Test
    fun callerTargetsAndLifecycle() {
        if (System.getenv("JOYFRAME_EXTERNAL_GL_TEST") != "1") return
        check(glfwInit())
        var window = 0L
        try {
            glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE)
            glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3)
            glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 3)
            glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE)
            glfwWindowHint(GLFW_OPENGL_FORWARD_COMPAT, GLFW_TRUE)
            window = glfwCreateWindow(64, 64, "External GL test", 0L, 0L)
            check(window != 0L)
            glfwMakeContextCurrent(window)
            GL.createCapabilities()
            val color = glGenTextures()
            val depth = glGenRenderbuffers()
            val fbo = glGenFramebuffers()
            try {
                glBindTexture(GL_TEXTURE_2D, color)
                glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, 64, 64, 0, GL_RGBA, GL_UNSIGNED_BYTE, null as ByteBuffer?)
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
                glBindRenderbuffer(GL_RENDERBUFFER, depth)
                glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT24, 64, 64)
                glBindFramebuffer(GL_FRAMEBUFFER, fbo)
                glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, color, 0)
                glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, depth)
                assertEquals(GL_FRAMEBUFFER_COMPLETE, glCheckFramebufferStatus(GL_FRAMEBUFFER))
                val camera = GpuCamera(Vec3.ZERO, Vec3(0f, 0f, -1f), verticalFovDegrees = 60f, nearPlane = 1f, farPlane = 100f)
                val frame = GpuSceneFrame(
                    GpuSceneAssets("external-test", emptyMap(), emptyMap(), emptyMap()),
                    camera, SceneEnvironment(), emptyList(), emptyList(), 0L, 0f,
                )
                val renderer = ExternalGlRenderer.create()
                try {
                    assertFailsWith<IllegalArgumentException> { renderer.render(frame, fbo, 0, 64) }
                    val incomplete = glGenFramebuffers()
                    try {
                        glBindFramebuffer(GL_FRAMEBUFFER, incomplete)
                        assertFailsWith<IllegalArgumentException> { renderer.render(frame, incomplete, 64, 64) }
                    } finally {
                        glDeleteFramebuffers(incomplete)
                    }
                    fun pixel(): List<Int> {
                        val bytes = ByteBuffer.allocateDirect(4)
                        glReadPixels(32, 32, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, bytes)
                        return (0..3).map { bytes.get(it).toInt() and 255 }
                    }
                    renderer.render(frame, fbo, 64, 64)
                    val originalSky = pixel()
                    glEnable(GL_SCISSOR_TEST)
                    glScissor(0, 0, 1, 1)
                    glColorMask(false, false, false, false)
                    renderer.render(frame, fbo, 64, 64, camera, PerspectiveFrustum(-1f, 1f, -1f, 0.2f, 0.05f, 100f))
                    val low = pixel()
                    renderer.render(frame, fbo, 64, 64, camera, PerspectiveFrustum(-1f, 1f, 0.5f, 1.5f, 0.05f, 100f))
                    val high = pixel()
                    assertEquals(255, low[3])
                    assertEquals(255, high[3])
                    assertTrue(low != high)
                    // Switching back must restore the original symmetric sky path.
                    renderer.render(frame, fbo, 64, 64)
                    assertEquals(originalSky, pixel())

                    // Real static geometry closer than the original camera's near plane.
                    val assets = sceneAssets("external-geometry") {
                        material("red", 0xffff0000.toInt())
                        box("box", Vec3(0.16f, 0.16f, 0.08f), "red")
                        model("box", ModelPart("box"))
                    }
                    val geometry = assets.frame(camera, 0f, lights = listOf(
                        DirectionalLight(Vec3(0f, -1f, -1f))
                    )) {
                        instance("near-box", "box", Transform3D(Vec3(0f, 0f, -0.5f)))
                    }
                    fun red(p: List<Int>) = p[0] > p[1] + 20 && p[0] > p[2] + 20
                    val left = PerspectiveFrustum(-0.5f, 0.5f, -0.5f, 0.5f, 0.05f, 100f)
                    renderer.render(geometry, fbo, 64, 64)
                    assertTrue(!red(pixel()), "Legacy near plane still clips the box")
                    renderer.render(geometry, fbo, 64, 64, camera, left)
                    val leftPixel = pixel()
                    assertTrue(red(leftPixel), "Explicit near plane draws the box")

                    // A different target size and off-center view, with the same assets/frame.
                    val rightFbo = glGenFramebuffers()
                    val rightColor = glGenTextures()
                    val rightDepth = glGenRenderbuffers()
                    try {
                        glBindTexture(GL_TEXTURE_2D, rightColor)
                        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, 80, 48, 0, GL_RGBA,
                            GL_UNSIGNED_BYTE, null as ByteBuffer?)
                        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
                        glBindRenderbuffer(GL_RENDERBUFFER, rightDepth)
                        glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT24, 80, 48)
                        glBindFramebuffer(GL_FRAMEBUFFER, rightFbo)
                        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, rightColor, 0)
                        glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, rightDepth)
                        assertEquals(GL_FRAMEBUFFER_COMPLETE, glCheckFramebufferStatus(GL_FRAMEBUFFER))
                        val right = PerspectiveFrustum(-1f, 0f, -0.5f, 0.5f, 0.05f, 100f)
                        val eye = Vec3(0.25f, 0f, 0f)
                        val eyeCamera = camera.copy(eye = eye, target = eye + Vec3(0f, 0f, -1f))
                        fun rightPixel(): List<Int> {
                            val bytes = ByteBuffer.allocateDirect(4)
                            glReadPixels(40, 24, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, bytes)
                            return (0..3).map { bytes.get(it).toInt() and 255 }
                        }
                        renderer.render(geometry, rightFbo, 80, 48, camera, right)
                        assertTrue(!red(rightPixel()), "Off-center projection shifts the box away from center")
                        renderer.render(geometry, rightFbo, 80, 48, eyeCamera, right)
                        assertTrue(red(rightPixel()), "Override eye position restores the box to center")
                        glBindFramebuffer(GL_FRAMEBUFFER, fbo)
                        assertEquals(leftPixel, pixel(), "Rendering the second target must not change the first")
                    } finally {
                        glDeleteFramebuffers(rightFbo)
                        glDeleteRenderbuffers(rightDepth)
                        glDeleteTextures(rightColor)
                    }
                    assertEquals(GL_NO_ERROR, glGetError())
                } finally {
                    renderer.close()
                }
                renderer.close()
                assertFailsWith<IllegalStateException> { renderer.render(frame, fbo, 64, 64) }
                assertTrue(glIsFramebuffer(fbo))
                assertTrue(glIsTexture(color))
                assertTrue(glIsRenderbuffer(depth))
                glBindFramebuffer(GL_FRAMEBUFFER, fbo)
                assertEquals(GL_FRAMEBUFFER_COMPLETE, glCheckFramebufferStatus(GL_FRAMEBUFFER))
            } finally {
                glDeleteFramebuffers(fbo)
                glDeleteRenderbuffers(depth)
                glDeleteTextures(color)
            }
        } finally {
            if (window != 0L) {
                GL.setCapabilities(null)
                glfwDestroyWindow(window)
            }
            glfwTerminate()
        }
    }
}

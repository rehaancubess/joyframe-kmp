// SPDX-License-Identifier: Apache-2.0
package io.github.rehaancubess.joyframe

import io.github.rehaancubess.joyframe.render.PerspectiveFrustum
import io.github.rehaancubess.joyframe.render.math.DepthRange
import io.github.rehaancubess.joyframe.render.math.Mat
import io.github.rehaancubess.joyframe.render.math.Vec3
import kotlin.math.tan
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ExternalProjectionTest {
    private fun matrix(f: PerspectiveFrustum) = FloatArray(Mat.SIZE).also {
        Mat.perspectiveFrustum(f, it)
    }

    private fun ndc(m: FloatArray, x: Float, y: Float, z: Float): FloatArray =
        FloatArray(3) { row -> (m[row] * x + m[4 + row] * y + m[8 + row] * z + m[12 + row]) / -z }

    @Test
    fun asymmetricEdgesAndDepth() {
        val f = PerspectiveFrustum(-0.8f, 1.2f, -0.5f, 0.9f, 0.05f, 100f)
        val m = matrix(f)
        for ((sx, x) in listOf(-1f to f.leftTan, 1f to f.rightTan)) {
            for ((sy, y) in listOf(-1f to f.bottomTan, 1f to f.topTan)) {
                val point = ndc(m, x * f.nearPlane, y * f.nearPlane, -f.nearPlane)
                assertEquals(sx, point[0], 1e-5f)
                assertEquals(sy, point[1], 1e-5f)
                assertEquals(-1f, point[2], 1e-5f)
            }
        }
        assertEquals(1f, ndc(m, 0f, 0f, -f.farPlane)[2], 1e-5f)
        assertTrue(ndc(m, 0f, 0f, -f.nearPlane)[0] < 0f)
    }

    @Test
    fun symmetricProjectionMatchesExisting() {
        for (aspect in listOf(0.5f, 1f, 1.8f)) {
            for (fov in listOf(35f, 60f, 100f)) {
                val v = tan(fov * 0.5f * (3.1415927f / 180f))
                val h = v * aspect
                val expected = FloatArray(Mat.SIZE)
                Mat.perspective(fov, aspect, 1f, 500f, DepthRange.NegativeOneToOne, expected)
                val actual = matrix(PerspectiveFrustum(-h, h, -v, v, 1f, 500f))
                for (i in actual.indices) assertEquals(expected[i], actual[i], 1e-5f)
            }
        }
    }

    @Test
    fun skyRaySlopesMatchProjection() {
        val f = PerspectiveFrustum(0.2f, 1.3f, -0.8f, -0.1f, 0.05f, 100f)
        val m = matrix(f)
        for (x in listOf(-1f, 0f, 1f)) {
            for (y in listOf(-1f, 0f, 1f)) {
                val sx = f.leftTan + (f.rightTan - f.leftTan) * (x * 0.5f + 0.5f)
                val sy = f.bottomTan + (f.topTan - f.bottomTan) * (y * 0.5f + 0.5f)
                val point = ndc(m, sx, sy, -1f)
                assertEquals(x, point[0], 1e-5f)
                assertEquals(y, point[1], 1e-5f)
            }
        }
    }

    @Test
    fun translatedAndRolledViewUsesTheSameRayBasis() {
        val eye = Vec3(4f, 3f, 2f)
        val forward = Vec3(0.4f, 0.3f, -1f).normalized()
        val up = Vec3(0.3f, 1f, 0.2f)
        val view = FloatArray(Mat.SIZE)
        Mat.lookAt(eye, eye + forward, up, view)
        val right = Vec3(view[0], view[4], view[8])
        val viewUp = Vec3(view[1], view[5], view[9])
        val viewForward = Vec3(-view[2], -view[6], -view[10])
        val f = PerspectiveFrustum(-0.8f, 1.2f, -0.5f, 0.9f, 0.05f, 100f)
        val vp = FloatArray(Mat.SIZE)
        Mat.multiply(matrix(f), view, vp)
        fun project(point: Vec3): FloatArray {
            val clip = FloatArray(4) { row ->
                vp[row] * point.x + vp[4 + row] * point.y + vp[8 + row] * point.z + vp[12 + row]
            }
            return FloatArray(3) { clip[it] / clip[3] }
        }
        for ((nx, sx) in listOf(-1f to f.leftTan, 1f to f.rightTan)) {
            for ((ny, sy) in listOf(-1f to f.bottomTan, 1f to f.topTan)) {
                val ray = viewForward + right * sx + viewUp * sy
                val result = project(eye + ray * 3f)
                assertEquals(nx, result[0], 1e-5f)
                assertEquals(ny, result[1], 1e-5f)
            }
        }
    }

    @Test
    fun invalidFrustaFail() {
        val f = PerspectiveFrustum(-1f, 1f, -1f, 1f, 0.05f, 100f)
        assertFailsWith<IllegalArgumentException> { f.copy(leftTan = Float.NaN) }
        assertFailsWith<IllegalArgumentException> { f.copy(topTan = Float.POSITIVE_INFINITY) }
        assertFailsWith<IllegalArgumentException> { f.copy(leftTan = 1f) }
        assertFailsWith<IllegalArgumentException> { f.copy(topTan = -2f) }
        assertFailsWith<IllegalArgumentException> { f.copy(nearPlane = 0f) }
        assertFailsWith<IllegalArgumentException> { f.copy(farPlane = f.nearPlane) }
        assertFailsWith<IllegalArgumentException> { matrix(f.copy(leftTan = 0f, rightTan = Float.MIN_VALUE)) }
        // A rounded depth coefficient of -1 would lose the requested finite far plane.
        assertFailsWith<IllegalArgumentException> { matrix(f.copy(farPlane = 1e8f)) }
        assertFailsWith<IllegalArgumentException> {
            matrix(f.copy(nearPlane = Float.MAX_VALUE / 2f, farPlane = Float.MAX_VALUE))
        }
    }
}

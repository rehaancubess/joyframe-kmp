// SPDX-License-Identifier: Apache-2.0
package io.github.rehaancubess.joyframe.render

/** Signed view-space angle tangents, looking down -Z; clip distances in scene units. */
data class PerspectiveFrustum(
    val leftTan: Float,
    val rightTan: Float,
    val bottomTan: Float,
    val topTan: Float,
    val nearPlane: Float,
    val farPlane: Float,
) {
    init {
        require(leftTan.isFinite() && rightTan.isFinite() && bottomTan.isFinite() && topTan.isFinite())
        require(leftTan < rightTan && bottomTan < topTan)
        require(nearPlane.isFinite() && farPlane.isFinite() && nearPlane > 0f && farPlane > nearPlane)
    }
}

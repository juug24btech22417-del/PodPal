package com.podpal.ui

import com.podpal.core.PodColors
import com.podpal.core.PodModel
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Procedural 3D triangle-mesh generator for AirPods, AirPods Pro, Charging
 * Cases, and AirPods Max. Outputs interleaved vertex data:
 * [x, y, z, nx, ny, nz, r, g, b, shininess].
 */
object AirPods3dMesh {

    const val FLOATS_PER_VERTEX = 10

    enum class FormFactor { GEN1_2, GEN3_4, PRO, MAX }

    fun formFactorFor(model: PodModel?): FormFactor = when {
        model?.isSingleHeadset == true -> FormFactor.MAX
        model?.id == 0x0220 || model?.id == 0x0F20 -> FormFactor.GEN1_2
        model?.id == 0x1320 || model?.id == 0x1920 || model?.id == 0x1B20 -> FormFactor.GEN3_4
        else -> FormFactor.PRO
    }

    /** Builds the complete 3D showcase scene centered around the origin. */
    fun buildScene(
        form: FormFactor,
        colorCode: Int,
        lidOpen: Boolean,
        caseCharging: Boolean,
    ): FloatArray {
        val b = MeshBuilder()
        if (form == FormFactor.MAX) {
            val tint = PodColors.tintFor(colorCode)
            val cupRgb = if (tint != null) {
                Triple(
                    ((tint shr 16) and 0xFF) / 255f,
                    ((tint shr 8) and 0xFF) / 255f,
                    (tint and 0xFF) / 255f,
                )
            } else {
                Triple(0.87f, 0.88f, 0.90f) // Silver aluminum
            }
            val cushionRgb = Triple(
                cupRgb.first * 0.94f + 0.04f,
                cupRgb.second * 0.94f + 0.04f,
                cupRgb.third * 0.94f + 0.04f,
            )
            addHeadphones(b, cupRgb, cushionRgb)
            return b.toFloatArray()
        }

        val hasTip = form == FormFactor.PRO
        val shortStem = form == FormFactor.PRO || form == FormFactor.GEN3_4
        val wideCase = form != FormFactor.GEN1_2

        // Left bud on the left, Right bud in the middle-left, Case on the right
        addEarbud(b, isLeft = true, hasTip = hasTip, shortStem = shortStem, ox = -1.18f, oy = 0.02f, oz = 0.14f)
        addEarbud(b, isLeft = false, hasTip = hasTip, shortStem = shortStem, ox = -0.34f, oy = 0.02f, oz = 0.14f)
        addCase(b, wide = wideCase, lidOpen = lidOpen, charging = caseCharging, ox = 0.84f, oy = -0.06f, oz = -0.06f)
        return b.toFloatArray()
    }

    private fun addEarbud(
        b: MeshBuilder,
        isLeft: Boolean,
        hasTip: Boolean,
        shortStem: Boolean,
        ox: Float,
        oy: Float,
        oz: Float,
    ) {
        val side = if (isLeft) 1f else -1f
        val white = Triple(0.97f, 0.97f, 0.98f)
        val silicone = Triple(0.93f, 0.94f, 0.96f)
        val meshDark = Triple(0.14f, 0.15f, 0.17f)
        val chrome = Triple(0.80f, 0.82f, 0.86f)

        val stemLen = if (shortStem) 0.72f else 1.02f
        val headY = oy + 0.34f
        val headX = ox + side * 0.06f

        // Main acoustic head (tilted sculpted ellipsoid)
        b.addEllipsoid(
            cx = headX, cy = headY, cz = oz,
            rx = 0.25f, ry = 0.27f, rz = 0.28f,
            rotZDeg = side * -18f,
            rotYDeg = side * 22f,
            color = white, shininess = 96f,
            uSteps = 24, vSteps = 16,
        )

        // Inner nozzle / ear-tip facing inward toward the ear
        val tipX = headX + side * 0.20f
        val tipY = headY - 0.03f
        val tipZ = oz + 0.10f
        if (hasTip) {
            // Silicone dome ear tip
            b.addEllipsoid(
                cx = tipX + side * 0.09f, cy = tipY - 0.01f, cz = tipZ + 0.03f,
                rx = 0.14f, ry = 0.16f, rz = 0.15f,
                rotZDeg = side * -24f,
                rotYDeg = side * 25f,
                color = silicone, shininess = 20f,
                uSteps = 20, vSteps = 14,
            )
            // Dark acoustic nozzle grille inside tip
            b.addEllipsoid(
                cx = tipX + side * 0.17f, cy = tipY - 0.02f, cz = tipZ + 0.05f,
                rx = 0.055f, ry = 0.075f, rz = 0.075f,
                rotZDeg = side * -24f,
                rotYDeg = side * 25f,
                color = meshDark, shininess = 12f,
                uSteps = 14, vSteps = 10,
            )
        } else {
            // Open-fit speaker mesh
            b.addEllipsoid(
                cx = tipX, cy = tipY, cz = tipZ,
                rx = 0.06f, ry = 0.10f, rz = 0.08f,
                rotZDeg = side * -18f,
                rotYDeg = side * 22f,
                color = meshDark, shininess = 12f,
                uSteps = 14, vSteps = 10,
            )
        }

        // Outer black acoustic vent pill
        b.addEllipsoid(
            cx = headX - side * 0.16f, cy = headY + 0.05f, cz = oz - 0.11f,
            rx = 0.045f, ry = 0.075f, rz = 0.045f,
            rotZDeg = side * -12f,
            color = meshDark, shininess = 18f,
            uSteps = 12, vSteps = 8,
        )

        // Tapered stem angled slightly inward/downward
        val stemTopY = headY - 0.14f
        val stemBotY = stemTopY - stemLen
        b.addCylinder(
            x0 = ox, y0 = stemTopY, z0 = oz - 0.02f,
            x1 = ox - side * 0.06f, y1 = stemBotY, z1 = oz - 0.04f,
            r0 = 0.092f, r1 = 0.074f,
            color = white, shininess = 96f,
            segments = 20,
        )

        // Metallic charging contact ring at bottom of stem
        b.addCylinder(
            x0 = ox - side * 0.058f, y0 = stemBotY + 0.05f, z0 = oz - 0.039f,
            x1 = ox - side * 0.064f, y1 = stemBotY - 0.02f, z1 = oz - 0.041f,
            r0 = 0.075f, r1 = 0.060f,
            color = chrome, shininess = 128f,
            segments = 20,
        )
    }

    private fun addCase(
        b: MeshBuilder,
        wide: Boolean,
        lidOpen: Boolean,
        charging: Boolean,
        ox: Float,
        oy: Float,
        oz: Float,
    ) {
        val white = Triple(0.96f, 0.96f, 0.98f)
        val innerCavity = Triple(0.86f, 0.87f, 0.90f)
        val chrome = Triple(0.76f, 0.78f, 0.82f)
        val ledColor = if (charging) Triple(1.0f, 0.62f, 0.12f) else Triple(0.20f, 0.85f, 0.40f)

        val w = if (wide) 0.72f else 0.50f
        val h = if (wide) 0.46f else 0.56f
        val d = 0.27f

        // Lower case body (superellipsoid)
        b.addSuperellipsoid(
            cx = ox, cy = oy - 0.14f, cz = oz,
            rx = w, ry = h, rz = d,
            power = 0.42f,
            color = white, shininess = 96f,
            uSteps = 28, vSteps = 20,
        )

        // Top rim / inner recess when lid is open
        if (lidOpen) {
            b.addSuperellipsoid(
                cx = ox, cy = oy + h - 0.16f, cz = oz,
                rx = w * 0.84f, ry = 0.06f, rz = d * 0.78f,
                power = 0.55f,
                color = innerCavity, shininess = 32f,
                uSteps = 20, vSteps = 10,
            )
            // Open lid hinged at the back edge and tilted back ~98 deg
            val lidH = if (wide) 0.19f else 0.18f
            b.addSuperellipsoid(
                cx = ox,
                cy = oy + h - 0.14f + lidH * 1.45f,
                cz = oz - d * 1.12f,
                rx = w * 0.98f,
                ry = lidH,
                rz = d * 0.96f,
                power = 0.45f,
                rotXDeg = -78f,
                color = white, shininess = 96f,
                uSteps = 24, vSteps = 16,
            )
        } else {
            // Closed lid sitting flush on top
            b.addSuperellipsoid(
                cx = ox, cy = oy + h * 0.72f - 0.14f, cz = oz,
                rx = w * 0.99f, ry = 0.18f, rz = d * 0.99f,
                power = 0.42f,
                color = white, shininess = 96f,
                uSteps = 24, vSteps = 14,
            )
        }

        // Metallic rear hinge bar
        b.addCylinder(
            x0 = ox - w * 0.52f, y0 = oy + h - 0.18f, z0 = oz - d * 0.95f,
            x1 = ox + w * 0.52f, y1 = oy + h - 0.18f, z1 = oz - d * 0.95f,
            r0 = 0.042f, r1 = 0.042f,
            color = chrome, shininess = 128f,
            segments = 14,
        )

        // Front status LED dot
        b.addEllipsoid(
            cx = ox, cy = oy - 0.02f, cz = oz + d * 0.98f,
            rx = 0.036f, ry = 0.036f, rz = 0.02f,
            color = ledColor, shininess = 40f,
            uSteps = 12, vSteps = 8,
        )
    }

    private fun addHeadphones(
        b: MeshBuilder,
        cupRgb: Triple<Float, Float, Float>,
        cushionRgb: Triple<Float, Float, Float>,
    ) {
        val steel = Triple(0.84f, 0.86f, 0.90f)
        val canopyMesh = Triple(
            cupRgb.first * 0.90f + 0.06f,
            cupRgb.second * 0.90f + 0.06f,
            cupRgb.third * 0.90f + 0.06f,
        )

        // Left & Right anodized aluminum earcups + plush cushions
        for (side in listOf(-1f, 1f)) {
            val cupX = side * 0.72f
            val cupY = -0.34f
            // Outer anodized aluminum shell
            b.addSuperellipsoid(
                cx = cupX, cy = cupY, cz = 0f,
                rx = 0.18f, ry = 0.44f, rz = 0.34f,
                power = 0.48f,
                rotZDeg = side * -10f,
                color = cupRgb, shininess = 84f,
                uSteps = 26, vSteps = 18,
            )
            // Inner knit ear cushion
            b.addSuperellipsoid(
                cx = cupX - side * 0.14f, cy = cupY, cz = 0f,
                rx = 0.13f, ry = 0.40f, rz = 0.31f,
                power = 0.55f,
                rotZDeg = side * -10f,
                color = cushionRgb, shininess = 14f,
                uSteps = 24, vSteps = 16,
            )
            // Stainless steel telescoping arm connecting cup to headband
            b.addCylinder(
                x0 = cupX + side * 0.02f, y0 = cupY + 0.38f, z0 = 0f,
                x1 = side * 0.66f, y1 = 0.42f, z1 = 0f,
                r0 = 0.042f, r1 = 0.042f,
                color = steel, shininess = 128f,
                segments = 16,
            )
        }

        // Digital Crown on the right earcup
        b.addCylinder(
            x0 = 0.72f + 0.12f, y0 = -0.02f, z0 = -0.14f,
            x1 = 0.72f + 0.21f, y1 = 0.02f, z1 = -0.14f,
            r0 = 0.065f, r1 = 0.065f,
            color = steel, shininess = 128f,
            segments = 16,
        )

        // Curved headband arch (smooth 3D tube along parabolic/elliptic arch)
        val archSteps = 28
        var prevX = -0.66f
        var prevY = 0.40f
        for (i in 1..archSteps) {
            val t = i.toFloat() / archSteps
            val angle = PI.toFloat() * (1f - t)
            val x = 0.66f * cos(angle)
            val y = 0.40f + 0.58f * sin(angle)
            val isCanopy = t in 0.2f..0.8f
            b.addCylinder(
                x0 = prevX, y0 = prevY, z0 = 0f,
                x1 = x, y1 = y, z1 = 0f,
                r0 = if (isCanopy) 0.088f else 0.056f,
                r1 = if (isCanopy) 0.088f else 0.056f,
                color = if (isCanopy) canopyMesh else steel,
                shininess = if (isCanopy) 22f else 110f,
                segments = 14,
            )
            prevX = x
            prevY = y
        }
    }

    private class MeshBuilder {
        private val data = ArrayList<Float>(16_384)

        fun toFloatArray(): FloatArray = data.toFloatArray()

        fun addEllipsoid(
            cx: Float,
            cy: Float,
            cz: Float,
            rx: Float,
            ry: Float,
            rz: Float,
            rotXDeg: Float = 0f,
            rotYDeg: Float = 0f,
            rotZDeg: Float = 0f,
            color: Triple<Float, Float, Float>,
            shininess: Float,
            uSteps: Int,
            vSteps: Int,
        ) = addSuperellipsoid(
            cx, cy, cz, rx, ry, rz,
            power = 1.0f,
            rotXDeg = rotXDeg, rotYDeg = rotYDeg, rotZDeg = rotZDeg,
            color = color, shininess = shininess,
            uSteps = uSteps, vSteps = vSteps,
        )

        fun addSuperellipsoid(
            cx: Float,
            cy: Float,
            cz: Float,
            rx: Float,
            ry: Float,
            rz: Float,
            power: Float,
            rotXDeg: Float = 0f,
            rotYDeg: Float = 0f,
            rotZDeg: Float = 0f,
            color: Triple<Float, Float, Float>,
            shininess: Float,
            uSteps: Int,
            vSteps: Int,
        ) {
            val ax = Math.toRadians(rotXDeg.toDouble()).toFloat()
            val ay = Math.toRadians(rotYDeg.toDouble()).toFloat()
            val az = Math.toRadians(rotZDeg.toDouble()).toFloat()

            fun spow(v: Float, p: Float): Float = sign(v) * abs(v).pow(p)

            fun point(u: Float, v: Float): Pair<FloatArray, FloatArray> {
                val cu = cos(u)
                val su = sin(u)
                val cv = cos(v)
                val sv = sin(v)
                val lx = rx * spow(cv, power) * spow(cu, power)
                val ly = ry * spow(sv, power)
                val lz = rz * spow(cv, power) * spow(su, power)

                val nx0 = spow(cv, 2f - power) * spow(cu, 2f - power) / rx
                val ny0 = spow(sv, 2f - power) / ry
                val nz0 = spow(cv, 2f - power) * spow(su, 2f - power) / rz

                val p = rotate(lx, ly, lz, ax, ay, az)
                val n = normalize(rotate(nx0, ny0, nz0, ax, ay, az))
                p[0] += cx; p[1] += cy; p[2] += cz
                return p to n
            }

            for (iv in 0 until vSteps) {
                val v0 = (-PI / 2.0 + PI * iv / vSteps).toFloat()
                val v1 = (-PI / 2.0 + PI * (iv + 1) / vSteps).toFloat()
                for (iu in 0 until uSteps) {
                    val u0 = (2.0 * PI * iu / uSteps).toFloat()
                    val u1 = (2.0 * PI * (iu + 1) / uSteps).toFloat()
                    val p00 = point(u0, v0)
                    val p10 = point(u1, v0)
                    val p01 = point(u0, v1)
                    val p11 = point(u1, v1)
                    pushTri(p00, p10, p11, color, shininess)
                    pushTri(p00, p11, p01, color, shininess)
                }
            }
        }

        fun addCylinder(
            x0: Float,
            y0: Float,
            z0: Float,
            x1: Float,
            y1: Float,
            z1: Float,
            r0: Float,
            r1: Float,
            color: Triple<Float, Float, Float>,
            shininess: Float,
            segments: Int,
        ) {
            val dx = x1 - x0
            val dy = y1 - y0
            val dz = z1 - z0
            val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-5f)
            val ux = dx / len
            val uy = dy / len
            val uz = dz / len

            // Orthonormal basis perpendicular to axis u
            val refX = if (abs(ux) < 0.8f) 1f else 0f
            val refY = if (abs(ux) < 0.8f) 0f else 1f
            val vx0 = uy * 0f - uz * refY
            val vy0 = uz * refX - ux * 0f
            val vz0 = ux * refY - uy * refX
            val vLen = sqrt(vx0 * vx0 + vy0 * vy0 + vz0 * vz0).coerceAtLeast(1e-5f)
            val vx = vx0 / vLen
            val vy = vy0 / vLen
            val vz = vz0 / vLen

            val wx = uy * vz - uz * vy
            val wy = uz * vx - ux * vz
            val wz = ux * vy - uy * vx

            for (i in 0 until segments) {
                val a0 = (2.0 * PI * i / segments).toFloat()
                val a1 = (2.0 * PI * (i + 1) / segments).toFloat()
                val c0 = cos(a0); val s0 = sin(a0)
                val c1 = cos(a1); val s1 = sin(a1)

                val n0 = normalize(floatArrayOf(vx * c0 + wx * s0, vy * c0 + wy * s0, vz * c0 + wz * s0))
                val n1 = normalize(floatArrayOf(vx * c1 + wx * s1, vy * c1 + wy * s1, vz * c1 + wz * s1))

                val b0 = floatArrayOf(x0 + n0[0] * r0, y0 + n0[1] * r0, z0 + n0[2] * r0) to n0
                val b1 = floatArrayOf(x0 + n1[0] * r0, y0 + n1[1] * r0, z0 + n1[2] * r0) to n1
                val t0 = floatArrayOf(x1 + n0[0] * r1, y1 + n0[1] * r1, z1 + n0[2] * r1) to n0
                val t1 = floatArrayOf(x1 + n1[0] * r1, y1 + n1[1] * r1, z1 + n1[2] * r1) to n1

                pushTri(b0, b1, t1, color, shininess)
                pushTri(b0, t1, t0, color, shininess)
            }
        }

        private fun pushTri(
            a: Pair<FloatArray, FloatArray>,
            b: Pair<FloatArray, FloatArray>,
            c: Pair<FloatArray, FloatArray>,
            color: Triple<Float, Float, Float>,
            shininess: Float,
        ) {
            pushVertex(a.first, a.second, color, shininess)
            pushVertex(b.first, b.second, color, shininess)
            pushVertex(c.first, c.second, color, shininess)
        }

        private fun pushVertex(
            p: FloatArray,
            n: FloatArray,
            color: Triple<Float, Float, Float>,
            shininess: Float,
        ) {
            data.add(p[0]); data.add(p[1]); data.add(p[2])
            data.add(n[0]); data.add(n[1]); data.add(n[2])
            data.add(color.first); data.add(color.second); data.add(color.third)
            data.add(shininess)
        }

        private fun rotate(x: Float, y: Float, z: Float, ax: Float, ay: Float, az: Float): FloatArray {
            var px = x; var py = y; var pz = z
            if (ax != 0f) {
                val c = cos(ax); val s = sin(ax)
                val ny = py * c - pz * s
                val nz = py * s + pz * c
                py = ny; pz = nz
            }
            if (ay != 0f) {
                val c = cos(ay); val s = sin(ay)
                val nx = px * c + pz * s
                val nz = -px * s + pz * c
                px = nx; pz = nz
            }
            if (az != 0f) {
                val c = cos(az); val s = sin(az)
                val nx = px * c - py * s
                val ny = px * s + py * c
                px = nx; py = ny
            }
            return floatArrayOf(px, py, pz)
        }

        private fun normalize(v: FloatArray): FloatArray {
            val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).coerceAtLeast(1e-5f)
            return floatArrayOf(v[0] / l, v[1] / l, v[2] / l)
        }
    }
}

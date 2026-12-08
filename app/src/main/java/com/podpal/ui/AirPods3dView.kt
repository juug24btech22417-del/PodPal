package com.podpal.ui

import android.content.Context
import android.graphics.PixelFormat
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.SystemClock
import android.util.AttributeSet
import com.podpal.core.PodModel
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Hardware-accelerated OpenGL ES 2.0 3D showcase for AirPods, AirPods Pro,
 * and AirPods Max. Renders genuine 3D shaded geometry that rotates slowly and
 * simultaneously around the Y-axis, matching the iOS connection popup.
 */
class AirPods3dView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : GLSurfaceView(context, attrs) {

    private val renderer = ShowcaseRenderer()

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        setZOrderOnTop(true)
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    fun setDevice(
        model: PodModel?,
        colorCode: Int,
        lidOpen: Boolean,
        caseCharging: Boolean,
    ) {
        val form = AirPods3dMesh.formFactorFor(model)
        queueEvent {
            renderer.updateScene(form, colorCode, lidOpen, caseCharging)
        }
    }

    private class ShowcaseRenderer : Renderer {

        private val projMatrix = FloatArray(16)
        private val viewMatrix = FloatArray(16)
        private val modelMatrix = FloatArray(16)
        private val mvpMatrix = FloatArray(16)
        private val mvMatrix = FloatArray(16)

        private var program = 0
        private var vertexBuffer: FloatBuffer? = null
        private var vertexCount = 0

        private var curForm: AirPods3dMesh.FormFactor? = null
        private var curColor = Int.MIN_VALUE
        private var curLidOpen = true
        private var curCharging = false

        private var angleDeg = -22f
        private var lastFrameMs = 0L

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            GLES20.glClearColor(0f, 0f, 0f, 0f)
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            GLES20.glDepthFunc(GLES20.GL_LEQUAL)
            program = buildProgram(VERT_SHADER, FRAG_SHADER)
            if (curForm == null) {
                updateScene(AirPods3dMesh.FormFactor.PRO, -1, lidOpen = true, caseCharging = false)
            }
            lastFrameMs = SystemClock.uptimeMillis()
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            GLES20.glViewport(0, 0, width, height)
            val aspect = width.toFloat() / height.coerceAtLeast(1)
            Matrix.perspectiveM(projMatrix, 0, 32f, aspect, 0.5f, 20f)
            Matrix.setLookAtM(
                viewMatrix, 0,
                0f, 0.92f, 5.15f,
                0f, -0.02f, 0f,
                0f, 1f, 0f,
            )
        }

        override fun onDrawFrame(gl: GL10?) {
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            val buf = vertexBuffer ?: return
            if (vertexCount == 0 || program == 0) return

            val now = SystemClock.uptimeMillis()
            val dtSec = ((now - lastFrameMs).coerceIn(0L, 64L)) / 1000f
            lastFrameMs = now
            // Slow, unhurried iOS turntable rotation (~10 seconds per 360° turn)
            angleDeg = (angleDeg + dtSec * 36f) % 360f

            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.rotateM(modelMatrix, 0, angleDeg, 0f, 1f, 0f)
            Matrix.multiplyMM(mvMatrix, 0, viewMatrix, 0, modelMatrix, 0)
            Matrix.multiplyMM(mvpMatrix, 0, projMatrix, 0, mvMatrix, 0)

            GLES20.glUseProgram(program)

            val stride = AirPods3dMesh.FLOATS_PER_VERTEX * 4
            val posHandle = GLES20.glGetAttribLocation(program, "aPosition")
            val normHandle = GLES20.glGetAttribLocation(program, "aNormal")
            val colHandle = GLES20.glGetAttribLocation(program, "aColor")
            val shineHandle = GLES20.glGetAttribLocation(program, "aShininess")

            buf.position(0)
            GLES20.glEnableVertexAttribArray(posHandle)
            GLES20.glVertexAttribPointer(posHandle, 3, GLES20.GL_FLOAT, false, stride, buf)

            buf.position(3)
            GLES20.glEnableVertexAttribArray(normHandle)
            GLES20.glVertexAttribPointer(normHandle, 3, GLES20.GL_FLOAT, false, stride, buf)

            buf.position(6)
            GLES20.glEnableVertexAttribArray(colHandle)
            GLES20.glVertexAttribPointer(colHandle, 3, GLES20.GL_FLOAT, false, stride, buf)

            buf.position(9)
            GLES20.glEnableVertexAttribArray(shineHandle)
            GLES20.glVertexAttribPointer(shineHandle, 1, GLES20.GL_FLOAT, false, stride, buf)

            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uMvpMatrix"), 1, false, mvpMatrix, 0)
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uModelMatrix"), 1, false, modelMatrix, 0)

            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertexCount)

            GLES20.glDisableVertexAttribArray(posHandle)
            GLES20.glDisableVertexAttribArray(normHandle)
            GLES20.glDisableVertexAttribArray(colHandle)
            GLES20.glDisableVertexAttribArray(shineHandle)
        }

        fun updateScene(
            form: AirPods3dMesh.FormFactor,
            colorCode: Int,
            lidOpen: Boolean,
            caseCharging: Boolean,
        ) {
            if (form == curForm && colorCode == curColor && lidOpen == curLidOpen && caseCharging == curCharging) {
                return
            }
            curForm = form
            curColor = colorCode
            curLidOpen = lidOpen
            curCharging = caseCharging

            val mesh = AirPods3dMesh.buildScene(form, colorCode, lidOpen, caseCharging)
            vertexCount = mesh.size / AirPods3dMesh.FLOATS_PER_VERTEX
            vertexBuffer = ByteBuffer.allocateDirect(mesh.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply {
                    put(mesh)
                    position(0)
                }
        }

        private fun buildProgram(vertSrc: String, fragSrc: String): Int {
            val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertSrc)
            val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragSrc)
            return GLES20.glCreateProgram().also { prog ->
                GLES20.glAttachShader(prog, vs)
                GLES20.glAttachShader(prog, fs)
                GLES20.glLinkProgram(prog)
            }
        }

        private fun compileShader(type: Int, src: String): Int =
            GLES20.glCreateShader(type).also { shader ->
                GLES20.glShaderSource(shader, src)
                GLES20.glCompileShader(shader)
            }
    }

    private companion object {
        const val VERT_SHADER = """
            uniform mat4 uMvpMatrix;
            uniform mat4 uModelMatrix;
            attribute vec3 aPosition;
            attribute vec3 aNormal;
            attribute vec3 aColor;
            attribute float aShininess;
            varying vec3 vNormal;
            varying vec3 vWorldPos;
            varying vec3 vColor;
            varying float vShininess;
            void main() {
                vec4 worldPos = uModelMatrix * vec4(aPosition, 1.0);
                vWorldPos = worldPos.xyz;
                vNormal = normalize((uModelMatrix * vec4(aNormal, 0.0)).xyz);
                vColor = aColor;
                vShininess = aShininess;
                gl_Position = uMvpMatrix * vec4(aPosition, 1.0);
            }
        """

        const val FRAG_SHADER = """
            precision mediump float;
            varying vec3 vNormal;
            varying vec3 vWorldPos;
            varying vec3 vColor;
            varying float vShininess;
            void main() {
                vec3 N = normalize(vNormal);
                vec3 V = normalize(vec3(0.0, 0.92, 5.15) - vWorldPos);
                vec3 L1 = normalize(vec3(-0.55, 0.85, 0.75));
                vec3 L2 = normalize(vec3(0.70, 0.35, 0.45));
                vec3 Lrim = normalize(vec3(0.0, 0.45, -0.90));

                float diff1 = max(dot(N, L1), 0.0);
                float diff2 = max(dot(N, L2), 0.0) * 0.38;

                vec3 H1 = normalize(L1 + V);
                float spec = pow(max(dot(N, H1), 0.0), max(vShininess, 8.0)) * 0.42;
                float rim = pow(1.0 - max(dot(N, V), 0.0), 3.0) * (0.14 + 0.16 * max(dot(N, Lrim), 0.0));

                vec3 lit = vColor * (0.40 + 0.56 * diff1 + diff2) + vec3(1.0) * (spec + rim);
                gl_FragColor = vec4(clamp(lit, 0.0, 1.0), 1.0);
            }
        """
    }
}

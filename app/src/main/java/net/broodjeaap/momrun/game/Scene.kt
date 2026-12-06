package net.broodjeaap.momrun.game

import android.annotation.SuppressLint
import android.content.Context
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import kotlin.math.cos
import kotlin.math.sin

private const val STACK_DEPTH = 16

private const val SKIN = 0xF2C9A0
private const val HAIR = 0x6D4C41
private const val SHOE = 0x263238
private const val BACKPACK = 0xFFB300
private const val EYE = 0x212121
private const val MOUTH = 0xB71C1C
private const val TRIM = 0xF4F4F4
private const val HAT_BAND = 0x3E2723
private const val GEM = 0xD50000
private const val SPRING_SHOE = 0x76FF03
private const val NIGHTCAP = 0x3949AB
private const val COOKIE = 0xC68642
private const val CHOCOLATE = 0x4E2A14
private const val OMA_DRESS = 0x8E44AD
private const val OMA_HAIR = 0xE0E0E0
private const val OMA_STOCKING = 0xC9A88E
private const val APRON = 0xFFFFFF
private const val WOOD = 0xD9A066
private const val WOOD_DARK = 0x9C6B3C

/** Chocolate chip positions on a cookie of radius 1. */
private val CHIP_X = floatArrayOf(0.35f, -0.3f, -0.1f, 0.45f, -0.5f)
private val CHIP_Z = floatArrayOf(0.2f, 0.35f, -0.4f, -0.3f, -0.05f)
private val SIDES = floatArrayOf(-1f, 1f)

private const val VERTEX_SHADER = """
uniform mat4 uMvp;
uniform mat4 uModel;
uniform vec3 uCamera;
attribute vec3 aPosition;
attribute vec3 aNormal;
varying vec3 vNormal;
varying float vDistance;
void main() {
    vec4 world = uModel * vec4(aPosition, 1.0);
    vNormal = (uModel * vec4(aNormal, 0.0)).xyz;
    vDistance = length(world.xyz - uCamera);
    gl_Position = uMvp * vec4(aPosition, 1.0);
}
"""

private const val FRAGMENT_SHADER = """
precision mediump float;
uniform vec3 uColor;
uniform vec3 uFogColor;
uniform vec2 uFog;
uniform float uLit;
varying vec3 vNormal;
varying float vDistance;
void main() {
    float diffuse = max(dot(normalize(vNormal), normalize(vec3(-0.35, 0.8, 0.5))), 0.0);
    vec3 color = uColor * mix(1.0, 0.5 + 0.6 * diffuse, uLit);
    float fog = clamp((vDistance - uFog.x) / (uFog.y - uFog.x), 0.0, 1.0);
    gl_FragColor = vec4(mix(color, uFogColor, fog), 1.0);
}
"""

/**
 * A perspective camera as plain math, without GL, so the main thread can use the same camera as
 * the GL thread to put text over the scene and to turn touches into places on the ground.
 */
class Camera {
    val viewProjection = FloatArray(16)
    var width = 1
        private set
    var height = 1
        private set
    var eyeX = 0f
        private set
    var eyeY = 0f
        private set
    var eyeZ = 0f
        private set

    /** Where the last successful [project] landed, in view pixels. */
    var screenX = 0f
        private set
    var screenY = 0f
        private set

    /** Where the last successful [ground] hit the plane. */
    var groundX = 0f
        private set
    var groundZ = 0f
        private set

    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val inverse = FloatArray(16)
    private val point = FloatArray(4)
    private val near = FloatArray(4)
    private val far = FloatArray(4)

    fun perspective(width: Int, height: Int, fovY: Float, nearZ: Float, farZ: Float) {
        this.width = width
        this.height = height
        Matrix.perspectiveM(projection, 0, fovY, width.toFloat() / height, nearZ, farZ)
        update()
    }

    fun lookAt(eyeX: Float, eyeY: Float, eyeZ: Float, atX: Float, atY: Float, atZ: Float) {
        this.eyeX = eyeX
        this.eyeY = eyeY
        this.eyeZ = eyeZ
        Matrix.setLookAtM(view, 0, eyeX, eyeY, eyeZ, atX, atY, atZ, 0f, 1f, 0f)
        update()
    }

    /** Projects a world point to view pixels in [screenX] and [screenY]; false when behind the camera. */
    fun project(x: Float, y: Float, z: Float): Boolean {
        point[0] = x
        point[1] = y
        point[2] = z
        point[3] = 1f
        Matrix.multiplyMV(near, 0, viewProjection, 0, point, 0)
        val w = near[3]
        if (w <= 0.01f) return false
        screenX = (near[0] / w * 0.5f + 0.5f) * width
        screenY = (0.5f - near[1] / w * 0.5f) * height
        return true
    }

    /**
     * Where the line of sight through view pixel ([x], [y]) hits the flat plane at height [planeY],
     * in [groundX] and [groundZ]; false when it never does.
     */
    fun ground(x: Float, y: Float, planeY: Float = 0f): Boolean {
        val ndcX = x / width * 2f - 1f
        val ndcY = 1f - y / height * 2f
        unproject(ndcX, ndcY, -1f, near)
        unproject(ndcX, ndcY, 1f, far)
        val dy = far[1] - near[1]
        if (dy > -1e-6f && dy < 1e-6f) return false
        val t = (planeY - near[1]) / dy
        if (t < 0f) return false
        groundX = near[0] + (far[0] - near[0]) * t
        groundZ = near[2] + (far[2] - near[2]) * t
        return true
    }

    private fun unproject(ndcX: Float, ndcY: Float, ndcZ: Float, out: FloatArray) {
        point[0] = ndcX
        point[1] = ndcY
        point[2] = ndcZ
        point[3] = 1f
        Matrix.multiplyMV(out, 0, inverse, 0, point, 0)
        out[0] /= out[3]
        out[1] /= out[3]
        out[2] /= out[3]
    }

    private fun update() {
        Matrix.multiplyMM(viewProjection, 0, projection, 0, view, 0)
        Matrix.invertM(inverse, 0, viewProjection, 0)
    }
}

/**
 * Everything the 3D views share: the flat-colour shader with light and fog, the basic meshes, a
 * matrix stack, and the kid, oma and cookie figures. GL thread only.
 */
abstract class Scene : GLSurfaceView.Renderer {
    val camera = Camera()

    private var uMvp = 0
    private var uModel = 0
    private var uCamera = 0
    private var uColor = 0
    private var uFog = 0
    private var uLit = 0
    private var aPosition = 0
    private var aNormal = 0

    protected lateinit var box: Mesh
    protected lateinit var sphere: Mesh
    /** Cylinder hanging down from the origin to y = -1, for arms, legs and trunks. */
    protected lateinit var limb: Mesh
    /** Cylinder from y = -0.5 to 0.5, for cookies, wheels and shadows. */
    protected lateinit var disc: Mesh
    protected lateinit var dress: Mesh
    protected lateinit var roof: Mesh
    protected lateinit var cone: Mesh

    private val mvp = FloatArray(16)
    private val stack = FloatArray(16 * STACK_DEPTH)
    private var depth = 0

    /** Builds the shader and the meshes; call from onSurfaceCreated. [background] is also the fog colour. */
    protected fun setupScene(background: Int) {
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, compile(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER))
        GLES20.glAttachShader(program, compile(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER))
        GLES20.glLinkProgram(program)
        val status = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
        check(status[0] != 0) { GLES20.glGetProgramInfoLog(program) }
        GLES20.glUseProgram(program)

        uMvp = GLES20.glGetUniformLocation(program, "uMvp")
        uModel = GLES20.glGetUniformLocation(program, "uModel")
        uCamera = GLES20.glGetUniformLocation(program, "uCamera")
        uColor = GLES20.glGetUniformLocation(program, "uColor")
        uFog = GLES20.glGetUniformLocation(program, "uFog")
        uLit = GLES20.glGetUniformLocation(program, "uLit")
        aPosition = GLES20.glGetAttribLocation(program, "aPosition")
        aNormal = GLES20.glGetAttribLocation(program, "aNormal")
        GLES20.glEnableVertexAttribArray(aPosition)
        GLES20.glEnableVertexAttribArray(aNormal)

        box = boxMesh()
        sphere = sphereMesh()
        limb = cylinderMesh(-1f, 0f, 1f, 1f)
        disc = cylinderMesh(-0.5f, 0.5f, 1f, 1f)
        dress = cylinderMesh(0f, 1f, 1f, 0.5f)
        roof = prismMesh()
        cone = cylinderMesh(0f, 1f, 1f, 0f)

        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glClearColor(red(background), green(background), blue(background), 1f)
        GLES20.glUniform3f(GLES20.glGetUniformLocation(program, "uFogColor"), red(background), green(background), blue(background))
        fog(1000f, 2000f)
        lit(true)
    }

    /** Points the camera and tells the shader where it stands, for the fog. */
    protected fun look(eyeX: Float, eyeY: Float, eyeZ: Float, atX: Float, atY: Float, atZ: Float) {
        camera.lookAt(eyeX, eyeY, eyeZ, atX, atY, atZ)
        GLES20.glUniform3f(uCamera, eyeX, eyeY, eyeZ)
    }

    /** Things fade into the background colour between [start] and [end] metres from the camera. */
    protected fun fog(start: Float, end: Float) = GLES20.glUniform2f(uFog, start, end)

    /** Unlit things keep their flat colour, for the sky and for glowing things. */
    protected fun lit(on: Boolean) = GLES20.glUniform1f(uLit, if (on) 1f else 0f)

    // region Matrix stack and drawing

    protected fun reset() {
        depth = 0
        Matrix.setIdentityM(stack, 0)
    }

    protected fun push() {
        System.arraycopy(stack, depth * 16, stack, depth * 16 + 16, 16)
        depth++
    }

    protected fun pop() {
        depth--
    }

    protected fun move(x: Float, y: Float, z: Float) = Matrix.translateM(stack, depth * 16, x, y, z)

    protected fun turn(degrees: Float, x: Float, y: Float, z: Float) = Matrix.rotateM(stack, depth * 16, degrees, x, y, z)

    protected fun scale(x: Float, y: Float, z: Float) = Matrix.scaleM(stack, depth * 16, x, y, z)

    /** Draws [mesh] at the current transform, scaled by the given factors. */
    protected fun draw(mesh: Mesh, color: Int, sx: Float, sy: Float, sz: Float) {
        push()
        scale(sx, sy, sz)
        Matrix.multiplyMM(mvp, 0, camera.viewProjection, 0, stack, depth * 16)
        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
        GLES20.glUniformMatrix4fv(uModel, 1, false, stack, depth * 16)
        GLES20.glUniform3f(uColor, red(color), green(color), blue(color))
        mesh.draw(aPosition, aNormal)
        pop()
    }

    protected fun drawAt(mesh: Mesh, color: Int, x: Float, y: Float, z: Float, sx: Float, sy: Float, sz: Float) {
        push()
        move(x, y, z)
        draw(mesh, color, sx, sy, sz)
        pop()
    }

    // endregion

    // region Figures

    /** A cookie lying in the local x-z plane, so its flat sides face up and down. */
    protected fun drawCookie(radius: Float) {
        draw(disc, COOKIE, radius, radius * 0.25f, radius)
        for (face in SIDES) for (i in CHIP_X.indices) {
            drawAt(
                sphere, CHOCOLATE,
                CHIP_X[i] * radius, face * radius * 0.13f, CHIP_Z[i] * radius,
                radius * 0.14f, radius * 0.06f, radius * 0.14f,
            )
        }
    }

    /**
     * The kid, about 1.6 high, standing on the local origin and facing -z. [springShoes] makes the
     * shoes glow green.
     */
    protected fun drawKidBody(outfit: Outfit, legAngle: Float, armAngle: Float, tucked: Boolean, springShoes: Boolean = false) {
        val shirt = outfit.shirt.color
        for (side in SIDES) {
            push()
            move(side * 0.12f, 0.78f, 0f)
            turn(if (tucked) legAngle else side * legAngle, 1f, 0f, 0f)
            draw(limb, outfit.pants.color, 0.09f, 0.72f, 0.09f)
            drawAt(box, if (springShoes) SPRING_SHOE else SHOE, 0f, -0.74f, -0.06f, 0.15f, 0.1f, 0.26f)
            pop()
        }
        drawAt(box, shirt, 0f, 1f, 0f, 0.46f, 0.5f, 0.28f)
        drawAt(box, BACKPACK, 0f, 1.03f, 0.19f, 0.34f, 0.38f, 0.14f)
        push()
        move(0f, 1.03f, 0.27f)
        turn(90f, 1f, 0f, 0f)
        drawCookie(0.1f)
        pop()
        for (side in SIDES) {
            push()
            move(side * 0.3f, 1.2f, 0f)
            turn(if (tucked || armAngle > 90f) armAngle else -side * armAngle, 1f, 0f, 0f)
            turn(side * 10f, 0f, 0f, 1f)
            draw(limb, shirt, 0.08f, 0.2f, 0.08f)
            move(0f, -0.2f, 0f)
            draw(limb, SKIN, 0.065f, 0.3f, 0.065f)
            drawAt(sphere, SKIN, 0f, -0.32f, 0f, 0.075f, 0.075f, 0.075f)
            if (side > 0f) {
                push()
                move(0f, -0.36f, -0.06f)
                turn(90f, 1f, 0f, 0f)
                drawCookie(0.13f)
                pop()
            }
            pop()
        }
        drawAt(sphere, SKIN, 0f, 1.47f, 0f, 0.21f, 0.22f, 0.21f)
        for (side in SIDES) drawAt(sphere, SKIN, side * 0.21f, 1.46f, 0.02f, 0.05f, 0.07f, 0.05f)
        drawAt(sphere, HAIR, 0f, 1.53f, 0.04f, 0.215f, 0.19f, 0.2f)
        // A face, for when the kid turns around.
        for (side in SIDES) drawAt(sphere, EYE, side * 0.075f, 1.5f, -0.19f, 0.03f, 0.04f, 0.02f)
        drawAt(box, MOUTH, 0f, 1.39f, -0.2f, 0.09f, 0.02f, 0.02f)
        drawHat(outfit.hat)
        drawGlasses(outfit.glasses)
    }

    private fun drawHat(hat: Item) {
        val color = hat.color
        when (hat) {
            Item.HAT_CAP -> {
                drawAt(sphere, color, 0f, 1.57f, 0.01f, 0.23f, 0.17f, 0.23f)
                drawAt(box, color, 0f, 1.58f, -0.25f, 0.28f, 0.03f, 0.2f)
            }
            Item.HAT_PARTY -> {
                drawAt(cone, color, 0f, 1.64f, 0f, 0.15f, 0.42f, 0.15f)
                drawAt(disc, TRIM, 0f, 1.75f, 0f, 0.125f, 0.04f, 0.125f)
                drawAt(sphere, TRIM, 0f, 2.07f, 0f, 0.06f, 0.06f, 0.06f)
            }
            Item.HAT_COWBOY -> {
                drawAt(disc, color, 0f, 1.66f, 0f, 0.42f, 0.04f, 0.42f)
                drawAt(disc, color, 0f, 1.78f, 0f, 0.2f, 0.24f, 0.2f)
                drawAt(disc, HAT_BAND, 0f, 1.72f, 0f, 0.205f, 0.05f, 0.205f)
            }
            Item.HAT_CROWN -> {
                drawAt(disc, color, 0f, 1.73f, 0f, 0.19f, 0.12f, 0.19f)
                for (i in 0..4) {
                    val angle = i * 1.2566f
                    drawAt(cone, color, cos(angle) * 0.16f, 1.79f, sin(angle) * 0.16f, 0.05f, 0.13f, 0.05f)
                }
                drawAt(sphere, GEM, 0f, 1.73f, -0.19f, 0.045f, 0.045f, 0.03f)
            }
            else -> Unit
        }
    }

    private fun drawGlasses(glasses: Item) {
        if (glasses == Item.GLASSES_NONE) return
        val color = glasses.color
        for (side in SIDES) {
            if (glasses == Item.GLASSES_SUN) {
                drawAt(box, color, side * 0.085f, 1.5f, -0.2f, 0.13f, 0.07f, 0.03f)
            } else {
                push()
                move(side * 0.085f, 1.5f, -0.2f)
                turn(90f, 1f, 0f, 0f)
                draw(disc, color, 0.07f, 0.03f, 0.07f)
                pop()
            }
            drawAt(box, color, side * 0.205f, 1.51f, -0.1f, 0.02f, 0.02f, 0.2f)
        }
        drawAt(box, color, 0f, 1.51f, -0.2f, 0.06f, 0.02f, 0.02f)
    }

    /**
     * Oma, about 1.75 high, standing on the local origin with her back to +z. [swing] swings her
     * legs and left arm, [pinAngle] raises the right arm with the rolling pin (160 is overhead).
     */
    protected fun drawOmaBody(swing: Float, pinAngle: Float, sleepy: Boolean) {
        for (side in SIDES) {
            push()
            move(side * 0.13f, 0.45f, 0f)
            turn(side * swing, 1f, 0f, 0f)
            draw(limb, OMA_STOCKING, 0.075f, 0.42f, 0.075f)
            drawAt(box, SHOE, 0f, -0.44f, -0.05f, 0.15f, 0.1f, 0.24f)
            pop()
        }
        drawAt(dress, OMA_DRESS, 0f, 0.35f, 0f, 0.36f, 0.95f, 0.3f)
        drawAt(sphere, OMA_DRESS, 0f, 1.25f, 0f, 0.24f, 0.12f, 0.17f)
        // Apron bow on her back.
        for (side in SIDES) drawAt(sphere, APRON, side * 0.08f, 0.95f, 0.25f, 0.08f, 0.05f, 0.03f)
        drawAt(box, APRON, 0f, 0.86f, 0.25f, 0.05f, 0.18f, 0.02f)

        drawAt(sphere, SKIN, 0f, 1.5f, 0f, 0.19f, 0.2f, 0.19f)
        drawAt(sphere, OMA_HAIR, 0f, 1.55f, 0.03f, 0.2f, 0.17f, 0.19f)
        drawAt(sphere, OMA_HAIR, 0f, 1.64f, 0.15f, 0.1f, 0.1f, 0.1f)
        if (sleepy) {
            // Nightcap, flopping backwards, with a pompom.
            push()
            move(0f, 1.62f, 0.02f)
            turn(35f, 1f, 0f, 0f)
            draw(cone, NIGHTCAP, 0.21f, 0.5f, 0.21f)
            drawAt(sphere, TRIM, 0f, 0.5f, 0f, 0.07f, 0.07f, 0.07f)
            pop()
        }

        push()
        move(-0.24f, 1.27f, 0f)
        turn(swing * 0.8f, 1f, 0f, 0f)
        turn(-10f, 0f, 0f, 1f)
        draw(limb, OMA_DRESS, 0.07f, 0.3f, 0.07f)
        move(0f, -0.3f, 0f)
        draw(limb, SKIN, 0.06f, 0.25f, 0.06f)
        pop()

        push()
        move(0.24f, 1.27f, 0f)
        turn(pinAngle, 1f, 0f, 0f)
        draw(limb, OMA_DRESS, 0.07f, 0.3f, 0.07f)
        move(0f, -0.3f, 0f)
        draw(limb, SKIN, 0.06f, 0.27f, 0.06f)
        move(0f, -0.3f, 0f)
        turn(90f, 0f, 0f, 1f)
        draw(disc, WOOD, 0.08f, 0.55f, 0.08f)
        for (side in SIDES) drawAt(disc, WOOD_DARK, 0f, side * 0.38f, 0f, 0.035f, 0.2f, 0.035f)
        pop()
    }

    // endregion
}

/**
 * A 3D view for a [Scene] inside Compose screens. It sits above the running game's view, so the
 * two never fight over who is in front; Compose content drawn after it still shows on top.
 */
@SuppressLint("ViewConstructor")
class SceneView(context: Context, scene: Scene) : GLSurfaceView(context) {
    init {
        setEGLContextClientVersion(2)
        preserveEGLContextOnPause = true
        setZOrderMediaOverlay(true)
        setRenderer(scene)
    }
}

private fun red(color: Int) = (color shr 16 and 0xFF) / 255f
private fun green(color: Int) = (color shr 8 and 0xFF) / 255f
private fun blue(color: Int) = (color and 0xFF) / 255f

private fun compile(type: Int, source: String): Int {
    val shader = GLES20.glCreateShader(type)
    GLES20.glShaderSource(shader, source)
    GLES20.glCompileShader(shader)
    val status = IntArray(1)
    GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
    check(status[0] != 0) { GLES20.glGetShaderInfoLog(shader) }
    return shader
}

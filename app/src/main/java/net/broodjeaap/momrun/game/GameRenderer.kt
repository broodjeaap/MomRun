package net.broodjeaap.momrun.game

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

/** Longest step the simulation takes, so a hiccup never teleports the kid through a fence. */
private const val MAX_FRAME_SECONDS = 0.05f
private const val FOG_START = 35f
private const val FOG_END = 85f
private const val ROAD_HALF_WIDTH = 1.5f * LANE_WIDTH + 0.3f
private const val HOUSE_SPACING = 13f
private const val STACK_DEPTH = 16
private const val CAMERA_Z = 8.5f
private const val TITLE_EYE_Y = 1.6f
private const val TITLE_EYE_Z = 5.2f
private const val TITLE_LOOK_Y = 2.4f
private const val TITLE_LOOK_Z = -2f

private const val SKY = 0x8FD3F7
private const val SUN = 0xFFE066
private const val CLOUD = 0xFFFFFF
private const val GRASS = 0x6CBF5A
private const val ROAD = 0x7A7F87
private const val PAVEMENT = 0xC9C2B4
private const val LINE = 0xF4F4F4
private const val SHADOW = 0x4F5359
private const val WINDOW = 0x9FD3F5
private const val DOOR = 0x3E6B3A
private const val TRUNK = 0x7B5434
private const val LEAVES = 0x3E9B47
private const val LEAVES_LIGHT = 0x5DBB5F
private val HOUSE_WALLS = intArrayOf(0xE8D5B5, 0xB94E3E, 0xA0705A, 0xF2E6C9, 0xD98E5F)
private val HOUSE_ROOFS = intArrayOf(0x5D3A2E, 0x8C3B2E, 0x4A4A55)

private const val SKIN = 0xF2C9A0
private const val HAIR = 0x6D4C41
private const val SHOE = 0x263238
private const val BACKPACK = 0xFFB300
private const val EYE = 0x212121
private const val MOUTH = 0xB71C1C
private const val STAR = 0xFFEB3B
private const val HAT_BAND = 0x3E2723
private const val GEM = 0xD50000
private const val SHIELD_BLUE = 0x81D4FA
private const val MAGNET_RED = 0xE53935
private const val MAGNET_TIP = 0xCFD8DC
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

private const val FENCE_RED = 0xE53935
private const val FENCE_WHITE = 0xFAFAFA
private const val ROPE = 0xEEEEEE
private const val SHEET = 0xFFFFFF
private const val SHEET_STRIPE = 0x64B5F6
private const val VAN_PINK = 0xF48FB1
private const val VAN_WHITE = 0xFAFAFA
private const val GLASS = 0x37474F
private const val HEADLIGHT = 0xFFF59D
private const val TIRE = 0x212121
private const val BUMPER = 0x9E9E9E

/** Chocolate chip positions on a cookie of radius 1. */
private val CHIP_X = floatArrayOf(0.35f, -0.3f, -0.1f, 0.45f, -0.5f)
private val CHIP_Z = floatArrayOf(0.2f, 0.35f, -0.4f, -0.3f, -0.05f)
private val CLOUD_X = floatArrayOf(-30f, -8f, 15f, 38f)
private val CLOUD_Y = floatArrayOf(38f, 48f, 34f, 45f)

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
 * Runs the game on the GL thread and draws it in 3D: the kid runs away from the camera (towards
 * -z in GL space), oma chases from behind, the world scrolls past. Everything is built from boxes,
 * spheres and cylinders with flat colours, simple lighting and fog towards the horizon.
 */
class GameRenderer(
    private val game: GameState,
    private val hud: Hud,
    private val outfit: () -> Outfit,
) : GLSurfaceView.Renderer {
    private var uMvp = 0
    private var uModel = 0
    private var uCamera = 0
    private var uColor = 0
    private var uFog = 0
    private var uLit = 0
    private var aPosition = 0
    private var aNormal = 0

    private lateinit var box: Mesh
    private lateinit var sphere: Mesh
    /** Cylinder hanging down from the origin to y = -1, for arms, legs and trunks. */
    private lateinit var limb: Mesh
    /** Cylinder from y = -0.5 to 0.5, for cookies, wheels and shadows. */
    private lateinit var disc: Mesh
    private lateinit var dress: Mesh
    private lateinit var roof: Mesh
    private lateinit var cone: Mesh

    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val viewProjection = FloatArray(16)
    private val mvp = FloatArray(16)
    private val stack = FloatArray(16 * STACK_DEPTH)
    private var depth = 0
    private val point = FloatArray(4)
    private val projected = FloatArray(4)
    private var screenX = 0f
    private var screenY = 0f

    private var width = 1
    private var height = 1
    private var lastFrame = 0L
    private var cameraX = 0f
    /** 1 on the start screen (camera close, kid facing it), 0 while playing; eases in between. */
    private var titleBlend = 1f

    override fun onSurfaceCreated(unused: GL10?, config: EGLConfig?) {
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
        GLES20.glClearColor(red(SKY), green(SKY), blue(SKY), 1f)
        GLES20.glUniform3f(GLES20.glGetUniformLocation(program, "uFogColor"), red(SKY), green(SKY), blue(SKY))
        lastFrame = 0L
    }

    override fun onSurfaceChanged(unused: GL10?, width: Int, height: Int) {
        this.width = width
        this.height = height
        GLES20.glViewport(0, 0, width, height)
        val aspect = width.toFloat() / height
        Matrix.perspectiveM(projection, 0, if (aspect < 1f) 68f else 46f, aspect, 0.5f, 160f)
    }

    override fun onDrawFrame(unused: GL10?) {
        val now = System.nanoTime()
        val dt = if (lastFrame == 0L) 0f else ((now - lastFrame) / 1_000_000_000f).coerceAtMost(MAX_FRAME_SECONDS)
        lastFrame = now
        game.update(dt)

        updateCamera(dt)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        drawSky()
        GLES20.glUniform2f(uFog, FOG_START, FOG_END)
        GLES20.glUniform1f(uLit, 1f)
        drawGround()
        drawHouses()
        drawCookies()
        drawObstacles()
        drawOma()
        drawKid()
        publishHud()
    }

    private fun updateCamera(dt: Float) {
        val titleTarget = if (game.phase == Phase.TITLE) 1f else 0f
        titleBlend += (titleTarget - titleBlend) * min(dt * 2.5f, 1f)
        cameraX += (game.x * 0.8f - cameraX) * min(dt * 6f, 1f)
        var shakeX = 0f
        var shakeY = 0f
        if (game.shake > 0f) {
            shakeX = sin(game.time * 90f) * game.shake * 0.3f
            shakeY = cos(game.time * 70f) * game.shake * 0.3f
        }
        val eyeX = cameraX + shakeX
        val eyeY = lerp(5.2f + game.height * 0.4f, TITLE_EYE_Y, titleBlend) + shakeY
        val eyeZ = lerp(CAMERA_Z, TITLE_EYE_Z, titleBlend)
        Matrix.setLookAtM(
            view, 0,
            eyeX, eyeY, eyeZ,
            cameraX * 0.9f, lerp(0.8f + game.height * 0.3f, TITLE_LOOK_Y, titleBlend), lerp(-10f, TITLE_LOOK_Z, titleBlend),
            0f, 1f, 0f,
        )
        Matrix.multiplyMM(viewProjection, 0, projection, 0, view, 0)
        GLES20.glUniform3f(uCamera, eyeX, eyeY, eyeZ)
    }

    private fun publishHud() {
        hud.runId = game.runId
        hud.cookies = game.cookieCount
        hud.record = game.record
        hud.meters = game.distance.toInt()
        hud.cookieAge = game.cookieAge
        hud.dangerTime = game.dangerTime
        hud.magnetTime = game.magnetTime
        hud.hasShield = game.hasShield
        hud.superJumpTime = game.superJumpTime
        hud.rainTime = game.rainTime
        hud.doubleCookies = game.doubleCookies
        hud.omaSleepy = game.omaSleepy
        hud.messageAge = game.messageAge
        hud.message = game.message
        if (project(game.x, game.height + 2.2f, 0f)) {
            hud.messageX = screenX
            hud.messageY = screenY
        }
        if (project(game.omaX, 2.1f, game.omaShownGap)) {
            hud.shoutX = screenX
            hud.shoutY = screenY
        }
        hud.shout = game.shout
        hud.phase = game.phase
    }

    // region Scenery

    private fun drawSky() {
        GLES20.glUniform2f(uFog, 1000f, 2000f)
        GLES20.glUniform1f(uLit, 0f)
        reset()
        drawAt(sphere, SUN, 22f, 52f, -140f, 7f, 7f, 7f)
        for (i in CLOUD_X.indices) {
            push()
            move(CLOUD_X[i], CLOUD_Y[i], -130f)
            drawAt(sphere, CLOUD, 0f, 0f, 0f, 5f, 3.5f, 3f)
            drawAt(sphere, CLOUD, 5f, -1f, 0f, 4f, 3f, 3f)
            drawAt(sphere, CLOUD, -5f, -1.2f, 0f, 3.5f, 2.6f, 3f)
            pop()
        }
    }

    private fun drawGround() {
        reset()
        drawAt(box, GRASS, 0f, -0.08f, -60f, 400f, 0.1f, 160f)
        drawAt(box, ROAD, 0f, -0.05f, -60f, ROAD_HALF_WIDTH * 2f, 0.1f, 160f)
        for (side in SIDES) drawAt(box, PAVEMENT, side * (ROAD_HALF_WIDTH + 1f), 0f, -60f, 2f, 0.2f, 160f)
        val offset = game.distance % 4f
        for (i in -2..22) {
            val z = i * 4f - offset
            for (side in SIDES) drawAt(box, LINE, side * LANE_WIDTH / 2f, 0f, -z, 0.12f, 0.02f, 1.8f)
        }
    }

    private fun drawHouses() {
        val first = floor((game.distance - 20f) / HOUSE_SPACING).toInt()
        for (i in first..first + 10) {
            val z = i * HOUSE_SPACING - game.distance
            if (z < -20f || z > 110f) continue
            for (side in SIDES) {
                val seed = hash(i * 2 + if (side > 0f) 1 else 0)
                drawHouse(side, -z, seed)
                drawTree(side, -(z + HOUSE_SPACING / 2f), seed)
            }
        }
    }

    private fun drawHouse(side: Float, z: Float, seed: Int) {
        val height = 3.5f + (seed and 3) * 0.8f
        val wall = HOUSE_WALLS[(seed ushr 4) % HOUSE_WALLS.size]
        val roofColor = HOUSE_ROOFS[(seed ushr 8) % HOUSE_ROOFS.size]
        val x = side * (ROAD_HALF_WIDTH + 5.6f)
        val front = x - side * 3.02f
        reset()
        drawAt(box, wall, x, height / 2f, z, 6f, height, 7f)
        drawAt(roof, roofColor, x, height, z, 6.6f, 2.2f, 7.6f)
        drawAt(box, DOOR, front, 1f, z, 0.1f, 2f, 1.1f)
        for (offset in WINDOW_OFFSETS) drawAt(box, WINDOW, front, 1.4f, z + offset, 0.1f, 1f, 1.1f)
        if (height >= 4.5f) {
            for (offset in WINDOW_OFFSETS) drawAt(box, WINDOW, front, height - 1.1f, z + offset, 0.1f, 1f, 1.1f)
            drawAt(box, WINDOW, front, height - 1.1f, z, 0.1f, 1f, 1.1f)
        }
    }

    private fun drawTree(side: Float, z: Float, seed: Int) {
        val x = side * (ROAD_HALF_WIDTH + 2.7f)
        val size = 0.9f + ((seed ushr 12) and 3) * 0.12f
        reset()
        drawAt(limb, TRUNK, x, 1.8f, z, 0.18f, 1.8f, 0.18f)
        drawAt(sphere, LEAVES, x, 2.5f, z, 1.2f * size, 1.1f * size, 1.2f * size)
        drawAt(sphere, LEAVES_LIGHT, x - side * 0.3f, 3.1f * size, z + 0.3f, 0.8f * size, 0.8f * size, 0.8f * size)
    }

    // endregion

    // region Cookies and obstacles

    private fun drawCookies() {
        for (cookie in game.cookies) {
            reset()
            move(cookie.x, cookie.y + sin(game.time * 4f + cookie.z) * 0.08f, -cookie.z)
            turn(game.time * 180f + cookie.z * 15f, 0f, 1f, 0f)
            turn(90f, 1f, 0f, 0f)
            drawCookie(0.32f)
        }
    }

    /** A cookie lying in the local x-z plane, so its flat sides face up and down. */
    private fun drawCookie(radius: Float) {
        draw(disc, COOKIE, radius, radius * 0.25f, radius)
        for (face in SIDES) for (i in CHIP_X.indices) {
            drawAt(
                sphere, CHOCOLATE,
                CHIP_X[i] * radius, face * radius * 0.13f, CHIP_Z[i] * radius,
                radius * 0.14f, radius * 0.06f, radius * 0.14f,
            )
        }
    }

    private fun drawObstacles() {
        for (obstacle in game.obstacles) {
            if (obstacle.hitAge > HIT_FLY_TIME) continue
            val kind = obstacle.kind
            reset()
            move(laneX(obstacle.lane), 0f, -(obstacle.z + kind.length / 2f))
            if (obstacle.hitAge >= 0f) {
                // Crashed into: it goes flying, spinning off to the side.
                val t = obstacle.hitAge
                move(obstacle.hitSide * t * 6f, t * 10f - 6f * t * t, -t * 4f)
                turn(-obstacle.hitSide * t * 400f, 0f, 0f, 1f)
            }
            when (kind) {
                ObstacleKind.FENCE -> drawFence()
                ObstacleKind.LAUNDRY -> drawLaundry()
                ObstacleKind.VAN -> drawVan()
            }
        }
    }

    private fun drawFence() {
        for (side in SIDES) drawAt(box, FENCE_WHITE, side, 0.5f, 0f, 0.12f, 1f, 0.12f)
        for (row in 0..1) for (i in 0..3) {
            val color = if ((i + row) % 2 == 0) FENCE_RED else FENCE_WHITE
            drawAt(box, color, -0.75f + i * 0.5f, 0.45f + row * 0.4f, 0f, 0.5f, 0.25f, 0.08f)
        }
    }

    private fun drawLaundry() {
        for (side in SIDES) drawAt(box, WOOD_DARK, side * 1.1f, 1.25f, 0f, 0.1f, 2.5f, 0.1f)
        drawAt(box, ROPE, 0f, 2.4f, 0f, 2.3f, 0.03f, 0.03f)
        push()
        move(0f, 2.38f, 0f)
        turn(sin(game.time * 3f) * 10f, 1f, 0f, 0f)
        drawAt(box, SHEET, 0f, -0.62f, 0f, 1.9f, 1.2f, 0.04f)
        drawAt(box, SHEET_STRIPE, 0f, -0.35f, 0f, 1.92f, 0.15f, 0.05f)
        drawAt(box, SHEET_STRIPE, 0f, -0.9f, 0f, 1.92f, 0.15f, 0.05f)
        for (side in SIDES) drawAt(box, WOOD, side * 0.7f, 0f, 0f, 0.06f, 0.15f, 0.07f)
        pop()
    }

    /** The cookie van, 6 m long, with its cabin towards the kid. */
    private fun drawVan() {
        for (wheelZ in VAN_WHEELS_Z) for (side in SIDES) {
            push()
            move(side * 0.95f, 0.4f, wheelZ)
            turn(90f, 0f, 0f, 1f)
            draw(disc, TIRE, 0.4f, 0.25f, 0.4f)
            pop()
        }
        drawAt(box, VAN_WHITE, 0f, 1.1f, 2.2f, 1.9f, 1.5f, 1.6f)
        drawAt(box, GLASS, 0f, 1.45f, 3f, 1.6f, 0.55f, 0.04f)
        for (side in SIDES) drawAt(box, HEADLIGHT, side * 0.7f, 0.75f, 3f, 0.3f, 0.18f, 0.05f)
        drawAt(box, BUMPER, 0f, 0.45f, 3.02f, 1.95f, 0.2f, 0.06f)
        drawAt(box, VAN_PINK, 0f, 1.45f, -0.8f, 1.95f, 2.3f, 4.4f)
        for (side in SIDES) {
            push()
            move(side * 0.99f, 1.5f, -0.8f)
            turn(90f, 0f, 0f, 1f)
            drawCookie(0.75f)
            pop()
        }
        drawAt(box, BUMPER, 0f, 2.75f, -0.8f, 0.15f, 0.3f, 0.15f)
        push()
        move(0f, 3.3f, -0.8f)
        turn(90f, 1f, 0f, 0f)
        drawCookie(0.6f)
        pop()
    }

    // endregion

    // region Characters

    private fun drawKid() {
        // Blink while invincible after a crash.
        if (game.phase == Phase.RUNNING && game.invincible > 0f && (game.time * 12f).toInt() % 2 == 0) return
        val outfit = outfit()
        val airborne = game.height > 0f
        reset()
        val shadow = 0.45f / (1f + game.height * 0.5f)
        drawAt(disc, SHADOW, game.x, 0.015f, 0f, shadow, 0.01f, shadow)

        val bob = if (airborne || !game.moving) 0f else abs(sin(game.runPhase)) * 0.06f
        move(game.x, game.height + bob, 0f)
        // On the start screen the kid turns around to show off the outfit.
        turn(180f * titleBlend, 0f, 1f, 0f)
        turn(((game.x - laneX(game.lane)) * 9f).coerceIn(-15f, 15f), 0f, 0f, 1f)
        if (game.bonked) {
            // Knocked flat on the back, with stars circling the head.
            turn(min(game.bonkAge / 0.3f, 1f) * 80f, 1f, 0f, 0f)
            drawKidBody(outfit, legAngle = 0f, armAngle = 150f, tucked = false)
            for (i in 0..2) {
                val angle = game.time * 5f + i * 2.1f
                drawAt(sphere, STAR, cos(angle) * 0.32f, 1.85f, sin(angle) * 0.32f, 0.07f, 0.07f, 0.07f)
            }
        } else if (game.rolling) {
            // Curl up into a ball and roll forwards.
            val progress = 1f - game.rollTime / ROLL_TIME
            move(0f, 0.45f, 0f)
            turn(-progress * 360f, 1f, 0f, 0f)
            scale(0.55f, 0.55f, 0.55f)
            move(0f, -0.8f, 0f)
            drawKidBody(outfit, legAngle = 80f, armAngle = 60f, tucked = true)
        } else if (airborne) {
            drawKidBody(outfit, legAngle = 35f, armAngle = 150f, tucked = false)
        } else {
            val running = if (game.moving) sin(game.runPhase) * 40f else 0f
            drawKidBody(outfit, legAngle = running, armAngle = running * 0.9f, tucked = false)
        }
        drawPowerUps()
    }

    /** A ring of bubbles while the shield is up, a magnet over the kid's head while it works. */
    private fun drawPowerUps() {
        if (game.phase != Phase.RUNNING) return
        reset()
        move(game.x, game.height, 0f)
        if (game.hasShield) {
            for (i in 0..7) {
                val angle = game.time * 3f + i * 0.785f
                val y = 0.9f + sin(game.time * 2f + i) * 0.1f
                drawAt(sphere, SHIELD_BLUE, cos(angle) * 0.65f, y, sin(angle) * 0.65f, 0.08f, 0.08f, 0.08f)
            }
        }
        // The magnet blinks when it is about to run out.
        if (game.magnetTime > 3f || (game.magnetTime > 0f && (game.time * 6f).toInt() % 2 == 0)) {
            push()
            move(0f, 2.15f + sin(game.time * 4f) * 0.06f, 0f)
            for (side in SIDES) {
                drawAt(box, MAGNET_RED, side * 0.13f, 0.05f, 0f, 0.09f, 0.26f, 0.09f)
                drawAt(box, MAGNET_TIP, side * 0.13f, -0.12f, 0f, 0.095f, 0.08f, 0.095f)
            }
            drawAt(box, MAGNET_RED, 0f, 0.18f, 0f, 0.35f, 0.09f, 0.09f)
            pop()
        }
    }

    private fun drawKidBody(outfit: Outfit, legAngle: Float, armAngle: Float, tucked: Boolean) {
        val shirt = outfit.shirt.color
        for (side in SIDES) {
            push()
            move(side * 0.12f, 0.78f, 0f)
            turn(if (tucked) legAngle else side * legAngle, 1f, 0f, 0f)
            draw(limb, outfit.pants.color, 0.09f, 0.72f, 0.09f)
            // Springy shoes glow green while they work.
            drawAt(box, if (game.superJumpTime > 0f) SPRING_SHOE else SHOE, 0f, -0.74f, -0.06f, 0.15f, 0.1f, 0.26f)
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
                drawAt(disc, LINE, 0f, 1.75f, 0f, 0.125f, 0.04f, 0.125f)
                drawAt(sphere, LINE, 0f, 2.07f, 0f, 0.06f, 0.06f, 0.06f)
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

    private fun drawOma() {
        val z = game.omaShownGap
        val phase = game.runPhase * 0.9f + 1.3f
        val swing = if (game.moving) sin(phase) * 30f else 0f
        reset()
        drawAt(disc, SHADOW, game.omaX, 0.015f, z, 0.5f, 0.01f, 0.5f)
        move(game.omaX, if (game.moving) abs(sin(phase)) * 0.05f else 0f, z)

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
        if (game.omaSleepy) {
            // Nightcap, flopping backwards, with a pompom.
            push()
            move(0f, 1.62f, 0.02f)
            turn(35f, 1f, 0f, 0f)
            draw(cone, NIGHTCAP, 0.21f, 0.5f, 0.21f)
            drawAt(sphere, LINE, 0f, 0.5f, 0f, 0.07f, 0.07f, 0.07f)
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

        // Rolling pin raised over her head; swung down when she catches the kid.
        val armAngle = if (game.omaSwing > 0f) {
            170f - 130f * (1f - game.omaSwing / OMA_SWING_TIME)
        } else {
            160f + sin(game.time * 9f) * 20f
        }
        push()
        move(0.24f, 1.27f, 0f)
        turn(armAngle, 1f, 0f, 0f)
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

    // region Matrix stack and drawing

    private fun reset() {
        depth = 0
        Matrix.setIdentityM(stack, 0)
    }

    private fun push() {
        System.arraycopy(stack, depth * 16, stack, depth * 16 + 16, 16)
        depth++
    }

    private fun pop() {
        depth--
    }

    private fun move(x: Float, y: Float, z: Float) = Matrix.translateM(stack, depth * 16, x, y, z)

    private fun turn(degrees: Float, x: Float, y: Float, z: Float) = Matrix.rotateM(stack, depth * 16, degrees, x, y, z)

    private fun scale(x: Float, y: Float, z: Float) = Matrix.scaleM(stack, depth * 16, x, y, z)

    /** Draws [mesh] at the current transform, scaled by the given factors. */
    private fun draw(mesh: Mesh, color: Int, sx: Float, sy: Float, sz: Float) {
        push()
        scale(sx, sy, sz)
        Matrix.multiplyMM(mvp, 0, viewProjection, 0, stack, depth * 16)
        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvp, 0)
        GLES20.glUniformMatrix4fv(uModel, 1, false, stack, depth * 16)
        GLES20.glUniform3f(uColor, red(color), green(color), blue(color))
        mesh.draw(aPosition, aNormal)
        pop()
    }

    private fun drawAt(mesh: Mesh, color: Int, x: Float, y: Float, z: Float, sx: Float, sy: Float, sz: Float) {
        push()
        move(x, y, z)
        draw(mesh, color, sx, sy, sz)
        pop()
    }

    /** Projects a GL-space point to view pixels in [screenX] and [screenY]; false when behind the camera. */
    private fun project(x: Float, y: Float, z: Float): Boolean {
        point[0] = x
        point[1] = y
        point[2] = z
        point[3] = 1f
        Matrix.multiplyMV(projected, 0, viewProjection, 0, point, 0)
        val w = projected[3]
        if (w <= 0.01f) return false
        screenX = (projected[0] / w * 0.5f + 0.5f) * width
        screenY = (0.5f - projected[1] / w * 0.5f) * height
        return true
    }

    // endregion
}

private val SIDES = floatArrayOf(-1f, 1f)
private val WINDOW_OFFSETS = floatArrayOf(-2.2f, 2.2f)
private val VAN_WHEELS_Z = floatArrayOf(-2.2f, 2f)

private fun red(color: Int) = (color shr 16 and 0xFF) / 255f
private fun green(color: Int) = (color shr 8 and 0xFF) / 255f
private fun blue(color: Int) = (color and 0xFF) / 255f

private fun lerp(from: Float, to: Float, t: Float) = from + (to - from) * t

private fun hash(n: Int): Int {
    var h = n * -0x61c88647
    h = h xor (h ushr 15)
    h *= 0x2c1b3c6d
    return (h xor (h ushr 12)) and 0x7FFFFFFF
}

private fun compile(type: Int, source: String): Int {
    val shader = GLES20.glCreateShader(type)
    GLES20.glShaderSource(shader, source)
    GLES20.glCompileShader(shader)
    val status = IntArray(1)
    GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
    check(status[0] != 0) { GLES20.glGetShaderInfoLog(shader) }
    return shader
}

package net.broodjeaap.momrun.game

import android.opengl.GLES20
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

private const val STAR = 0xFFEB3B
private const val SHIELD_BLUE = 0x81D4FA
private const val MAGNET_RED = 0xE53935
private const val MAGNET_TIP = 0xCFD8DC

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

private val CLOUD_X = floatArrayOf(-30f, -8f, 15f, 38f)
private val CLOUD_Y = floatArrayOf(38f, 48f, 34f, 45f)

/**
 * Runs the game on the GL thread and draws it in 3D: the kid runs away from the camera (towards
 * -z in GL space), oma chases from behind, the world scrolls past. Everything is built from boxes,
 * spheres and cylinders with flat colours, simple lighting and fog towards the horizon.
 */
class GameRenderer(
    private val game: GameState,
    private val hud: Hud,
    private val outfit: () -> Outfit,
) : Scene() {
    private var lastFrame = 0L
    private var cameraX = 0f
    /** 1 on the start screen (camera close, kid facing it), 0 while playing; eases in between. */
    private var titleBlend = 1f

    override fun onSurfaceCreated(unused: GL10?, config: EGLConfig?) {
        setupScene(SKY)
        lastFrame = 0L
    }

    override fun onSurfaceChanged(unused: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        camera.perspective(width, height, if (width < height) 68f else 46f, 0.5f, 160f)
    }

    override fun onDrawFrame(unused: GL10?) {
        val now = System.nanoTime()
        val dt = if (lastFrame == 0L) 0f else ((now - lastFrame) / 1_000_000_000f).coerceAtMost(MAX_FRAME_SECONDS)
        lastFrame = now
        game.update(dt)

        updateCamera(dt)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        drawSky()
        fog(FOG_START, FOG_END)
        lit(true)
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
        look(
            eyeX, eyeY, eyeZ,
            cameraX * 0.9f, lerp(0.8f + game.height * 0.3f, TITLE_LOOK_Y, titleBlend), lerp(-10f, TITLE_LOOK_Z, titleBlend),
        )
    }

    private fun publishHud() {
        hud.runId = game.runId
        hud.cookies = game.cookieCount
        hud.record = game.record
        hud.meters = game.distance.toInt()
        hud.runSeconds = game.runTime
        hud.cleanSeconds = game.cleanTime
        hud.jumps = game.jumps
        hud.rolls = game.rolls
        hud.laneSwitches = game.laneSwitches
        hud.crashes = game.crashes
        hud.shieldSaves = game.shieldSaves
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
        if (camera.project(game.x, game.height + 2.2f, 0f)) {
            hud.messageX = camera.screenX
            hud.messageY = camera.screenY
        }
        if (camera.project(game.omaX, 2.1f, game.omaShownGap)) {
            hud.shoutX = camera.screenX
            hud.shoutY = camera.screenY
        }
        hud.shout = game.shout
        hud.phase = game.phase
    }

    // region Scenery

    private fun drawSky() {
        fog(1000f, 2000f)
        lit(false)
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
        // Springy shoes glow green while they work.
        val springs = game.superJumpTime > 0f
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
            drawKidBody(outfit, legAngle = 0f, armAngle = 150f, tucked = false, springShoes = springs)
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
            drawKidBody(outfit, legAngle = 80f, armAngle = 60f, tucked = true, springShoes = springs)
        } else if (airborne) {
            drawKidBody(outfit, legAngle = 35f, armAngle = 150f, tucked = false, springShoes = springs)
        } else {
            val running = if (game.moving) sin(game.runPhase) * 40f else 0f
            drawKidBody(outfit, legAngle = running, armAngle = running * 0.9f, tucked = false, springShoes = springs)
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

    private fun drawOma() {
        val z = game.omaShownGap
        val phase = game.runPhase * 0.9f + 1.3f
        val swing = if (game.moving) sin(phase) * 30f else 0f
        reset()
        drawAt(disc, SHADOW, game.omaX, 0.015f, z, 0.5f, 0.01f, 0.5f)
        move(game.omaX, if (game.moving) abs(sin(phase)) * 0.05f else 0f, z)

        // Rolling pin raised over her head; swung down when she catches the kid.
        val pinAngle = if (game.omaSwing > 0f) {
            170f - 130f * (1f - game.omaSwing / OMA_SWING_TIME)
        } else {
            160f + sin(game.time * 9f) * 20f
        }
        drawOmaBody(swing, pinAngle, game.omaSleepy)
    }

    // endregion
}

private val SIDES = floatArrayOf(-1f, 1f)
private val WINDOW_OFFSETS = floatArrayOf(-2.2f, 2.2f)
private val VAN_WHEELS_Z = floatArrayOf(-2.2f, 2f)

private fun lerp(from: Float, to: Float, t: Float) = from + (to - from) * t

private fun hash(n: Int): Int {
    var h = n * -0x61c88647
    h = h xor (h ushr 15)
    h *= 0x2c1b3c6d
    return (h xor (h ushr 12)) and 0x7FFFFFFF
}

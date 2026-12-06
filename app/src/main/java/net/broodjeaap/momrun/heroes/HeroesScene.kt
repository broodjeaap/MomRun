package net.broodjeaap.momrun.heroes

import android.opengl.GLES20
import net.broodjeaap.momrun.game.Camera
import net.broodjeaap.momrun.game.Scene
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

private const val BACKGROUND = 0x2E3B2C
private const val FOV = 30f
private const val MAX_FRAME_SECONDS = 0.05f

private const val EARTH = 0x6D4C41
private const val EYE = 0x212121
private const val WHITE = 0xFFFFFF
private const val GOLD = 0xFFD54F
private const val MONSTER_BLUE = 0x1E88E5
private const val MONSTER_DARK = 0x1565C0
private const val MOUTH = 0x3E2723
private const val GINGER = 0xC17A3A
private const val CHOCOLATE = 0x5D3A1A
private const val CHOCOLATE_LIGHT = 0x7B4A2A
private const val STEEL = 0xB0BEC5
private const val PLUME = 0xE53935
private const val WOOD = 0x8D6E63
private const val IRON = 0x37474F
private const val FUSE = 0xFF6D00
private const val UNICORN = 0xFAFAFA
private const val CAT = 0x455A64
private const val CAT_EYE = 0xFFEB3B
private const val PORCELAIN = 0xFFF3E0
private const val PATTERN = 0x1E88E5
private const val YARN = 0xE91E63
private const val YARN_DARK = 0xAD1457
private const val YARN_BALL = 0x4FC3F7
private const val NEEDLE = 0x9E9E9E
private const val CAPE = 0xC62828
private val RAINBOW = intArrayOf(0xE53935, 0xFB8C00, 0xFDD835, 0x43A047, 0x1E88E5, 0x8E24AA)
private val SIDES = floatArrayOf(-1f, 1f)

/** Aims [camera] from the south at a board centred on the origin; the GL and main threads share it. */
internal fun aimAtBoard(camera: Camera, width: Int, height: Int, eyeY: Float, eyeZ: Float, atZ: Float) {
    camera.perspective(width, height, FOV, 1f, 100f)
    camera.lookAt(0f, eyeY, eyeZ, 0f, 0f, atZ)
}

/** Where the middle of column or row [index] of a board [count] tiles long lies, the board being centred on the origin. */
internal fun tileCenter(index: Int, count: Int) = index - count / 2f + 0.5f

/**
 * The tile of a [columns] x [rows] board (1 per tile, centred on the origin) under view pixel ([x], [y]),
 * where the line of sight is at height [planeY].
 */
internal fun Camera.tileAt(x: Float, y: Float, columns: Int, rows: Int, planeY: Float = 0f): Point? =
    if (ground(x, y, planeY)) Point(floor(groundX + columns / 2f).toInt(), floor(groundZ + rows / 2f).toInt()) else null

/**
 * What the Koekjeshelden boards share: a fixed camera looking down at a board of 1 by 1 tiles,
 * and the soldiers of both sides. [aim] is also used on the main thread for taps and labels.
 */
abstract class HeroesScene(val aim: (Camera, Int, Int) -> Unit) : Scene() {
    private var lastFrame = 0L
    private val start = System.nanoTime()

    override fun onSurfaceCreated(unused: GL10?, config: EGLConfig?) {
        setupScene(BACKGROUND)
        lastFrame = 0L
    }

    override fun onSurfaceChanged(unused: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        aim(camera, width, height)
    }

    final override fun onDrawFrame(unused: GL10?) {
        val now = System.nanoTime()
        val dt = if (lastFrame == 0L) 0f else min((now - lastFrame) / 1_000_000_000f, MAX_FRAME_SECONDS)
        lastFrame = now
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        reset()
        drawFrame((now - start) / 1_000_000_000f, dt)
    }

    /** Draws one frame; [time] in seconds since the scene started, [dt] since the last frame. */
    protected abstract fun drawFrame(time: Float, dt: Float)

    /** A flat disc lying on the ground, for tiles' rings and markers. */
    protected fun drawRing(color: Int, x: Float, z: Float, radius: Float, y: Float = 0.02f) =
        drawAt(disc, color, x, y, z, radius, 0.03f, radius)

    /** The earth under a [columns] x [rows] board, its top 0.2 below the tiles' tops at height 0. */
    protected fun drawSlab(columns: Int, rows: Int) =
        drawAt(box, EARTH, 0f, -0.4f, 0f, columns + 0.24f, 0.4f, rows + 0.24f)

    /** A tile of the board, [size] wide, whose top is at height [top]. */
    protected fun drawTile(color: Int, x: Float, z: Float, top: Float = 0f, size: Float = 1f) =
        drawAt(box, color, x, (top - 0.2f) / 2f, z, size, top + 0.2f, size)

    /**
     * A soldier about 1 high, standing on the local origin and facing -z. [walk] swings the legs,
     * [time] keeps it breathing and fidgeting.
     */
    protected fun drawUnit(type: UnitType, time: Float, walk: Float) {
        val swing = sin(walk) * 35f
        when (type) {
            UnitType.MONSTER -> drawMonster(time, swing)
            UnitType.GINGER -> drawGinger(swing)
            UnitType.KNIGHT -> drawKnight(swing)
            UnitType.CANNON -> drawCannon(time)
            UnitType.UNICORN -> drawUnicorn(swing)
            UnitType.KNITTER -> drawOma(0.6f, swing, 40f + sin(time * 3f) * 15f, yarn = true)
            UnitType.CAT -> drawCat(time, swing)
            UnitType.TEAPOT -> drawTeapot(swing)
            UnitType.YARN -> drawYarn(time, swing)
            UnitType.ROLLER -> drawOma(0.65f, swing, 130f + sin(time * 5f) * 30f)
            UnitType.BOSS -> drawOma(0.85f, swing, 150f + sin(time * 4f) * 20f, crown = true)
        }
    }

    private fun drawEyes(y: Float, z: Float, spread: Float, size: Float) {
        for (side in SIDES) {
            drawAt(sphere, WHITE, side * spread, y, z, size, size, size * 0.8f)
            drawAt(sphere, EYE, side * spread, y, z - size * 0.7f, size * 0.45f, size * 0.45f, size * 0.3f)
        }
    }

    /** Leg hanging from the hip at ([x], [y], [z]) down to the ground, swung by [swing] degrees. */
    protected fun drawLeg(color: Int, x: Float, y: Float, z: Float, swing: Float, radius: Float) {
        push()
        move(x, y, z)
        turn(swing, 1f, 0f, 0f)
        draw(limb, color, radius, y, radius)
        pop()
    }

    private fun drawMonster(time: Float, swing: Float) {
        for (side in SIDES) drawAt(sphere, MONSTER_DARK, side * 0.15f, 0.06f + if (side * swing > 0f) 0.03f else 0f, -0.05f, 0.12f, 0.07f, 0.15f)
        drawAt(sphere, MONSTER_BLUE, 0f, 0.45f, 0f, 0.38f, 0.42f, 0.36f)
        for (side in SIDES) {
            push()
            move(side * 0.34f, 0.6f, 0f)
            turn(side * 35f, 0f, 0f, 1f)
            turn(30f + sin(time * 6f + side) * 15f, 1f, 0f, 0f)
            draw(limb, MONSTER_BLUE, 0.08f, 0.3f, 0.08f)
            pop()
        }
        // Googly eyes on top, wobbling.
        for (side in SIDES) {
            val wobble = sin(time * 7f + side * 2f) * 0.02f
            drawAt(sphere, WHITE, side * 0.13f, 0.88f, -0.12f, 0.12f, 0.12f, 0.12f)
            drawAt(sphere, EYE, side * 0.12f + wobble, 0.88f, -0.23f, 0.05f, 0.05f, 0.03f)
        }
        drawAt(sphere, MOUTH, 0f, 0.4f, -0.3f, 0.22f, 0.12f, 0.08f)
        push()
        move(0f, 0.38f, -0.36f)
        turn(80f, 1f, 0f, 0f)
        drawCookie(0.13f)
        pop()
    }

    private fun drawGinger(swing: Float) {
        for (side in SIDES) drawLeg(GINGER, side * 0.1f, 0.35f, 0f, side * swing, 0.09f)
        drawAt(sphere, GINGER, 0f, 0.55f, 0f, 0.24f, 0.28f, 0.13f)
        for (side in SIDES) {
            push()
            move(side * 0.2f, 0.68f, 0f)
            turn(side * 70f, 0f, 0f, 1f)
            turn(-side * swing * 0.5f, 1f, 0f, 0f)
            draw(limb, GINGER, 0.08f, 0.25f, 0.08f)
            drawAt(box, WHITE, 0f, -0.2f, 0f, 0.17f, 0.03f, 0.17f)
            pop()
        }
        drawAt(sphere, GINGER, 0f, 0.95f, 0f, 0.2f, 0.2f, 0.13f)
        for (y in floatArrayOf(0.62f, 0.48f)) drawAt(sphere, WHITE, 0f, y, -0.12f, 0.04f, 0.04f, 0.03f)
        for (side in SIDES) drawAt(sphere, WHITE, side * 0.07f, 0.99f, -0.12f, 0.035f, 0.035f, 0.02f)
        drawAt(box, WHITE, 0f, 0.89f, -0.12f, 0.1f, 0.02f, 0.02f)
    }

    private fun drawKnight(swing: Float) {
        for (side in SIDES) drawLeg(CHOCOLATE, side * 0.1f, 0.4f, 0f, side * swing, 0.08f)
        drawAt(box, CHOCOLATE_LIGHT, 0f, 0.62f, 0f, 0.4f, 0.44f, 0.26f)
        drawAt(box, STEEL, 0f, 0.42f, 0f, 0.42f, 0.06f, 0.28f)
        drawAt(sphere, STEEL, 0f, 0.98f, 0f, 0.19f, 0.2f, 0.19f)
        drawAt(box, EYE, 0f, 0.98f, -0.17f, 0.22f, 0.04f, 0.04f)
        drawAt(sphere, PLUME, 0f, 1.18f, 0.02f, 0.05f, 0.1f, 0.15f)
        // A shield with a cookie on it, and a sword.
        push()
        move(-0.28f, 0.6f, -0.16f)
        turn(90f, 1f, 0f, 0f)
        draw(disc, GOLD, 0.2f, 0.05f, 0.2f)
        move(0f, -0.04f, 0f)
        drawCookie(0.11f)
        pop()
        push()
        move(0.3f, 0.55f, -0.1f)
        turn(-25f - swing * 0.3f, 1f, 0f, 0f)
        drawAt(box, GOLD, 0f, 0f, 0f, 0.16f, 0.04f, 0.06f)
        drawAt(box, STEEL, 0f, 0.27f, 0f, 0.05f, 0.5f, 0.03f)
        pop()
    }

    private fun drawCannon(time: Float) {
        for (side in SIDES) {
            push()
            move(side * 0.3f, 0.25f, 0.05f)
            turn(90f, 0f, 0f, 1f)
            draw(disc, WOOD, 0.25f, 0.08f, 0.25f)
            draw(disc, IRON, 0.07f, 0.1f, 0.07f)
            pop()
        }
        drawAt(box, WOOD, 0f, 0.3f, 0.05f, 0.42f, 0.15f, 0.5f)
        push()
        move(0f, 0.42f, 0.2f)
        turn(110f, 1f, 0f, 0f)
        draw(limb, IRON, 0.13f, 0.62f, 0.13f)
        drawAt(disc, IRON, 0f, -0.6f, 0f, 0.16f, 0.06f, 0.16f)
        pop()
        val glow = 0.05f + (sin(time * 12f) * 0.5f + 0.5f) * 0.03f
        drawAt(sphere, FUSE, 0f, 0.55f, 0.25f, glow, glow, glow)
        for (i in 0..2) drawAt(sphere, EYE, 0.22f - i * 0.15f, 0.08f, 0.45f, 0.08f, 0.08f, 0.08f)
    }

    private fun drawUnicorn(swing: Float) {
        push()
        scale(1.1f, 1.1f, 1.1f)
        for (side in SIDES) for (end in SIDES) {
            drawLeg(UNICORN, side * 0.1f, 0.55f, end * 0.25f, side * end * swing, 0.05f)
        }
        drawAt(sphere, UNICORN, 0f, 0.62f, 0f, 0.22f, 0.22f, 0.42f)
        drawAt(sphere, UNICORN, 0f, 0.86f, -0.36f, 0.11f, 0.2f, 0.11f)
        drawAt(sphere, UNICORN, 0f, 1.02f, -0.47f, 0.12f, 0.12f, 0.2f)
        for (side in SIDES) drawAt(sphere, EYE, side * 0.09f, 1.06f, -0.52f, 0.025f, 0.03f, 0.025f)
        push()
        move(0f, 1.1f, -0.54f)
        turn(-35f, 1f, 0f, 0f)
        draw(cone, GOLD, 0.04f, 0.26f, 0.04f)
        pop()
        for ((i, color) in RAINBOW.withIndex()) {
            drawAt(sphere, color, 0f, 1.08f - i * 0.06f, -0.38f + i * 0.04f, 0.05f, 0.05f, 0.05f)
            drawAt(sphere, color, 0f, 0.68f - i * 0.07f, 0.44f + i * 0.03f, 0.05f, 0.05f, 0.05f)
        }
        pop()
    }

    private fun drawCat(time: Float, swing: Float) {
        for (side in SIDES) for (end in SIDES) {
            drawLeg(CAT, side * 0.08f, 0.22f, end * 0.17f, side * end * swing, 0.045f)
        }
        drawAt(sphere, CAT, 0f, 0.3f, 0f, 0.16f, 0.17f, 0.3f)
        drawAt(sphere, CAT, 0f, 0.5f, -0.3f, 0.16f, 0.15f, 0.15f)
        for (side in SIDES) {
            drawAt(cone, CAT, side * 0.09f, 0.58f, -0.3f, 0.06f, 0.13f, 0.05f)
            drawAt(sphere, CAT_EYE, side * 0.06f, 0.53f, -0.43f, 0.04f, 0.035f, 0.02f)
            drawAt(box, EYE, side * 0.06f, 0.53f, -0.45f, 0.012f, 0.05f, 0.01f)
            // Angry brows.
            push()
            move(side * 0.065f, 0.585f, -0.43f)
            turn(side * 25f, 0f, 0f, 1f)
            draw(box, EYE, 0.08f, 0.015f, 0.015f)
            pop()
        }
        push()
        move(0f, 0.36f, 0.27f)
        turn(150f + sin(time * 5f) * 15f, 1f, 0f, 0f)
        draw(limb, CAT, 0.035f, 0.35f, 0.035f)
        pop()
    }

    private fun drawTeapot(swing: Float) {
        push()
        scale(1.1f, 1.1f, 1.1f)
        for (side in SIDES) drawLeg(PORCELAIN, side * 0.15f, 0.22f, 0f, side * swing, 0.07f)
        drawAt(sphere, PORCELAIN, 0f, 0.5f, 0f, 0.38f, 0.32f, 0.38f)
        drawAt(disc, PATTERN, 0f, 0.5f, 0f, 0.385f, 0.06f, 0.385f)
        drawAt(disc, PORCELAIN, 0f, 0.82f, 0f, 0.22f, 0.06f, 0.22f)
        drawAt(sphere, PATTERN, 0f, 0.89f, 0f, 0.06f, 0.06f, 0.06f)
        push()
        move(0.3f, 0.5f, 0f)
        turn(130f, 0f, 0f, 1f)
        draw(limb, PORCELAIN, 0.06f, 0.35f, 0.06f)
        pop()
        drawAt(box, PORCELAIN, -0.45f, 0.5f, 0f, 0.06f, 0.3f, 0.06f)
        for (y in floatArrayOf(0.35f, 0.65f)) drawAt(box, PORCELAIN, -0.4f, y, 0f, 0.12f, 0.05f, 0.06f)
        for (side in SIDES) {
            drawAt(sphere, EYE, side * 0.12f, 0.6f, -0.33f, 0.05f, 0.05f, 0.03f)
            push()
            move(side * 0.12f, 0.67f, -0.32f)
            turn(side * 20f, 0f, 0f, 1f)
            draw(box, EYE, 0.1f, 0.02f, 0.02f)
            pop()
        }
        drawAt(box, EYE, 0f, 0.4f, -0.36f, 0.14f, 0.03f, 0.02f)
        pop()
    }

    private fun drawYarn(time: Float, swing: Float) {
        for (side in SIDES) drawLeg(YARN_DARK, side * 0.12f, 0.22f, 0f, side * swing, 0.06f)
        drawAt(sphere, YARN, 0f, 0.5f, 0f, 0.32f, 0.32f, 0.32f)
        for (i in 0..2) {
            push()
            move(0f, 0.5f, 0f)
            turn(i * 60f, 0f, 1f, 0f)
            turn(70f, 1f, 0f, 0f)
            draw(disc, YARN_DARK, 0.325f, 0.03f, 0.325f)
            pop()
        }
        drawEyes(0.58f, -0.27f, 0.1f, 0.07f)
        // A ball of wool held up high, ready to throw.
        push()
        move(0.3f, 0.6f, 0f)
        turn(150f + sin(time * 4f) * 20f, 1f, 0f, 0f)
        draw(limb, YARN, 0.05f, 0.3f, 0.05f)
        drawAt(sphere, YARN_BALL, 0f, -0.36f, 0f, 0.1f, 0.1f, 0.1f)
        pop()
    }

    private fun drawOma(size: Float, swing: Float, pinAngle: Float, yarn: Boolean = false, crown: Boolean = false) {
        push()
        scale(size, size, size)
        drawOmaBody(swing, pinAngle, sleepy = false)
        if (crown) {
            drawAt(disc, GOLD, 0f, 1.72f, 0.02f, 0.17f, 0.1f, 0.17f)
            for (i in 0..4) {
                val angle = i * 1.2566f
                drawAt(cone, GOLD, cos(angle) * 0.14f, 1.76f, 0.02f + sin(angle) * 0.14f, 0.05f, 0.14f, 0.05f)
            }
            drawAt(box, CAPE, 0f, 0.85f, 0.3f, 0.55f, 0.95f, 0.04f)
        }
        if (yarn) {
            drawAt(sphere, YARN, -0.3f, 0.15f, -0.3f, 0.15f, 0.15f, 0.15f)
            for (side in SIDES) {
                push()
                move(-0.3f, 0.2f, -0.3f)
                turn(side * 30f, 0f, 0f, 1f)
                draw(box, NEEDLE, 0.025f, 0.5f, 0.025f)
                pop()
            }
        }
        pop()
    }
}

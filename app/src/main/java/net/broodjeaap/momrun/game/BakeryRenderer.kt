package net.broodjeaap.momrun.game

import android.opengl.GLES20
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** The bakery view is this many times as tall as it is wide. */
const val BAKERY_VIEW_HEIGHT = 1.36f
/** The big cookie monster plus at most four mini-monsters; the big one comes first in [BakeryFrame]. */
const val MAX_MONSTERS = 5
const val MOOD_HAPPY = 0
const val MOOD_SICK = 1
const val MOOD_FIRE = 2

private const val FOV = 34f
private const val EYE_X = 0.5f
private const val EYE_Y = 2.6f
private const val EYE_Z = 1.6f
private const val AT_X = 0.5f
private const val AT_Y = 0f
private const val AT_Z = 0.2f
/** Floats per cookie in [BakeryFrame.cookieData]: ground x, ground z, lift, flight, radius, age. */
const val COOKIE_FLOATS = 6
/** Floats per monster in [BakeryFrame.monsterData]: x, z, radius, look x, look z, chomp. */
const val MONSTER_FLOATS = 6

/** Height of the pipe's mouth, where thrown cookies start their arc. */
private const val PIPE_HEIGHT = 0.09f
private const val BELT_START = 0.4f
private const val BELT_END = 0.8f
private const val BELT_Z = -0.38f
private const val BELT_TOP = 0.1f
private const val BELT_SPACING = 0.055f
private const val BELT_COOKIE = 0.026f
private const val FACTORY_X = 0.22f
private const val FACTORY_Z = -0.42f

private const val WALL = 0xFFE0B2
private const val TILE_LIGHT = 0xF3E5D0
private const val TILE_DARK = 0xE0C4A2
private const val SKIRTING = 0x8D6E63
private const val PLANK = 0xD7A86E
private const val PLANK_ALT = 0xCC9A5E
private const val PLANK_GAP = 0x8B5E34
private const val RIM = 0x8D6E63
private const val SHADOW = 0x9A7650
private const val BRICK = 0xC0533A
private const val ROOF_BROWN = 0x6D3B2A
private const val DOOR = 0x3E2723
private const val WINDOW_GLOW = 0xFFF59D
private const val SMOKE = 0xF5F5F5
private const val BELT_DARK = 0x455A64
private const val BELT_SLAT = 0x78909C
private const val ROLLER = 0x90A4AE
private const val PIPE_GREY = 0x78909C
private const val PIPE_DARK = 0x37474F

private const val DOUGH = 0xE0A96D
private const val ICING = 0xF48FB1
private const val CHOCO_DOUGH = 0x6D4C41
private const val CHOCO_CHIP = 0x2E1B12
private const val BROCCOLI_GREEN = 0x7CB342
private const val BROCCOLI_DARK = 0x33691E
private const val BURST_YELLOW = 0xFFEB3B
private const val BURST_RED = 0xE53935
private const val SPICY_RED = 0xD32F2F
private const val FLAME = 0xFF9800
private const val FLAME_TIP = 0xFFEB3B
private const val GOLD = 0xFFC107
private const val GOLD_DARK = 0xFF8F00
private const val GOLD_GLOW = 0xFFE57F
private const val WHITE = 0xFFFFFF
private val SPRINKLES = intArrayOf(0x64B5F6, 0xFFF176, 0x81C784, 0xFFFFFF, 0xBA68C8)
private val RAINBOW = intArrayOf(0xE53935, 0xFF9800, 0xFFEB3B, 0x43A047, 0x1E88E5, 0x8E24AA)
private val SPOT_X = floatArrayOf(-0.3f, 0.2f, 0.35f, -0.05f, -0.35f, 0.1f, 0.25f)
private val SPOT_Z = floatArrayOf(-0.25f, -0.35f, 0.05f, 0.3f, 0.15f, -0.05f, 0.3f)

private const val MONSTER_BLUE = 0x1E88E5
private const val MONSTER_FUR = 0x1565C0
private const val FIRE_ORANGE = 0xFF7043
private const val FIRE_FUR = 0xE64A19
private const val SICK_GREEN = 0x9CCC65
private const val SICK_FUR = 0x689F38
private const val MINI_PURPLE = 0x8E24AA
private const val MINI_FUR = 0x6A1B9A
private const val MOUTH_DARK = 0x1A1A1A
private const val PUPIL = 0x111111

private val SIDES = floatArrayOf(-1f, 1f)
private val KINDS = CookieKind.entries

/**
 * Aims [camera] at the bakery. The GL thread draws with it and the main thread turns touches and
 * text positions with it, so both must use this one function to always agree.
 */
fun aimBakeryCamera(camera: Camera, width: Int, height: Int) {
    camera.perspective(width, height, FOV, 1.5f, 8f)
    camera.lookAt(EYE_X, EYE_Y, EYE_Z, AT_X, AT_Y, AT_Z)
}

/**
 * Everything the bakery scene shows, in field coordinates (x across, z = the field's y towards
 * the camera, heights up). The main thread fills one in every frame; the GL thread copies it.
 */
class BakeryFrame {
    var cookies = 0
    var cookieData = FloatArray(COOKIE_FLOATS * 64)
        private set
    /** Per cookie: kind ordinal and a seed for its sprinkles. */
    var cookieInts = IntArray(2 * 64)
        private set
    val belt = IntArray(BELT_LENGTH)
    /** How far the belt has moved towards the pipe, 0 to 1 cookie. */
    var beltShift = 1f
    var pulse = 1f
    var rainbow = false
    /** The big monster plus the mini-monsters that are in play. */
    var monsters = 0
    val monsterData = FloatArray(MONSTER_FLOATS * MAX_MONSTERS)
    val moods = IntArray(MAX_MONSTERS)

    fun room(count: Int) {
        if (cookieInts.size >= 2 * count) return
        cookieData = cookieData.copyOf(COOKIE_FLOATS * count * 2)
        cookieInts = cookieInts.copyOf(2 * count * 2)
    }

    fun copyFrom(other: BakeryFrame) {
        room(other.cookies)
        cookies = other.cookies
        System.arraycopy(other.cookieData, 0, cookieData, 0, cookies * COOKIE_FLOATS)
        System.arraycopy(other.cookieInts, 0, cookieInts, 0, cookies * 2)
        System.arraycopy(other.belt, 0, belt, 0, BELT_LENGTH)
        beltShift = other.beltShift
        pulse = other.pulse
        rainbow = other.rainbow
        monsters = other.monsters
        System.arraycopy(other.monsterData, 0, monsterData, 0, monsterData.size)
        System.arraycopy(other.moods, 0, moods, 0, moods.size)
    }
}

/**
 * Oma's bakery in 3D, seen from above at a slant: the factory with its smoking chimney and
 * conveyor belt at the back, a pipe throwing cookies onto the wooden eating floor in front, and
 * the cookie monsters eating them.
 */
class BakeryRenderer : Scene() {
    private val lock = Any()
    private val shared = BakeryFrame()
    private val frame = BakeryFrame()
    private val start = System.nanoTime()

    /** Main thread: fills in what the next frame shows. */
    fun publish(fill: BakeryFrame.() -> Unit) = synchronized(lock) { shared.fill() }

    override fun onSurfaceCreated(unused: GL10?, config: EGLConfig?) {
        setupScene(WALL)
    }

    override fun onSurfaceChanged(unused: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        aimBakeryCamera(camera, width, height)
        look(EYE_X, EYE_Y, EYE_Z, AT_X, AT_Y, AT_Z)
    }

    override fun onDrawFrame(unused: GL10?) {
        synchronized(lock) { frame.copyFrom(shared) }
        val time = (System.nanoTime() - start) / 1_000_000_000f
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        reset()
        drawRoom()
        drawField(time)
        drawFactory(time)
        drawBelt(time)
        for (i in 0 until frame.cookies) drawFloorCookie(i, time)
        for (i in 0 until frame.monsters) drawMonster(i, time)
    }

    /** Kitchen tiles around the field and a skirting board along the back. */
    private fun drawRoom() {
        drawAt(box, TILE_LIGHT, 0.5f, -0.052f, 0.3f, 3f, 0.04f, 2.4f)
        for (i in -5..14) for (j in -7..12) {
            val x = i * 0.1f + 0.05f
            val z = j * 0.1f + 0.05f
            if ((i + j) % 2 != 0 || (x in 0f..1f && z in 0f..FIELD_HEIGHT)) continue
            drawAt(box, TILE_DARK, x, -0.03f, z, 0.1f, 0.004f, 0.1f)
        }
        drawAt(box, SKIRTING, 0.5f, -0.01f, -0.71f, 3f, 0.05f, 0.02f)
    }

    /** The raised wooden floor the monsters eat from, with a rim that goes rainbow in rainbow time. */
    private fun drawField(time: Float) {
        drawAt(box, PLANK_GAP, 0.5f, -0.019f, FIELD_HEIGHT / 2f, 1f, 0.03f, FIELD_HEIGHT)
        var z = 0.05f
        var row = 0
        while (z < FIELD_HEIGHT) {
            // Two boards per row, their joint staggered from row to row.
            val joint = 0.22f + (row * 0.37f) % 0.6f
            val color = if (row % 2 == 0) PLANK else PLANK_ALT
            drawAt(box, color, joint / 2f, -0.01f, z, joint - 0.006f, 0.02f, 0.092f)
            drawAt(box, color, (1f + joint) / 2f, -0.01f, z, 1f - joint - 0.006f, 0.02f, 0.092f)
            z += 0.1f
            row++
        }
        if (!frame.rainbow) {
            lit(true)
            drawAt(box, RIM, -0.0125f, 0.005f, FIELD_HEIGHT / 2f, 0.025f, 0.05f, FIELD_HEIGHT + 0.05f)
            drawAt(box, RIM, 1.0125f, 0.005f, FIELD_HEIGHT / 2f, 0.025f, 0.05f, FIELD_HEIGHT + 0.05f)
            drawAt(box, RIM, 0.5f, 0.005f, -0.0125f, 1f, 0.05f, 0.025f)
            drawAt(box, RIM, 0.5f, 0.005f, FIELD_HEIGHT + 0.0125f, 1f, 0.05f, 0.025f)
            return
        }
        // Rainbow time: a glowing rim of coloured blocks that runs around the floor.
        lit(false)
        val segments = 12
        val step = (time * 8f).toInt()
        for (s in 0 until segments) {
            val along = (s + 0.5f) / segments
            val length = 1f / segments
            drawAt(box, RAINBOW[(s + step) % RAINBOW.size], along, 0.02f, -0.015f, length, 0.08f, 0.03f)
            drawAt(box, RAINBOW[(s + 3 + step) % RAINBOW.size], along, 0.02f, FIELD_HEIGHT + 0.015f, length, 0.08f, 0.03f)
            drawAt(box, RAINBOW[(s + 6 + step) % RAINBOW.size], -0.015f, 0.02f, along * FIELD_HEIGHT, 0.03f, 0.08f, length * FIELD_HEIGHT)
            drawAt(box, RAINBOW[(s + 9 + step) % RAINBOW.size], 1.015f, 0.02f, along * FIELD_HEIGHT, 0.03f, 0.08f, length * FIELD_HEIGHT)
        }
        lit(true)
    }

    /** The brick factory with a gable roof, glowing windows and a smoking chimney; it bounces when tapped. */
    private fun drawFactory(time: Float) {
        push()
        move(FACTORY_X, -0.03f, FACTORY_Z)
        scale(frame.pulse, frame.pulse, frame.pulse)
        drawAt(box, BRICK, 0f, 0.15f, 0f, 0.34f, 0.3f, 0.26f)
        drawAt(roof, ROOF_BROWN, 0f, 0.3f, 0f, 0.4f, 0.14f, 0.32f)
        drawAt(box, BRICK, 0.09f, 0.36f, -0.04f, 0.05f, 0.2f, 0.05f)
        drawAt(box, PIPE_DARK, 0.09f, 0.465f, -0.04f, 0.065f, 0.02f, 0.065f)
        // Front: door in the middle, a window on each side, the bakery cookie up in the gable.
        drawAt(box, DOOR, 0f, 0.07f, 0.13f, 0.075f, 0.14f, 0.01f)
        lit(false)
        for (side in SIDES) drawAt(box, WINDOW_GLOW, side * 0.1f, 0.17f, 0.13f, 0.065f, 0.07f, 0.01f)
        lit(true)
        push()
        move(0f, 0.34f, 0.165f)
        turn(90f, 1f, 0f, 0f)
        drawKind(CookieKind.NORMAL, 0.045f, 3, time)
        pop()
        // Hatch in the side wall where the belt comes out.
        drawAt(box, DOOR, 0.171f, 0.12f, 0.04f, 0.01f, 0.07f, 0.1f)
        pop()

        for (i in 0..2) {
            val rise = (time * 0.35f + i / 3f) % 1f
            val size = (0.022f + rise * 0.035f) * (1f - rise * rise * rise)
            drawAt(
                sphere, SMOKE,
                FACTORY_X + 0.09f + sin(time + i) * 0.015f, 0.46f + rise * 0.3f, FACTORY_Z - 0.04f,
                size, size, size,
            )
        }
    }

    /** The conveyor belt with the next cookies, the hopper and the pipe to the eating floor. */
    private fun drawBelt(time: Float) {
        val length = BELT_END - BELT_START
        val middle = (BELT_START + BELT_END) / 2f
        for (x in floatArrayOf(BELT_START + 0.04f, BELT_END - 0.04f)) {
            drawAt(box, PIPE_DARK, x, 0.03f, BELT_Z, 0.02f, 0.12f, 0.06f)
        }
        drawAt(box, BELT_DARK, middle, BELT_TOP - 0.015f, BELT_Z, length, 0.03f, 0.09f)
        for (side in SIDES) drawAt(box, ROLLER, middle, BELT_TOP + 0.006f, BELT_Z + side * 0.05f, length, 0.024f, 0.008f)
        for (x in floatArrayOf(BELT_START, BELT_END)) {
            push()
            move(x, BELT_TOP - 0.015f, BELT_Z)
            turn(90f, 1f, 0f, 0f)
            draw(disc, ROLLER, 0.02f, 0.1f, 0.02f)
            pop()
        }
        // Slats move along with the cookies, so the belt is seen to run.
        val shift = frame.beltShift * BELT_SPACING
        for (k in 0 until 16) {
            val x = BELT_START + (k * BELT_SPACING / 2f + shift) % length
            drawAt(box, BELT_SLAT, x, BELT_TOP + 0.001f, BELT_Z, 0.01f, 0.003f, 0.085f)
        }
        for (i in 0 until BELT_LENGTH) {
            val x = BELT_END - (i + 1f - frame.beltShift) * BELT_SPACING
            if (x < BELT_START + BELT_COOKIE) break
            push()
            move(x, BELT_TOP + BELT_COOKIE * 0.13f + 0.002f, BELT_Z)
            drawKind(KINDS[frame.belt[i]], BELT_COOKIE, i * 977, time)
            pop()
        }

        // Hopper at the end of the belt, then the pipe forward to the floor.
        push()
        move(PIPE_X, 0.16f, BELT_Z)
        turn(180f, 1f, 0f, 0f)
        draw(dress, PIPE_GREY, 0.055f, 0.07f, 0.055f)
        pop()
        push()
        move(PIPE_X, PIPE_HEIGHT, BELT_Z)
        turn(-90f, 1f, 0f, 0f)
        draw(limb, PIPE_GREY, 0.028f, -BELT_Z - 0.01f, 0.028f)
        pop()
        push()
        move(PIPE_X, PIPE_HEIGHT, -0.015f)
        turn(90f, 1f, 0f, 0f)
        draw(disc, PIPE_DARK, 0.038f, 0.025f, 0.038f)
        pop()
        drawAt(box, PIPE_DARK, PIPE_X, 0.03f, -0.2f, 0.02f, 0.12f, 0.02f)
    }

    private fun drawFloorCookie(i: Int, time: Float) {
        val data = frame.cookieData
        val o = i * COOKIE_FLOATS
        val x = data[o]
        val z = data[o + 1]
        val lift = data[o + 2]
        val flight = data[o + 3]
        val radius = data[o + 4]
        val age = data[o + 5]
        val kind = KINDS[frame.cookieInts[i * 2]]
        val seed = frame.cookieInts[i * 2 + 1]
        val flying = flight < 1f
        // Thrown cookies leave the pipe's mouth, so their arc starts at its height.
        val height = if (flying) PIPE_HEIGHT * (1f - flight) + lift else 0f
        if (flying) drawAt(disc, SHADOW, x, 0.002f, z, radius * 0.8f, 0.002f, radius * 0.8f)
        // The golden cookie blinks when it is about to vanish.
        if (kind == CookieKind.GOLDEN && age > 9f && (time * 8f).toInt() % 2 == 0) return
        push()
        // A hair of height per cookie, so overlapping cookies never flicker through each other.
        move(x, height + radius * 0.125f + (seed and 7) * 0.0005f, z)
        if (flying) turn(flight * 360f, 1f, 0f, 0f)
        drawKind(kind, radius, seed, time)
        pop()
    }

    /** One cookie of the given kind lying flat around the local origin; [seed] picks the sprinkles. */
    private fun drawKind(kind: CookieKind, r: Float, seed: Int, time: Float) {
        val thick = r * 0.25f
        val top = r * 0.125f
        when (kind) {
            CookieKind.NORMAL -> {
                draw(disc, DOUGH, r, thick, r)
                drawAt(disc, ICING, 0f, top, 0f, r * 0.74f, r * 0.1f, r * 0.74f)
                for (i in 0..2) {
                    push()
                    move(SPOT_X[i * 2] * r, top + r * 0.06f, SPOT_Z[i * 2] * r)
                    turn(i * 55f, 0f, 1f, 0f)
                    draw(box, SPRINKLES[(seed ushr (i * 3)).mod(SPRINKLES.size)], r * 0.24f, r * 0.07f, r * 0.08f)
                    pop()
                }
            }
            CookieKind.CHOCO -> {
                draw(disc, CHOCO_DOUGH, r, thick, r)
                for (i in 0..3) drawAt(sphere, CHOCO_CHIP, SPOT_X[i * 2] * r, top, SPOT_Z[i * 2] * r, r * 0.17f, r * 0.09f, r * 0.17f)
            }
            CookieKind.RUN -> drawCookie(r)
            CookieKind.BROCCOLI -> {
                draw(disc, BROCCOLI_GREEN, r, thick, r)
                for (i in 0..2) {
                    val angle = -1.57f + (i - 1) * 2.1f
                    drawAt(sphere, BROCCOLI_DARK, cos(angle) * r * 0.42f, top, sin(angle) * r * 0.42f, r * 0.32f, r * 0.22f, r * 0.32f)
                }
            }
            CookieKind.BURST -> {
                draw(disc, BURST_YELLOW, r, thick, r)
                for (i in 0 until 8) {
                    push()
                    turn(i * 45f + time * 115f, 0f, 1f, 0f)
                    move(r * 0.9f, 0f, 0f)
                    turn(-90f, 0f, 0f, 1f)
                    draw(cone, BURST_RED, r * 0.16f, r * 0.4f, r * 0.16f)
                    pop()
                }
                for (i in 0..2) drawAt(sphere, BURST_RED, SPOT_X[i * 2] * r, top, SPOT_Z[i * 2] * r, r * 0.14f, r * 0.08f, r * 0.14f)
            }
            CookieKind.SPICY -> {
                draw(disc, DOUGH, r, thick, r)
                drawAt(disc, SPICY_RED, 0f, top, 0f, r * 0.78f, r * 0.1f, r * 0.78f)
                lit(false)
                for (i in 0..2) drawAt(sphere, FLAME, SPOT_X[i * 2 + 1] * r, top + r * 0.05f, SPOT_Z[i * 2 + 1] * r, r * 0.15f, r * 0.08f, r * 0.15f)
                lit(true)
            }
            CookieKind.RAINBOW -> {
                for (i in RAINBOW.indices) {
                    val ring = r * (1f - i * 0.15f)
                    drawAt(disc, RAINBOW[i], 0f, i * r * 0.08f, 0f, ring, thick, ring)
                }
            }
            CookieKind.GOLDEN -> {
                val glow = r * (1.4f + sin(time * 6f) * 0.15f)
                lit(false)
                drawAt(disc, GOLD_GLOW, 0f, -r * 0.1f, 0f, glow, r * 0.02f, glow)
                lit(true)
                draw(disc, GOLD_DARK, r, thick, r)
                lit(false)
                drawAt(disc, GOLD, 0f, top, 0f, r * 0.85f, r * 0.1f, r * 0.85f)
                lit(true)
                drawAt(sphere, WHITE, -r * 0.35f, top + r * 0.05f, -r * 0.4f, r * 0.2f, r * 0.06f, r * 0.2f)
            }
        }
    }

    /** A furry ball with googly eyes looking around and a mouth that chomps; it faces the camera. */
    private fun drawMonster(i: Int, time: Float) {
        val data = frame.monsterData
        val o = i * MONSTER_FLOATS
        val r = data[o + 2]
        val chomp = data[o + 5]
        val open = if (chomp > 0f) abs(sin(chomp * 30f)) else 0.15f
        val mood = frame.moods[i]
        val body = when {
            mood == MOOD_SICK -> SICK_GREEN
            mood == MOOD_FIRE -> FIRE_ORANGE
            i == 0 -> MONSTER_BLUE
            else -> MINI_PURPLE
        }
        val fur = when {
            mood == MOOD_SICK -> SICK_FUR
            mood == MOOD_FIRE -> FIRE_FUR
            i == 0 -> MONSTER_FUR
            else -> MINI_FUR
        }
        push()
        move(data[o], 0f, data[o + 1])
        drawAt(disc, SHADOW, 0f, 0.002f, 0f, r * 1.05f, 0.002f, r * 1.05f)
        drawAt(sphere, body, 0f, r * 0.85f, 0f, r, r * 0.85f * (1f + 0.08f * open), r)
        for (j in 0 until 12) {
            val angle = j * 0.5236f + sin(time * 6f + j) * 0.1f
            val tuft = r * 0.28f
            drawAt(sphere, fur, cos(angle) * r * 0.88f, r * 0.42f + sin(time * 5f + j * 2f) * r * 0.03f, sin(angle) * r * 0.88f, tuft, tuft, tuft)
        }
        // Tufts on the back of the head, behind the eyes.
        for (j in 0 until 5) {
            val angle = 3.5f + j * 0.6f
            val tuft = r * 0.24f
            drawAt(sphere, fur, cos(angle) * r * 0.55f, r * 1.4f + sin(time * 7f + j) * r * 0.03f, sin(angle) * r * 0.55f, tuft, tuft, tuft)
        }
        drawAt(sphere, MOUTH_DARK, 0f, r * 0.75f, r * 0.8f, r * 0.62f, r * (0.1f + 0.38f * open), r * 0.3f)

        // Pupils follow where it walks, wandering a little, and lean towards the camera.
        val lookX = data[o + 3] * 0.6f + sin(time * 1.3f + i * 2f) * 0.3f
        val lookZ = data[o + 4] * 0.6f + 0.45f + cos(time * 0.9f + i) * 0.3f
        val length = sqrt(lookX * lookX + 0.72f + lookZ * lookZ)
        for (side in SIDES) {
            val eyeX = side * r * 0.38f
            val eyeY = r * 1.55f
            val eyeZ = r * 0.28f
            val white = r * 0.3f
            drawAt(sphere, WHITE, eyeX, eyeY, eyeZ, white, white, white)
            val pupil = r * 0.13f
            drawAt(
                sphere, PUPIL,
                eyeX + lookX / length * r * 0.22f, eyeY + 0.85f / length * r * 0.22f, eyeZ + lookZ / length * r * 0.22f,
                pupil, pupil, pupil,
            )
        }
        if (mood == MOOD_FIRE) {
            lit(false)
            // Flames lick up from the back of the head, so they never cover the eyes.
            for (j in 0 until 5) {
                val angle = 3.5f + j * 0.6f
                val flame = r * 0.75f * (1f + 0.3f * sin(time * 18f + j))
                drawAt(cone, if (j % 2 == 0) FLAME else FLAME_TIP, cos(angle) * r * 0.55f, r * 1.35f, sin(angle) * r * 0.55f, r * 0.2f, flame, r * 0.2f)
            }
            lit(true)
        }
        pop()
    }
}

package net.broodjeaap.momrun.heroes

import net.broodjeaap.momrun.game.Camera
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Width over height of the battle view. */
const val BATTLE_ASPECT = 9f / 6.5f

/** About the middle height of a soldier, for tapping soldiers instead of the ground behind them. */
const val BATTLE_FIGURE_HEIGHT = 0.4f

private const val MAX_FIGHTERS = 2 * MAX_STACKS
private const val UNIT_SCALE = 0.95f
private const val WALK_SPEED = 6f
private const val HIT_TIME = 0.4f
private const val FALL_TIME = 0.6f

private const val FIELD_DARK = 0x9CCC65
private const val FIELD_LIGHT = 0xAED581
private const val REACH = 0xFFEE58
private const val REACH_LIGHT = 0xFFF59D
private const val PLAYER_BASE = 0x42A5F5
private const val OMA_BASE = 0xEC407A
private const val ACTIVE_RING = 0xFFEB3B
private const val HIT_RING = 0xE53935

/** The battle camera, from the south; the GL and main threads share it. */
internal fun aimAtBattle(camera: Camera, width: Int, height: Int) = aimAtBoard(camera, width, height, eyeY = 11.88f, eyeZ = 8.42f, atZ = 0.1f)

/** What the battle shows: filled on the main thread, copied by the GL thread, both under the renderer's lock. */
private class BattlePicture {
    var fighters = 0
    val types = Array(MAX_FIGHTERS) { UnitType.MONSTER }
    val sides = Array(MAX_FIGHTERS) { Side.PLAYER }
    val spots = Array(MAX_FIGHTERS) { Point(0, 0) }
    val counts = IntArray(MAX_FIGHTERS)
    var active = -1
    var hit = -1
    val reach = BooleanArray(BATTLE_W * BATTLE_H)

    fun copyFrom(other: BattlePicture) {
        fighters = other.fighters
        other.types.copyInto(types, 0, 0, fighters)
        other.sides.copyInto(sides, 0, 0, fighters)
        other.spots.copyInto(spots, 0, 0, fighters)
        other.counts.copyInto(counts, 0, 0, fighters)
        active = other.active
        hit = other.hit
        other.reach.copyInto(reach)
    }
}

/**
 * The battlefield: a checkered meadow with the tiles the active stack can reach lit up, and every
 * stack as a soldier on a base in its side's colour. Soldiers walk to where they go, shake when
 * hit and fall over when the last of them is beaten.
 */
class BattleRenderer : HeroesScene(::aimAtBattle) {
    private val lock = Any()
    private val shared = BattlePicture()
    private val shown = BattlePicture()

    private val shownX = FloatArray(MAX_FIGHTERS) { Float.NaN }
    private val shownZ = FloatArray(MAX_FIGHTERS)
    private val walked = FloatArray(MAX_FIGHTERS)
    private val lastCount = IntArray(MAX_FIGHTERS) { -1 }
    private val hitAt = FloatArray(MAX_FIGHTERS) { -100f }

    /** Main thread: hands over the battle as it is now; [playerTurn] lights up where the player can walk. */
    fun show(battle: Battle, playerTurn: Boolean) = synchronized(lock) {
        with(shared) {
            fighters = min(battle.fighters.size, MAX_FIGHTERS)
            for (i in 0 until fighters) {
                val fighter = battle.fighters[i]
                types[i] = fighter.type
                sides[i] = fighter.side
                spots[i] = fighter.at
                counts[i] = fighter.count
            }
            val current = battle.active
            active = battle.fighters.indexOf(current)
            hit = battle.fighters.indexOf(battle.lastHit)
            reach.fill(false)
            if (current != null && playerTurn) {
                for (p in battle.reachable(current).keys) if (p != current.at) reach[p.y * BATTLE_W + p.x] = true
            }
        }
    }

    override fun drawFrame(time: Float, dt: Float) {
        synchronized(lock) { shown.copyFrom(shared) }
        drawSlab(BATTLE_W, BATTLE_H)
        for (y in 0 until BATTLE_H) for (x in 0 until BATTLE_W) {
            val dark = (x + y) % 2 == 0
            val color = when {
                shown.reach[y * BATTLE_W + x] -> if (dark) REACH else REACH_LIGHT
                dark -> FIELD_DARK
                else -> FIELD_LIGHT
            }
            // Slightly smaller than a tile, so the earth below draws the grid lines.
            drawTile(color, tileCenter(x, BATTLE_W), tileCenter(y, BATTLE_H), size = 0.95f)
        }
        for (i in 0 until shown.fighters) drawFighter(i, time, dt)
    }

    private fun drawFighter(i: Int, time: Float, dt: Float) {
        val count = shown.counts[i]
        if (lastCount[i] >= 0 && count < lastCount[i]) hitAt[i] = time
        lastCount[i] = count
        val sinceHit = time - hitAt[i]
        if (count == 0 && sinceHit > FALL_TIME) return

        val toX = tileCenter(shown.spots[i].x, BATTLE_W)
        val toZ = tileCenter(shown.spots[i].y, BATTLE_H)
        val dx = toX - shownX[i]
        val dz = toZ - shownZ[i]
        val distance = sqrt(dx * dx + dz * dz)
        val moving = distance > 0.001f
        if (moving) {
            val step = min(distance, WALK_SPEED * dt)
            shownX[i] += dx / distance * step
            shownZ[i] += dz / distance * step
            walked[i] += dt * 14f
        } else {
            // Also the first frame, when the position is not a number yet.
            shownX[i] = toX
            shownZ[i] = toZ
        }
        val x = shownX[i]
        val z = shownZ[i]
        val player = shown.sides[i] == Side.PLAYER

        val rim = when (i) {
            shown.active -> ACTIVE_RING
            shown.hit -> HIT_RING
            else -> 0
        }
        if (rim != 0) drawRing(rim, x, z, 0.48f + if (i == shown.active) sin(time * 6f) * 0.02f else 0f, y = 0.015f)
        drawRing(if (player) PLAYER_BASE else OMA_BASE, x, z, 0.4f, y = 0.03f)

        val shake = if (sinceHit < HIT_TIME) sin(sinceHit * 60f) * 0.06f * (1f - sinceHit / HIT_TIME) else 0f
        val hop = if (moving) abs(sin(walked[i])) * 0.15f else 0f
        push()
        move(x + shake, 0.045f + hop, z)
        // Facing the other side, turned a bit towards the camera.
        turn(if (player) -120f else 120f, 0f, 1f, 0f)
        if (count == 0) turn(min(1f, sinceHit / FALL_TIME) * 90f, 0f, 0f, 1f)
        scale(UNIT_SCALE, UNIT_SCALE, UNIT_SCALE)
        drawUnit(shown.types[i], time + i * 0.7f, if (moving) walked[i] else 0f)
        pop()
    }
}

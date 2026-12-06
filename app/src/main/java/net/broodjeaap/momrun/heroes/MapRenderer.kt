package net.broodjeaap.momrun.heroes

import net.broodjeaap.momrun.game.Camera
import net.broodjeaap.momrun.game.CookieKind
import net.broodjeaap.momrun.game.Outfit
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Width over height of the map view: the tilted board looks less deep than it is. */
const val MAP_ASPECT = 0.86f

/** About the middle height of what stands on the map, for tapping figures instead of the ground behind them. */
const val MAP_FIGURE_HEIGHT = 0.3f

private const val MAX_THINGS = 32
private const val HERO_SPEED = 10f
private const val HERO_SCALE = 0.7f
/** Further than this, the hero jumps instead of walks: home after a lost battle, or a new map. */
private const val HERO_JUMP = 2.5f

private const val GRASS = 0x7CB342
private const val GRASS_LIGHT = 0x8BC34A
private const val WATER = 0x29B6F6
private const val WATER_WAVE = 0xB3E5FC
private const val TRUNK = 0x6D4C41
private const val LEAVES = 0x2E7D32
private const val LEAVES_LIGHT = 0x43A047
private const val ROCK = 0x8D8D8D
private const val ROCK_DARK = 0x757575
private const val SNOW = 0xF5F5F5
private const val PINE = 0x1B5E20
private const val PINE_LIGHT = 0x2E7D32
private const val STONE = 0xBCAAA4
private const val ROOF = 0x1E88E5
private const val FLAG = 0x1E88E5
private const val OMA_STONE = 0x6D5A6E
private const val OMA_ROOF = 0x6A1B9A
private const val OMA_FLAG = 0xE53935
private const val POLE = 0x5D4037
private const val GOLD = 0xFFD54F
private const val RIBBON = 0xFFEB3B
private const val HOUSE_WALL = 0xFFE0B2
private const val HOUSE_ROOF = 0xD84315
private const val BRICK = 0x8D3B2B
private const val DOOR = 0x6D4C41
private const val ENEMY_RING = 0xE53935
private const val PATH_NEAR = 0xFFFFFF
private const val PATH_FAR = 0xFF9800
private const val PONY = 0xA0522D
private const val PONY_DARK = 0x4E342E
private const val SADDLE = 0xC62828
private const val SHOE = 0x263238
private const val EYE = 0x212121
private val SIDES = floatArrayOf(-1f, 1f)
private val PILE_X = floatArrayOf(-0.08f, 0.09f, 0f)
private val PILE_Z = floatArrayOf(0.05f, 0.02f, -0.02f)

/** The map camera, from the south and high up; the GL and main threads share it. */
internal fun aimAtMap(camera: Camera, width: Int, height: Int) = aimAtBoard(camera, width, height, eyeY = 22.08f, eyeZ = 13.55f, atZ = 0.8f)

/** What the map shows: filled on the main thread, copied by the GL thread, both under the renderer's lock. */
private class MapPicture {
    val terrain = Array(MAP_W * MAP_H) { Terrain.GRASS }
    var castle = Point(0, 0)
    var hero = Point(0, 0)
    var things = 0
    val kinds = Array(MAX_THINGS) { ThingKind.TREASURE }
    val spots = Array(MAX_THINGS) { Point(0, 0) }
    val owned = BooleanArray(MAX_THINGS)
    /** The strongest soldier of each army, to stand on the map for all of them. */
    val soldiers = Array(MAX_THINGS) { UnitType.KNITTER }
    val specials = Array(MAX_THINGS) { CookieKind.NORMAL }
    var steps = 0
    /** Steps the hero can still walk today. */
    var near = 0
    val path = Array(MAP_W * MAP_H) { Point(0, 0) }
    var target: Point? = null
    var outfit = Outfit()

    fun copyFrom(other: MapPicture) {
        other.terrain.copyInto(terrain)
        castle = other.castle
        hero = other.hero
        things = other.things
        other.kinds.copyInto(kinds, 0, 0, things)
        other.spots.copyInto(spots, 0, 0, things)
        other.owned.copyInto(owned, 0, 0, things)
        other.soldiers.copyInto(soldiers, 0, 0, things)
        other.specials.copyInto(specials, 0, 0, things)
        steps = other.steps
        near = other.near
        other.path.copyInto(path, 0, 0, steps)
        target = other.target
        outfit = other.outfit
    }
}

/**
 * The adventure map as a diorama: grass, water, woods and mountains, both castles, cookie piles,
 * gift boxes, bakeries, oma's armies, and the hero on a pony walking the planned path.
 */
class MapRenderer : HeroesScene(::aimAtMap) {
    private val lock = Any()
    private val shared = MapPicture()
    private val shown = MapPicture()

    private var heroX = Float.NaN
    private var heroZ = 0f
    private var heroFacing = 180f
    private var heroWalk = 0f

    /** Main thread: hands over what the map looks like now. */
    fun show(campaign: Campaign, path: List<Point>?, target: Point?, outfit: Outfit) = synchronized(lock) {
        with(shared) {
            for (y in 0 until MAP_H) for (x in 0 until MAP_W) terrain[y * MAP_W + x] = campaign.map.terrainAt(Point(x, y))
            castle = campaign.map.castle
            hero = campaign.hero
            things = 0
            for (thing in campaign.map.things) {
                if (thing.id in campaign.cleared || things == MAX_THINGS) continue
                kinds[things] = thing.kind
                spots[things] = thing.at
                owned[things] = thing.id in campaign.owned
                soldiers[things] = thing.army.maxByOrNull { it.type.health }?.type ?: UnitType.KNITTER
                specials[things] = thing.special
                things++
            }
            steps = path?.size ?: 0
            path?.forEachIndexed { i, p -> this.path[i] = p }
            near = campaign.moves
            this.target = target?.takeIf { campaign.map.inside(it) }
            this.outfit = outfit
        }
    }

    override fun drawFrame(time: Float, dt: Float) {
        synchronized(lock) { shown.copyFrom(shared) }
        drawSlab(MAP_W, MAP_H)
        for (y in 0 until MAP_H) for (x in 0 until MAP_W) drawGround(shown.terrain[y * MAP_W + x], x, y, time)
        drawCastle(shown.castle, 1f, STONE, ROOF, FLAG, time)
        for (i in 0 until shown.things) drawThing(i, time)
        drawPath(time)
        drawTarget(time)
        drawHero(time, dt)
    }

    // region Ground

    private fun drawGround(terrain: Terrain, x: Int, y: Int, time: Float) {
        val cx = tileCenter(x, MAP_W)
        val cz = tileCenter(y, MAP_H)
        val seed = x * 7 + y * 13
        if (terrain == Terrain.WATER) {
            drawTile(WATER, cx, cz, top = -0.14f)
            drawAt(box, WATER_WAVE, cx + sin(time * 1.5f + seed) * 0.15f, -0.135f, cz + (seed % 3 - 1) * 0.22f, 0.35f, 0.01f, 0.05f)
            return
        }
        drawTile(if ((x + y) % 2 == 0) GRASS else GRASS_LIGHT, cx, cz)
        when (terrain) {
            Terrain.TREE -> drawTree(cx, cz, seed)
            Terrain.MOUNTAIN -> drawMountain(cx, cz, seed)
            else -> Unit
        }
    }

    /** A round leafy tree or a pine, taller than wide so it reads as a tree from above. */
    private fun drawTree(x: Float, z: Float, seed: Int) {
        val size = 0.9f + (seed and 3) * 0.07f
        val lean = ((seed shr 2) % 3 - 1) * 0.05f
        drawAt(limb, TRUNK, x, 0.3f, z, 0.07f, 0.3f, 0.07f)
        if ((seed and 4) == 0) {
            drawAt(sphere, LEAVES, x + lean, 0.55f * size, z, 0.33f * size, 0.34f * size, 0.33f * size)
            drawAt(sphere, LEAVES_LIGHT, x + lean - 0.06f, 0.85f * size, z + 0.04f, 0.22f * size, 0.22f * size, 0.22f * size)
        } else {
            drawAt(cone, PINE, x, 0.2f, z, 0.36f * size, 0.6f * size, 0.36f * size)
            drawAt(cone, PINE_LIGHT, x, 0.2f + 0.4f * size, z, 0.27f * size, 0.6f * size, 0.27f * size)
        }
    }

    private fun drawMountain(x: Float, z: Float, seed: Int) {
        val height = 0.85f + (seed and 3) * 0.08f
        drawAt(cone, ROCK_DARK, x + 0.24f, 0f, z + 0.2f, 0.26f, height * 0.5f, 0.26f)
        drawAt(cone, ROCK, x, 0f, z, 0.46f, height, 0.46f)
        // The snow cap is a small copy of the top, a bit wider so it covers the rock.
        drawAt(cone, SNOW, x, height * 0.64f, z, 0.46f * 0.38f, height * 0.37f, 0.46f * 0.38f)
    }

    // endregion

    // region Things

    private fun drawThing(i: Int, time: Float) {
        val at = shown.spots[i]
        val x = tileCenter(at.x, MAP_W)
        val z = tileCenter(at.y, MAP_H)
        when (shown.kinds[i]) {
            ThingKind.TREASURE -> drawPile(x, z, time + i)
            ThingKind.CHEST -> drawGift(x, z, shown.specials[i])
            ThingKind.MINE -> drawBakery(x, z, shown.owned[i], time)
            ThingKind.ENEMY -> {
                drawRing(ENEMY_RING, x, z, 0.4f)
                drawSoldier(shown.soldiers[i], x, z, 0.72f, time + i)
            }
            ThingKind.OMA_CASTLE -> {
                drawCastle(at, 1.25f, OMA_STONE, OMA_ROOF, OMA_FLAG, time)
                drawSoldier(shown.soldiers[i], x, z + 0.05f, 0.42f, time)
            }
        }
    }

    /** A soldier facing the camera, turning a little now and then. */
    private fun drawSoldier(type: UnitType, x: Float, z: Float, size: Float, time: Float) {
        push()
        move(x, 0.035f, z)
        turn(180f + sin(time * 0.7f) * 20f, 0f, 1f, 0f)
        scale(size, size, size)
        drawUnit(type, time, 0f)
        pop()
    }

    /** A small heap of cookies, with a sparkle above it. */
    private fun drawPile(x: Float, z: Float, time: Float) {
        for (i in PILE_X.indices) {
            push()
            move(x + PILE_X[i], 0.04f + i * 0.06f, z + PILE_Z[i])
            turn(i * 8f, 1f, 0f, 0.4f)
            drawCookie(0.2f)
            pop()
        }
        drawAt(sphere, GOLD, x, 0.4f + sin(time * 3f) * 0.05f, z, 0.04f, 0.04f, 0.04f)
    }

    /** A wrapped present; its colour tells which special cookies are inside. */
    private fun drawGift(x: Float, z: Float, special: CookieKind) {
        val color = when (special) {
            CookieKind.CHOCO -> 0x795548
            CookieKind.SPICY -> 0xE53935
            CookieKind.BURST -> 0xFB8C00
            else -> 0x8E24AA
        }
        push()
        move(x, 0f, z)
        turn(20f, 0f, 1f, 0f)
        drawAt(box, color, 0f, 0.17f, 0f, 0.4f, 0.34f, 0.4f)
        drawAt(box, RIBBON, 0f, 0.172f, 0f, 0.41f, 0.345f, 0.09f)
        drawAt(box, RIBBON, 0f, 0.172f, 0f, 0.09f, 0.345f, 0.41f)
        for (side in SIDES) {
            push()
            move(side * 0.07f, 0.37f, 0f)
            turn(side * 30f, 0f, 0f, 1f)
            draw(sphere, RIBBON, 0.08f, 0.05f, 0.05f)
            pop()
        }
        pop()
    }

    /** A little bakery with a cookie sign; a blue flag once it is the player's. */
    private fun drawBakery(x: Float, z: Float, owned: Boolean, time: Float) {
        push()
        move(x, 0f, z - 0.08f)
        drawAt(box, HOUSE_WALL, 0f, 0.18f, 0f, 0.5f, 0.36f, 0.42f)
        push()
        move(0f, 0.36f, 0f)
        turn(90f, 0f, 1f, 0f)
        draw(roof, HOUSE_ROOF, 0.5f, 0.26f, 0.6f)
        pop()
        drawAt(box, BRICK, 0.15f, 0.55f, -0.08f, 0.08f, 0.18f, 0.08f)
        drawAt(box, DOOR, 0.08f, 0.1f, 0.211f, 0.12f, 0.2f, 0.01f)
        push()
        move(-0.12f, 0.22f, 0.215f)
        turn(90f, 1f, 0f, 0f)
        drawCookie(0.07f)
        pop()
        if (owned) drawFlag(0.32f, 0.75f, 0.2f, FLAG, time)
        pop()
    }

    /** A pole from the ground up to [top] with a waving flag. */
    private fun drawFlag(x: Float, top: Float, z: Float, color: Int, time: Float) {
        drawAt(limb, POLE, x, top, z, 0.015f, top, 0.015f)
        val wave = 0.85f + sin(time * 5f + x) * 0.15f
        drawAt(box, color, x + 0.11f * wave, top - 0.07f, z, 0.22f * wave, 0.12f, 0.015f)
    }

    /** A castle with an open courtyard in the middle, where the hero can stand. */
    private fun drawCastle(at: Point, size: Float, stone: Int, roofColor: Int, flag: Int, time: Float) {
        push()
        move(tileCenter(at.x, MAP_W), 0f, tileCenter(at.y, MAP_H))
        scale(size, size, size)
        drawAt(box, stone, 0f, 0.22f, -0.38f, 0.76f, 0.44f, 0.1f)
        for (side in SIDES) {
            drawAt(box, stone, side * 0.38f, 0.18f, 0f, 0.1f, 0.36f, 0.76f)
            drawAt(box, stone, side * 0.26f, 0.11f, 0.38f, 0.24f, 0.22f, 0.1f)
        }
        for (i in -2..2) drawAt(box, stone, i * 0.15f, 0.47f, -0.38f, 0.07f, 0.06f, 0.1f)
        for (sx in SIDES) for (sz in SIDES) {
            drawAt(disc, stone, sx * 0.38f, 0.3f, sz * 0.38f, 0.13f, 0.6f, 0.13f)
            drawAt(cone, roofColor, sx * 0.38f, 0.6f, sz * 0.38f, 0.17f, 0.3f, 0.17f)
        }
        drawAt(disc, stone, 0f, 0.45f, -0.4f, 0.17f, 0.9f, 0.17f)
        drawAt(cone, roofColor, 0f, 0.9f, -0.4f, 0.21f, 0.36f, 0.21f)
        drawFlag(0f, 1.5f, -0.4f, flag, time)
        pop()
    }

    // endregion

    // region Path and hero

    /** Dots along the planned way, hopping towards the target: white for today, orange for later days. */
    private fun drawPath(time: Float) {
        for (i in 0 until shown.steps) {
            val p = shown.path[i]
            val hop = maxOf(0f, sin(time * 6f - i * 0.6f)) * 0.06f
            drawAt(
                sphere, if (i < shown.near) PATH_NEAR else PATH_FAR,
                tileCenter(p.x, MAP_W), 0.07f + hop, tileCenter(p.y, MAP_H), 0.13f, 0.07f, 0.13f,
            )
        }
    }

    /** A golden frame around the chosen tile and an arrow bobbing above it. */
    private fun drawTarget(time: Float) {
        val target = shown.target ?: return
        val x = tileCenter(target.x, MAP_W)
        val z = tileCenter(target.y, MAP_H)
        val y = 0.03f + (sin(time * 4f) * 0.5f + 0.5f) * 0.04f
        for (side in SIDES) {
            drawAt(box, GOLD, x + side * 0.47f, y, z, 0.06f, 0.06f, 1f)
            drawAt(box, GOLD, x, y, z + side * 0.47f, 1f, 0.06f, 0.06f)
        }
        push()
        move(x, 1.05f + sin(time * 4f) * 0.1f, z)
        turn(180f, 1f, 0f, 0f)
        draw(cone, GOLD, 0.17f, 0.4f, 0.17f)
        pop()
    }

    private fun drawHero(time: Float, dt: Float) {
        val toX = tileCenter(shown.hero.x, MAP_W)
        val toZ = tileCenter(shown.hero.y, MAP_H)
        val dx = toX - heroX
        val dz = toZ - heroZ
        val distance = sqrt(dx * dx + dz * dz)
        val moving = distance > 0.001f && distance <= HERO_JUMP
        if (moving) {
            val step = min(distance, HERO_SPEED * dt)
            heroX += dx / distance * step
            heroZ += dz / distance * step
            heroFacing = Math.toDegrees(atan2(-dx, -dz).toDouble()).toFloat()
            heroWalk += dt * 16f
        } else {
            // Also the first frame, when heroX is not a number yet.
            heroX = toX
            heroZ = toZ
        }
        val swing = if (moving) sin(heroWalk) * 35f else 0f
        val bob = if (moving) abs(sin(heroWalk)) * 0.05f else sin(time * 2f) * 0.01f
        push()
        move(heroX, 0f, heroZ)
        turn(heroFacing, 0f, 1f, 0f)
        scale(HERO_SCALE, HERO_SCALE, HERO_SCALE)
        drawPony(swing, time)
        move(0f, bob, 0f)
        val pants = shown.outfit.pants.color
        for (side in SIDES) {
            drawAt(limb, pants, side * 0.28f, 0.78f, 0.02f, 0.055f, 0.32f, 0.055f)
            drawAt(box, SHOE, side * 0.28f, 0.45f, -0.03f, 0.09f, 0.06f, 0.16f)
        }
        push()
        move(0f, 0.33f, 0.05f)
        scale(0.6f, 0.6f, 0.6f)
        drawKidBody(shown.outfit, legAngle = 60f, armAngle = 40f, tucked = true)
        pop()
        pop()
    }

    /** A brown pony about 1.1 high, standing on the local origin and facing -z. */
    private fun drawPony(swing: Float, time: Float) {
        for (side in SIDES) for (end in SIDES) {
            drawLeg(PONY, side * 0.12f, 0.5f, end * 0.24f, side * end * swing, 0.06f)
        }
        drawAt(sphere, PONY, 0f, 0.62f, 0f, 0.27f, 0.24f, 0.42f)
        drawAt(box, SADDLE, 0f, 0.8f, 0.04f, 0.4f, 0.08f, 0.3f)
        drawAt(sphere, PONY, 0f, 0.86f, -0.34f, 0.11f, 0.2f, 0.11f)
        drawAt(sphere, PONY, 0f, 1f, -0.46f, 0.12f, 0.12f, 0.2f)
        for (side in SIDES) {
            drawAt(sphere, EYE, side * 0.1f, 1.04f, -0.52f, 0.025f, 0.03f, 0.025f)
            drawAt(cone, PONY, side * 0.06f, 1.08f, -0.4f, 0.04f, 0.12f, 0.04f)
        }
        for (i in 0..3) drawAt(sphere, PONY_DARK, 0f, 1.08f - i * 0.1f, -0.38f + i * 0.04f, 0.05f, 0.07f, 0.05f)
        push()
        move(0f, 0.7f, 0.4f)
        turn(150f + sin(time * 3f) * 10f, 1f, 0f, 0f)
        draw(limb, PONY_DARK, 0.05f, 0.38f, 0.05f)
        pop()
    }

    // endregion
}

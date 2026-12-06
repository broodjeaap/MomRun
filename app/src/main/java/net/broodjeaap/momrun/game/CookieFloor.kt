package net.broodjeaap.momrun.game

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/*
 * The eating field is 1 wide and FIELD_HEIGHT tall, so distances are the same in both directions.
 * The factory stands apart from it; its pipe ends at the top of the field, where cookies drop in.
 */
const val FIELD_HEIGHT = 1f
const val PIPE_X = 0.85f
const val PIPE_Y = 0f
const val THROWS_PER_SECOND = 8f
/** How many upcoming cookies the factory's conveyor belt shows. */
const val BELT_LENGTH = 7

/** More cookies than this on the floor get merged into bigger ones, worth more. */
private const val MAX_COOKIES = 160
private const val FLIGHT_TIME = 0.8f
private const val ARC_HEIGHT = 0.18f
private const val GOLDEN_LIFE = 12f
private const val PULL_SPEED = 0.7f
private const val BURST_SPREAD = 0.5f
private const val FLOOR_TOP = 0.14f
private const val FLOOR_BOTTOM = FIELD_HEIGHT - 0.08f
private const val FLOOR_LEFT = 0.06f
private const val FLOOR_RIGHT = 0.94f

/**
 * What comes out of the factory; each kind does something else when the monster eats it, and the
 * special kinds are kept to pay for upgrades. [chance] is in percent, before the secret recipe.
 */
enum class CookieKind(val label: String, val plural: String, val chance: Int) {
    NORMAL("Gewoon koekje", "bakkerij-koekjes", 68),
    CHOCO("Chocoladekoekje", "chocoladekoekjes", 12),
    BROCCOLI("Broccolikoekje", "broccolikoekjes", 6),
    BURST("Knalkoekje", "knalkoekjes", 5),
    SPICY("Pepertjeskoekje", "pepertjes", 4),
    RAINBOW("Regenboogkoekje", "regenboogkoekjes", 3),
    RUN("Renkoekje", "renkoekjes", 2),
    GOLDEN("Gouden koekje", "gouden koekjes", 0),
}

class FloorCookie(
    val kind: CookieKind,
    private val fromX: Float,
    private val fromY: Float,
    var x: Float,
    var y: Float,
    var value: Long,
) {
    /** 0 when thrown, 1 once landed; it can only be eaten after landing. */
    var flight = 0f
    var age = 0f
    val landed get() = flight >= 1f

    /** Height above the floor while it flies in its arc. */
    val lift get() = if (landed) 0f else sin(PI.toFloat() * flight) * ARC_HEIGHT

    /** Position along the throw, from where it was thrown to where it lands. */
    fun shownX() = if (landed) x else fromX + (x - fromX) * flight

    fun shownY() = if (landed) y else fromY + (y - fromY) * flight - lift
}

/**
 * The field where the cookie monster eats: everything the factory bakes rolls over its conveyor
 * belt and drops in through the pipe, a few kinds of cookie that each do something else. Only what
 * gets eaten counts. Main thread only.
 */
class CookieFloor(private val random: Random = Random.Default) {
    val cookies = ArrayList<FloorCookie>()

    /** The cookies on the factory's conveyor belt, the first one drops in next. */
    val belt = ArrayDeque<CookieKind>()

    /** Baked, but not thrown out yet. */
    var pending = 0.0

    /** Seconds until the next cookie leaves the belt. */
    var throwTimer = 0f
        private set

    /** How much more often special cookies come out, from the secret recipe upgrade. */
    var specialChance = 1f

    /** How many plain cookies a knalkoekje bursts into. */
    var burstPieces = 10

    /** Everything on the floor or still waiting in the factory. */
    val total get() = pending + cookies.sumOf { if (it.kind == CookieKind.GOLDEN) 0L else it.value }

    init {
        repeat(BELT_LENGTH) { belt.addLast(rollKind()) }
    }

    /** Throws out what was baked, a few cookies per second; with lots of baking each cookie is worth more. */
    fun update(dt: Float, perSecond: Double) {
        for (cookie in cookies) {
            if (cookie.flight < 1f) cookie.flight = min(1f, cookie.flight + dt / FLIGHT_TIME)
            cookie.age += dt
        }
        cookies.removeAll { it.kind == CookieKind.GOLDEN && it.age > GOLDEN_LIFE }

        throwTimer = max(0f, throwTimer - dt)
        val perThrow = max(1.0, ceil(perSecond / THROWS_PER_SECOND))
        if (pending >= 1.0 && throwTimer <= 0f) {
            val value = min(pending, perThrow).toLong()
            pending -= value
            launch(value)
            throwTimer = 1f / THROWS_PER_SECOND
        }
    }

    /** Sends [value] cookies down the pipe right away, as the next cookie on the belt. */
    fun throwNow(value: Long) = launch(value)

    fun throwGolden() {
        cookies.add(FloorCookie(CookieKind.GOLDEN, PIPE_X, PIPE_Y, randomX(), randomY(), 0L))
    }

    /** Everything still waiting gets tipped out at once, in a heap on the floor. */
    fun dumpPile() {
        val whole = pending.toLong()
        if (whole <= 0L) return
        pending -= whole
        val count = min(whole, max(1, MAX_COOKIES - cookies.size).toLong()).toInt()
        val each = whole / count
        for (i in 0 until count) {
            val value = if (i == count - 1) whole - each * (count - 1) else each
            // Heaped up in the middle, thinning out towards the edges.
            val x = (0.5f + (random.nextFloat() + random.nextFloat() - 1f) * 0.42f).coerceIn(FLOOR_LEFT, FLOOR_RIGHT)
            val y = (0.6f + (random.nextFloat() + random.nextFloat() - 1f) * 0.36f).coerceIn(FLOOR_TOP, FLOOR_BOTTOM)
            cookies.add(FloorCookie(rollKind(), x, y, x, y, value).apply { flight = 1f })
        }
    }

    /** Eats every landed cookie within [radius] of the mouth, putting them in [eaten]. */
    fun eat(x: Float, y: Float, radius: Float, eaten: MutableList<FloorCookie>) {
        eaten.clear()
        for (i in cookies.indices.reversed()) {
            val cookie = cookies[i]
            if (!cookie.landed || hypot(cookie.x - x, cookie.y - y) > radius + cookieRadius(cookie) * 0.5f) continue
            cookies.removeAt(i)
            eaten.add(cookie)
        }
    }

    /** A knalkoekje bursts into plain cookies that fly all around. */
    fun burst(from: FloorCookie) {
        repeat(burstPieces) {
            val x = (from.x + (random.nextFloat() - 0.5f) * BURST_SPREAD).coerceIn(FLOOR_LEFT, FLOOR_RIGHT)
            val y = (from.y + (random.nextFloat() - 0.5f) * BURST_SPREAD).coerceIn(FLOOR_TOP, FLOOR_BOTTOM)
            cookies.add(FloorCookie(CookieKind.NORMAL, from.x, from.y, x, y, from.value))
        }
    }

    /** Sucks landed cookies within [radius] towards the mouth. */
    fun pull(x: Float, y: Float, radius: Float, dt: Float) {
        for (cookie in cookies) {
            if (!cookie.landed) continue
            val distance = hypot(cookie.x - x, cookie.y - y)
            if (distance > radius || distance < 1e-4f) continue
            val step = min(PULL_SPEED * dt, distance) / distance
            cookie.x += (x - cookie.x) * step
            cookie.y += (y - cookie.y) * step
        }
    }

    /** The closest landed cookie that is nice to eat (no broccoli), or null when there is none. */
    fun nearestTasty(x: Float, y: Float): FloorCookie? {
        var best: FloorCookie? = null
        var bestDistance = Float.MAX_VALUE
        for (cookie in cookies) {
            if (!cookie.landed || cookie.kind == CookieKind.BROCCOLI) continue
            val distance = hypot(cookie.x - x, cookie.y - y)
            if (distance < bestDistance) {
                best = cookie
                bestDistance = distance
            }
        }
        return best
    }

    private fun launch(value: Long) {
        val kind = belt.removeFirst()
        belt.addLast(rollKind())
        if (kind == CookieKind.NORMAL && cookies.size >= MAX_COOKIES) {
            // Full floor: make a plain cookie that is lying there bigger instead.
            cookies.filter { it.landed && it.kind == CookieKind.NORMAL }.randomOrNull(random)?.let {
                it.value += value
                return
            }
        }
        cookies.add(FloorCookie(kind, PIPE_X, PIPE_Y, randomX(), randomY(), value))
    }

    private fun rollKind(): CookieKind {
        // The recipe makes every special kind more likely; plain cookies fill up the rest.
        var roll = random.nextFloat() * 100f
        for (kind in CookieKind.entries) {
            if (kind == CookieKind.NORMAL) continue
            roll -= kind.chance * specialChance
            if (roll < 0f) return kind
        }
        return CookieKind.NORMAL
    }

    private fun randomX() = FLOOR_LEFT + random.nextFloat() * (FLOOR_RIGHT - FLOOR_LEFT)

    private fun randomY() = FLOOR_TOP + random.nextFloat() * (FLOOR_BOTTOM - FLOOR_TOP)
}

/** Cookies worth more are drawn bigger. */
fun cookieRadius(cookie: FloorCookie): Float =
    if (cookie.kind == CookieKind.GOLDEN) 0.045f else 0.024f * min(2.4f, 1f + log10(cookie.value.toFloat()) * 0.35f)

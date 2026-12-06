package net.broodjeaap.momrun.game

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/*
 * Distances are in metres. The kid always stands at z = 0; z grows in the running direction and
 * the world scrolls towards the kid. Lanes are -1 (left), 0 (middle) and 1 (right).
 */
const val LANE_WIDTH = 2.2f
const val STAND_HEIGHT = 1.6f
const val DUCK_HEIGHT = 0.8f
const val OMA_SWING_TIME = 0.5f
const val MESSAGE_LIFE = 1.2f
const val HIT_FLY_TIME = 1.5f
const val ROLL_TIME = 0.75f

/** After a crash oma stays this many seconds right behind you; crash again and she has you. */
const val DANGER_TIME = 30f

private const val SPAWN_Z = 80f
private const val DESPAWN_Z = -15f
private const val COOKIE_Y = 0.7f
private const val COOKIE_SPACING = 2.2f

private const val GRAVITY = 32f
private const val JUMP_SPEED = 11f
private const val SLAM_SPEED = 14f
private const val LANE_SWITCH_SPEED = 15f
private const val JUMP_BUFFER_TIME = 0.15f
private const val START_SPEED = 10f
private const val MAX_SPEED = 20f
private const val SPEED_UP_TIME = 150f
private const val PLAYER_HALF_WIDTH = 0.35f
private const val PLAYER_HALF_DEPTH = 0.3f
private const val HIT_MARGIN = 0.1f
private const val HIT_INVINCIBLE_TIME = 1.2f
private const val CAUGHT_TIME = 1.6f
private const val BONK_DELAY = 0.45f
const val MAGNET_TIME = 30f
/** How far ahead the magnet reaches for cookies, and how fast it pulls them in. */
private const val MAGNET_RANGE = 14f
private const val MAGNET_PULL = 8f
const val SUPER_JUMP_TIME = 30f
/** High enough to clear a cookie van. */
private const val SUPER_JUMP_SPEED = 18f
const val RAIN_TIME = 20f
private const val RAIN_INTERVAL = 0.25f
private const val RAIN_HEIGHT = 12f
private const val RAIN_FALL_SPEED = 9f
/** With her nightcap on, oma only stays dangerous this long after a crash. */
private const val SLEEPY_DANGER_TIME = 10f

/** Off screen behind the camera, where oma waits on the start screen. */
private const val OMA_OFFSTAGE_GAP = 10f
private const val OMA_FAR_GAP = 2.6f
private const val OMA_CLOSE_GAP = 1.5f
private const val OMA_LUNGE_GAP = 0.6f
private const val OMA_FOLLOW_RATE = 2f
private const val OMA_STEER_RATE = 4f

/** Oma runs a bit to the side, towards the middle of the road, so she never hides the kid. */
private const val OMA_SIDE_OFFSET = 0.8f

private val OMA_SHOUTS = arrayOf(
    "MIJN KOEKJES!",
    "Kom terug, boefje!",
    "Wacht maar tot ik je heb!",
    "Die waren voor de visite!",
    "STOP, KOEKJESDIEF!",
)

enum class Swipe { TAP, LEFT, RIGHT, UP, DOWN }

enum class Phase {
    /** Start screen with the shop; the kid stands still facing the camera. */
    TITLE,
    RUNNING,
    PAUSED,

    /** Oma has caught the kid and is swinging her rolling pin. */
    CAUGHT,

    /** The run is over; waiting for the player to restart or go back to the shop. */
    GAME_OVER,
}

enum class ObstacleKind(val length: Float, val halfWidth: Float, val bottom: Float, val top: Float) {
    /** Low fence: jump over it. */
    FENCE(0.3f, 1.0f, 0f, 1.0f),

    /** Oma's washing line with a sheet hanging from it: duck under it. */
    LAUNDRY(0.3f, 1.0f, 1.1f, 2.3f),

    /** Cookie van: too big to jump over, change lanes. */
    VAN(6f, 0.95f, 0f, 2.6f),
}

class Obstacle(val kind: ObstacleKind, val lane: Int, var z: Float) {
    /** Seconds since the kid crashed into it and sent it flying, or negative while untouched. */
    var hitAge = -1f
    var hitSide = 1f
}

/** A cookie to grab; cookies from the cookie rain fall at [fallSpeed] until they reach cookie height. */
class Cookie(var x: Float, var z: Float, var y: Float, var fallSpeed: Float = 0f)

fun laneX(lane: Int) = lane * LANE_WIDTH

/**
 * Three-lane runner: the kid runs, grabs cookies, switches lanes, jumps over fences and ducks
 * under washing lines. After a crash oma is right behind you for [DANGER_TIME] seconds; crash
 * again in that time and she catches you, which ends the run.
 *
 * Only touched from the GL thread.
 */
class GameState(private val random: Random = Random.Default) {
    var phase = Phase.TITLE
        private set
    /** Counts runs, so the UI can tell a new game over from one it already handled. */
    var runId = 0
        private set

    /** Seconds since launch; drives idle animations. */
    var time = 0f
        private set
    var runTime = 0f
        private set
    var speed = START_SPEED
        private set
    var distance = 0f
        private set
    var cookieCount = 0
        private set
    /** Most cookies grabbed in a single run. */
    var record = 0

    var lane = 0
        private set
    var x = 0f
        private set
    /** Height of the kid's feet above the ground. */
    var height = 0f
        private set
    private var speedY = 0f
    private var jumpBuffer = 0f
    var rollTime = 0f
        private set
    val rolling get() = rollTime > 0f
    /** Running animation angle in radians. */
    var runPhase = 0f
        private set
    var invincible = 0f
        private set
    var shake = 0f
        private set
    /** Seconds left in which a second crash ends the run. */
    var dangerTime = 0f
        private set
    /** Seconds since oma caught the kid. */
    var caughtTime = 0f
        private set
    /** Seconds the cookie magnet keeps working. */
    var magnetTime = 0f
        private set
    /** The shield takes one crash for free. */
    var hasShield = false
        private set
    /** Seconds the springy shoes keep working. */
    var superJumpTime = 0f
        private set
    /** Every cookie counts twice this run. */
    var doubleCookies = false
        private set
    /** Seconds cookies keep falling from the sky. */
    var rainTime = 0f
        private set
    private var untilRainDrop = 0f
    /** Oma wears her nightcap: she is dangerous for a shorter time after a crash. */
    var omaSleepy = false
        private set
    /** Seconds since oma's rolling pin came down; negative before that. */
    val bonkAge get() = caughtTime - BONK_DELAY
    val bonked get() = (phase == Phase.CAUGHT || phase == Phase.GAME_OVER) && bonkAge >= 0f

    /** How far oma is behind the kid. */
    var omaGap = OMA_OFFSTAGE_GAP
        private set
    /** Where oma is drawn; follows [omaGap] smoothly. */
    var omaShownGap = OMA_OFFSTAGE_GAP
        private set
    var omaX = OMA_SIDE_OFFSET
        private set
    var omaSwing = 0f
        private set
    var shout: String? = null
        private set
    private var shoutTimer = 1.5f
    private var shoutIndex = 0

    var message: String? = null
        private set
    var messageAge = 0f
        private set
    /** Seconds since the last cookie was grabbed. */
    var cookieAge = 99f
        private set
    /** What the kid did this run, for the goals. */
    var jumps = 0
        private set
    var rolls = 0
        private set
    var laneSwitches = 0
        private set
    var crashes = 0
        private set
    var shieldSaves = 0
        private set
    /** When the kid first bumped into something this run; negative before that. */
    private var firstHit = -1f
    /** Seconds run before the first bump; the whole run when there was none. */
    val cleanTime get() = if (firstHit < 0f) runTime else firstHit

    val obstacles = ArrayList<Obstacle>()
    val cookies = ArrayList<Cookie>()
    private var untilNextRow = 0f

    /** True while the kid and oma are on the move, so they play their running animations. */
    val moving get() = (phase == Phase.RUNNING || phase == Phase.CAUGHT) && speed > 1f

    /** Starts a fresh run, taking along the power-ups bought in the bakery. */
    fun start(boosts: Set<Boost>) {
        reset()
        phase = Phase.RUNNING
        omaGap = OMA_FAR_GAP
        magnetTime = if (Boost.MAGNET in boosts) MAGNET_TIME else 0f
        hasShield = Boost.SHIELD in boosts
        superJumpTime = if (Boost.SPRING_SHOES in boosts) SUPER_JUMP_TIME else 0f
        doubleCookies = Boost.DOUBLE in boosts
        rainTime = if (Boost.RAIN in boosts) RAIN_TIME else 0f
        omaSleepy = Boost.NIGHTCAP in boosts
    }

    /** Back to the start screen with a fresh, empty street. */
    fun toTitle() {
        reset()
        phase = Phase.TITLE
    }

    fun pause() {
        if (phase == Phase.RUNNING) phase = Phase.PAUSED
        jumpBuffer = 0f
    }

    /** Swipes steer the kid while running; any touch resumes a paused run. */
    fun input(swipe: Swipe) {
        when (phase) {
            Phase.PAUSED -> phase = Phase.RUNNING
            Phase.RUNNING -> when (swipe) {
                Swipe.TAP, Swipe.UP -> jumpBuffer = JUMP_BUFFER_TIME
                Swipe.LEFT -> if (lane > -1) {
                    lane--
                    laneSwitches++
                }
                Swipe.RIGHT -> if (lane < 1) {
                    lane++
                    laneSwitches++
                }
                Swipe.DOWN -> roll()
            }
            else -> Unit
        }
    }

    private fun reset() {
        runId++
        runTime = 0f
        speed = START_SPEED
        distance = 0f
        cookieCount = 0
        lane = 0
        x = 0f
        height = 0f
        speedY = 0f
        jumpBuffer = 0f
        rollTime = 0f
        invincible = 0f
        shake = 0f
        dangerTime = 0f
        caughtTime = 0f
        magnetTime = 0f
        hasShield = false
        superJumpTime = 0f
        doubleCookies = false
        rainTime = 0f
        omaSleepy = false
        omaGap = OMA_OFFSTAGE_GAP
        omaShownGap = OMA_OFFSTAGE_GAP
        omaX = OMA_SIDE_OFFSET
        omaSwing = 0f
        shout = null
        shoutTimer = 1.5f
        message = null
        cookieAge = 99f
        jumps = 0
        rolls = 0
        laneSwitches = 0
        crashes = 0
        shieldSaves = 0
        firstHit = -1f
        obstacles.clear()
        cookies.clear()
        untilNextRow = 25f
    }

    private fun roll() {
        rollTime = ROLL_TIME
        rolls++
        jumpBuffer = 0f
        if (height > 0f) speedY = min(speedY, -SLAM_SPEED)
    }

    fun update(dt: Float) {
        time += dt
        cookieAge += dt
        if (message != null) {
            messageAge += dt
            if (messageAge > MESSAGE_LIFE) message = null
        }
        when (phase) {
            Phase.RUNNING -> updateRun(dt)
            Phase.CAUGHT -> updateCaught(dt)
            else -> Unit
        }
    }

    private fun updateRun(dt: Float) {
        runTime += dt
        speed = START_SPEED + (MAX_SPEED - START_SPEED) * min(runTime / SPEED_UP_TIME, 1f)
        val dz = speed * dt
        distance += dz

        updatePlayer(dt)
        scrollWorld(dz, dt)
        spawnRows(dz)
        checkCollisions()

        if (invincible > 0f) invincible -= dt
        if (magnetTime > 0f) magnetTime -= dt
        if (superJumpTime > 0f) superJumpTime -= dt
        if (rainTime > 0f) rainCookies(dt)
        if (shake > 0f) shake -= dt
        if (dangerTime > 0f) {
            dangerTime -= dt
            if (dangerTime <= 0f) omaGap = OMA_FAR_GAP
        }
        updateOma(dt)
        updateShouts(dt)
    }

    private fun rainCookies(dt: Float) {
        rainTime -= dt
        untilRainDrop -= dt
        if (untilRainDrop > 0f) return
        untilRainDrop = RAIN_INTERVAL
        val z = 12f + random.nextFloat() * 30f
        cookies.add(Cookie(laneX(randomLane()), z, RAIN_HEIGHT, fallSpeed = RAIN_FALL_SPEED))
    }

    /** The kid stumbles to a halt, oma lunges and bonks; then the run is over. */
    private fun updateCaught(dt: Float) {
        val wasBonked = bonked
        caughtTime += dt
        speed *= 1f - min(dt * 5f, 1f)
        val dz = speed * dt
        distance += dz
        updatePlayer(dt)
        scrollWorld(dz, dt)
        if (shake > 0f) shake -= dt
        if (omaSwing > 0f) omaSwing -= dt
        updateOma(dt)

        if (bonked && !wasBonked) {
            omaSwing = OMA_SWING_TIME
            shake = 0.5f
            shout = "HEBBES!"
            showMessage("BONK!")
        }
        if (caughtTime >= CAUGHT_TIME) phase = Phase.GAME_OVER
    }

    private fun updatePlayer(dt: Float) {
        runPhase += dt * (6f + speed * 0.4f) * min(speed / START_SPEED, 1f)

        val targetX = laneX(lane)
        val step = LANE_SWITCH_SPEED * dt
        x = if (abs(targetX - x) <= step) targetX else x + if (targetX > x) step else -step

        if (jumpBuffer > 0f) jumpBuffer -= dt
        if (rollTime > 0f) rollTime -= dt
        if (height <= 0f && jumpBuffer > 0f) {
            speedY = if (superJumpTime > 0f) SUPER_JUMP_SPEED else JUMP_SPEED
            jumpBuffer = 0f
            jumps++
            rollTime = 0f
        }
        if (height > 0f || speedY > 0f) {
            speedY -= GRAVITY * dt
            height += speedY * dt
            if (height <= 0f) {
                height = 0f
                speedY = 0f
            }
        }
    }

    private fun scrollWorld(dz: Float, dt: Float) {
        for (obstacle in obstacles) {
            obstacle.z -= dz
            if (obstacle.hitAge >= 0f) obstacle.hitAge += dt
        }
        val pull = min(dt * MAGNET_PULL, 1f)
        for (cookie in cookies) {
            cookie.z -= dz
            if (cookie.fallSpeed > 0f) {
                cookie.y -= cookie.fallSpeed * dt
                if (cookie.y <= COOKIE_Y) {
                    cookie.y = COOKIE_Y
                    cookie.fallSpeed = 0f
                }
            }
            if (magnetTime > 0f && cookie.z < MAGNET_RANGE) {
                // Cookies fly to the kid.
                cookie.x += (x - cookie.x) * pull
                cookie.y += (height + 0.9f - cookie.y) * pull
                cookie.z -= cookie.z * pull
            }
        }
        obstacles.removeAll { it.z + it.kind.length < DESPAWN_Z }
        cookies.removeAll { it.z < DESPAWN_Z }
    }

    private fun spawnRows(dz: Float) {
        untilNextRow -= dz
        if (untilNextRow > 0f) return

        val z = SPAWN_Z
        val choices = when {
            runTime < 5f -> 1
            runTime < 25f -> 5
            else -> 7
        }
        val length = when (random.nextInt(choices)) {
            0 -> cookieLine(randomLane(), z, 6)
            1 -> fenceWithArc(randomLane(), z)
            2 -> laundryWithCookies(randomLane(), z)
            3 -> vanWithCookies(z)
            4 -> fenceAndLaundry(z)
            5 -> twoVans(z)
            else -> threeFences(z)
        }
        untilNextRow = length + speed * (0.9f + random.nextFloat() * 0.8f) + 6f
    }

    private fun randomLane() = random.nextInt(3) - 1

    /** A random lane other than [lane]. */
    private fun otherLane(lane: Int): Int {
        val other = randomLane()
        return if (other != lane) other else if (lane == 1) -1 else lane + 1
    }

    private fun obstacle(kind: ObstacleKind, lane: Int, z: Float): Float {
        obstacles.add(Obstacle(kind, lane, z))
        return kind.length
    }

    private fun cookieLine(lane: Int, z: Float, count: Int, y: Float = COOKIE_Y): Float {
        for (i in 0 until count) cookies.add(Cookie(laneX(lane), z + i * COOKIE_SPACING, y))
        return (count - 1) * COOKIE_SPACING
    }

    /** A fence with a rainbow of cookies following the jump over it. */
    private fun fenceWithArc(lane: Int, z: Float): Float {
        val fenceZ = z + 4f
        obstacle(ObstacleKind.FENCE, lane, fenceZ)
        for (i in -2..2) {
            val offset = i * 1.5f
            val bump = 1f - (offset / 3.6f) * (offset / 3.6f)
            cookies.add(Cookie(laneX(lane), fenceZ + offset, 1f + 0.9f * bump))
        }
        return 8f
    }

    /** A washing line with a row of low cookies to grab while ducking. */
    private fun laundryWithCookies(lane: Int, z: Float): Float {
        obstacle(ObstacleKind.LAUNDRY, lane, z + 4.4f)
        return cookieLine(lane, z, 5, y = 0.45f)
    }

    private fun vanWithCookies(z: Float): Float {
        val vanLane = randomLane()
        obstacle(ObstacleKind.VAN, vanLane, z)
        cookieLine(otherLane(vanLane), z, 4)
        return ObstacleKind.VAN.length
    }

    private fun fenceAndLaundry(z: Float): Float {
        val fenceLane = randomLane()
        val laundryLane = otherLane(fenceLane)
        obstacle(ObstacleKind.FENCE, fenceLane, z)
        obstacle(ObstacleKind.LAUNDRY, laundryLane, z)
        cookieLine(-fenceLane - laundryLane, z - 2f, 3)
        return ObstacleKind.FENCE.length
    }

    /** Only one lane is open: switch to it. */
    private fun twoVans(z: Float): Float {
        val open = randomLane()
        for (lane in -1..1) if (lane != open) obstacle(ObstacleKind.VAN, lane, z)
        cookieLine(open, z, 4)
        return ObstacleKind.VAN.length
    }

    /** Fences everywhere: jump! */
    private fun threeFences(z: Float): Float {
        for (lane in -1..1) obstacle(ObstacleKind.FENCE, lane, z)
        return ObstacleKind.FENCE.length
    }

    private fun checkCollisions() {
        val top = height + if (rolling) DUCK_HEIGHT else STAND_HEIGHT

        if (invincible <= 0f) {
            for (obstacle in obstacles) {
                val kind = obstacle.kind
                if (obstacle.hitAge < 0f &&
                    abs(x - laneX(obstacle.lane)) < kind.halfWidth + PLAYER_HALF_WIDTH - HIT_MARGIN &&
                    obstacle.z < PLAYER_HALF_DEPTH &&
                    obstacle.z + kind.length > -PLAYER_HALF_DEPTH &&
                    height < kind.top - HIT_MARGIN &&
                    top > kind.bottom + HIT_MARGIN
                ) {
                    hitObstacle(obstacle)
                    break
                }
            }
        }

        for (i in cookies.indices.reversed()) {
            val cookie = cookies[i]
            if (abs(cookie.x - x) < 0.75f &&
                abs(cookie.z) < 0.7f &&
                cookie.y > height - 0.35f &&
                cookie.y < top + 0.35f
            ) {
                cookies.removeAt(i)
                cookieCount += if (doubleCookies) 2 else 1
                record = max(record, cookieCount)
                cookieAge = 0f
            }
        }
    }

    private fun hitObstacle(obstacle: Obstacle) {
        obstacle.hitAge = 0f
        obstacle.hitSide = if (x > laneX(obstacle.lane)) -1f else 1f
        if (firstHit < 0f) firstHit = runTime
        if (hasShield) {
            hasShield = false
            shieldSaves++
            invincible = HIT_INVINCIBLE_TIME
            shake = 0.2f
            showMessage("SCHILD!")
            return
        }
        showMessage("AU!")
        crashes++
        if (dangerTime > 0f) {
            // Second crash within the danger time: oma has you.
            phase = Phase.CAUGHT
            caughtTime = 0f
            omaGap = OMA_LUNGE_GAP
            dangerTime = 0f
            shake = 0.3f
            return
        }
        dangerTime = if (omaSleepy) SLEEPY_DANGER_TIME else DANGER_TIME
        invincible = HIT_INVINCIBLE_TIME
        shake = 0.25f
        omaGap = OMA_CLOSE_GAP
        shout = "Bijna had ik je!"
        shoutTimer = 1.8f
    }

    private fun updateOma(dt: Float) {
        val omaTargetX = x + if (lane > 0) -OMA_SIDE_OFFSET else OMA_SIDE_OFFSET
        omaX += (omaTargetX - omaX) * min(dt * OMA_STEER_RATE, 1f)
        // Oma stays put while swinging her rolling pin.
        val rate = if (phase == Phase.CAUGHT) OMA_FOLLOW_RATE * 3f else OMA_FOLLOW_RATE
        if (omaSwing <= 0f) omaShownGap += (omaGap - omaShownGap) * min(dt * rate, 1f)
    }

    private fun updateShouts(dt: Float) {
        shoutTimer -= dt
        if (shoutTimer <= 0f) {
            if (shout == null) {
                shout = OMA_SHOUTS[shoutIndex++ % OMA_SHOUTS.size]
                shoutTimer = 1.8f
            } else {
                shout = null
                shoutTimer = 4f + random.nextFloat() * 3f
            }
        }
    }

    private fun showMessage(text: String) {
        message = text
        messageAge = 0f
    }
}

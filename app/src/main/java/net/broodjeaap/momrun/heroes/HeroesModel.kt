package net.broodjeaap.momrun.heroes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import net.broodjeaap.momrun.game.CookieKind
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sign
import kotlin.random.Random

const val MAP_W = 10
const val MAP_H = 14
const val MOVES_PER_DAY = 8
const val MAX_STACKS = 5
const val DAYS_PER_WEEK = 7
/** How often each castle building can be upgraded. */
const val MAX_UPGRADE = 20
/** Every upgrade costs this much more than the one before. */
private const val UPGRADE_GROWTH = 1.4
private const val START_ARMY = 20

data class Point(val x: Int, val y: Int)

/** Steps between two tiles when walking diagonally is allowed. */
fun distance(a: Point, b: Point) = max(abs(a.x - b.x), abs(a.y - b.y))

enum class Side { PLAYER, OMA }

/** Every kind of soldier: the player's cookie army and oma's army. */
enum class UnitType(
    val label: String,
    val icon: String,
    val side: Side,
    val attack: Int,
    val defense: Int,
    val minDamage: Int,
    val maxDamage: Int,
    val health: Int,
    val speed: Int,
    val ranged: Boolean,
    /** Bakery cookies per soldier. */
    val price: Long,
    /** How many can be recruited each week. */
    val weekly: Int,
) {
    MONSTER("Koekiemonster", "🍪", Side.PLAYER, 2, 2, 1, 3, 8, 4, false, 15, 10),
    GINGER("Peperkoekmannetje", "🏃", Side.PLAYER, 4, 3, 2, 4, 12, 7, false, 30, 6),
    KNIGHT("Chocoladeridder", "🛡️", Side.PLAYER, 7, 8, 5, 8, 30, 4, false, 80, 4),
    CANNON("Knalkanon", "💣", Side.PLAYER, 8, 4, 6, 10, 20, 3, true, 120, 3),
    UNICORN("Regenboog-eenhoorn", "🦄", Side.PLAYER, 12, 12, 15, 25, 80, 7, false, 400, 2),
    KNITTER("Breinaald-oma", "👵", Side.OMA, 3, 3, 1, 3, 10, 4, false, 0, 0),
    CAT("Boze kat", "🐈", Side.OMA, 5, 2, 2, 4, 9, 8, false, 0, 0),
    TEAPOT("Theepot-golem", "🫖", Side.OMA, 6, 9, 4, 7, 35, 3, false, 0, 0),
    YARN("Wolbol-gooier", "🧶", Side.OMA, 6, 3, 3, 6, 15, 4, true, 0, 0),
    ROLLER("Deegroller-oma", "🧓", Side.OMA, 11, 10, 12, 20, 70, 5, false, 0, 0),
    BOSS("Oma de Grote", "👑", Side.OMA, 20, 18, 40, 60, 600, 6, false, 0, 0),
}

/** Castle buildings: each one lets you recruit one kind of soldier. */
enum class Building(
    val label: String,
    val icon: String,
    val unit: UnitType,
    val price: Long,
    val special: CookieKind?,
    val specialPrice: Long,
) {
    STALL("Koekjeskraam", "🏪", UnitType.MONSTER, 0, null, 0),
    GINGER_HOUSE("Peperkoekhuisje", "🏠", UnitType.GINGER, 150, null, 0),
    CHOCO_BARRACKS("Chocoladekazerne", "🏯", UnitType.KNIGHT, 400, CookieKind.CHOCO, 5),
    WORKSHOP("Knalwerkplaats", "🔧", UnitType.CANNON, 600, CookieKind.BURST, 5),
    RAINBOW_STABLE("Regenboogstal", "🌈", UnitType.UNICORN, 1500, CookieKind.RAINBOW, 5),
}

class Stack(val type: UnitType, var count: Int)

/** Adds soldiers to an army, joining a stack of the same kind; false when there is no room. */
fun MutableList<Stack>.addUnits(type: UnitType, count: Int): Boolean {
    if (count <= 0) return true
    firstOrNull { it.type == type }?.let {
        it.count += count
        return true
    }
    if (size >= MAX_STACKS) return false
    add(Stack(type, count))
    return true
}

fun List<Stack>.describe() = joinToString(", ") { "${it.count} ${it.type.label}" }

enum class Terrain(val walkable: Boolean) { GRASS(true), TREE(false), WATER(false), MOUNTAIN(false) }

enum class ThingKind { TREASURE, CHEST, MINE, ENEMY, OMA_CASTLE }

/** Something on the adventure map; [amount] is cookies for treasure, chests and mines. */
class Thing(
    val id: Int,
    val kind: ThingKind,
    val at: Point,
    val army: List<Stack> = emptyList(),
    val amount: Long = 0,
    val special: CookieKind = CookieKind.NORMAL,
)

/**
 * The adventure map, made from a seed so it can be rebuilt instead of saved: the player's castle
 * bottom left, oma's castle top right, and treasure, bakeries and oma's armies in between. The
 * further from home, the stronger oma's armies.
 */
class AdventureMap(val seed: Long, val level: Int) {
    private val terrain = Array(MAP_H) { Array(MAP_W) { Terrain.GRASS } }
    val castle = Point(1, MAP_H - 2)
    val omaCastle = Point(MAP_W - 2, 1)
    val things = ArrayList<Thing>()

    init {
        generate(Random(seed * 31 + level))
    }

    fun inside(p: Point) = p.x in 0 until MAP_W && p.y in 0 until MAP_H

    fun terrainAt(p: Point) = terrain[p.y][p.x]

    private fun generate(random: Random) {
        val obstacles = listOf(Terrain.TREE, Terrain.TREE, Terrain.MOUNTAIN, Terrain.WATER)
        repeat(16) {
            val kind = obstacles[random.nextInt(obstacles.size)]
            val cx = random.nextInt(MAP_W)
            val cy = random.nextInt(MAP_H)
            repeat(1 + random.nextInt(4)) {
                val p = Point(cx + random.nextInt(-1, 2), cy + random.nextInt(-1, 2))
                if (inside(p)) terrain[p.y][p.x] = kind
            }
        }
        // A winding road from home to oma's castle, so she can always be reached.
        var p = castle
        clearAround(castle)
        clearAround(omaCastle)
        while (p != omaCastle) {
            val dx = (omaCastle.x - p.x).sign
            val dy = (omaCastle.y - p.y).sign
            p = if (dx != 0 && (dy == 0 || random.nextBoolean())) Point(p.x + dx, p.y) else Point(p.x, p.y + dy)
            terrain[p.y][p.x] = Terrain.GRASS
        }

        val free = reachableFrom(castle)
            .filter { distance(it, castle) > 1 && distance(it, omaCastle) > 1 }
            .shuffled(random)
            .toMutableList()
        var id = 0
        things += Thing(id++, ThingKind.OMA_CASTLE, omaCastle, bossArmy())
        repeat(10) {
            val at = free.removeLastOrNull() ?: return
            things += Thing(id++, ThingKind.TREASURE, at, amount = (20L + random.nextInt(41)) * level)
        }
        val specials = listOf(CookieKind.CHOCO, CookieKind.SPICY, CookieKind.BURST, CookieKind.RAINBOW)
        repeat(4) {
            val at = free.removeLastOrNull() ?: return
            things += Thing(id++, ThingKind.CHEST, at, amount = 2L + random.nextInt(3), special = specials[random.nextInt(specials.size)])
        }
        repeat(3) {
            val at = free.removeLastOrNull() ?: return
            things += Thing(id++, ThingKind.MINE, at, amount = 20L * level)
        }
        // Oma's armies get stronger the further they stand from home: the nearest two are easy.
        val guards = List(8) { free.removeLastOrNull() }.filterNotNull()
            .sortedBy { abs(it.x - castle.x) + abs(it.y - castle.y) }
        for ((rank, at) in guards.withIndex()) {
            things += Thing(id++, ThingKind.ENEMY, at, enemyArmy(1 + rank * 4 / guards.size, random))
        }
    }

    private fun clearAround(center: Point) {
        for (y in center.y - 1..center.y + 1) for (x in center.x - 1..center.x + 1) {
            if (inside(Point(x, y))) terrain[y][x] = Terrain.GRASS
        }
    }

    private fun reachableFrom(start: Point): List<Point> {
        val seen = HashSet<Point>()
        val queue = ArrayDeque(listOf(start))
        seen += start
        while (queue.isNotEmpty()) {
            val p = queue.removeFirst()
            for (next in neighbours(p)) {
                if (terrainAt(next).walkable && seen.add(next)) queue.addLast(next)
            }
        }
        return seen.toList()
    }

    private fun scaled(count: Int) = max(1, (count * (1 + 0.5 * (level - 1))).roundToInt())

    private fun enemyArmy(tier: Int, random: Random): List<Stack> {
        fun stack(type: UnitType, from: Int, to: Int) = Stack(type, scaled(from + random.nextInt(to - from + 1)))
        return when (tier) {
            1 -> listOf(stack(UnitType.KNITTER, 8, 14), stack(UnitType.CAT, 4, 6))
            2 -> listOf(stack(UnitType.KNITTER, 15, 25), stack(UnitType.YARN, 5, 8), stack(UnitType.CAT, 6, 10))
            3 -> listOf(stack(UnitType.TEAPOT, 6, 10), stack(UnitType.YARN, 8, 12), stack(UnitType.CAT, 10, 14))
            else -> listOf(stack(UnitType.ROLLER, 3, 5), stack(UnitType.TEAPOT, 10, 14), stack(UnitType.YARN, 12, 16))
        }
    }

    private fun bossArmy() = listOf(
        Stack(UnitType.BOSS, 1),
        Stack(UnitType.ROLLER, scaled(6)),
        Stack(UnitType.TEAPOT, scaled(12)),
        Stack(UnitType.YARN, scaled(15)),
    )

    fun neighbours(p: Point): List<Point> {
        val result = ArrayList<Point>(8)
        for (dy in -1..1) for (dx in -1..1) {
            if (dx == 0 && dy == 0) continue
            val next = Point(p.x + dx, p.y + dy)
            if (inside(next)) result += next
        }
        return result
    }
}

/** What happened when the hero stepped onto a tile, to tell the player. */
sealed class MapEvent {
    class Treasure(val amount: Long) : MapEvent()
    class Chest(val kind: CookieKind, val amount: Long) : MapEvent()
    class Mine(val income: Long) : MapEvent()
    class Home(val joined: Int) : MapEvent()
}

/** What the player gets for beating an army. */
class Reward(val cookies: Long, val xp: Long, val special: CookieKind, val specialAmount: Long, val levelUp: Boolean)

/**
 * One game of Koekjeshelden: the map, the hero walking over it day by day, the castle with its
 * buildings and soldiers for sale, and what has been picked up or beaten already. Main thread only.
 */
class Campaign(val seed: Long, val level: Int) {
    val map = AdventureMap(seed, level)
    var hero = map.castle
    var moves = MOVES_PER_DAY
    var day = 1
    var heroLevel = 1
    var xp = 0L
    val army = mutableListOf<Stack>()
    /** Soldiers recruited while the hero was away; they join when the hero comes home. */
    val garrison = mutableListOf<Stack>()
    val built = mutableSetOf(Building.STALL)
    /** Soldiers of each kind that can be recruited this week. */
    val available = IntArray(UnitType.entries.size)
    val cleared = mutableSetOf<Int>()
    val owned = mutableSetOf<Int>()
    var won = false
    /** How often each building was upgraded; by [Building.ordinal]. */
    val upgrades = IntArray(Building.entries.size)
    /** Only one building can be built or upgraded each day, like in Heroes. */
    var builtToday = false

    /** Bumped on every change, so the screens redraw. */
    var version by mutableIntStateOf(0)
        private set

    val week get() = (day - 1) / DAYS_PER_WEEK + 1

    /** Extra attack and defense for the hero's soldiers. */
    val bonus get() = heroLevel - 1

    /** The hero's bonus plus the upgrades of the building that trains [type]. */
    fun bonusFor(type: UnitType) = bonus + (Building.entries.firstOrNull { it.unit == type }?.let { upgrades[it.ordinal] } ?: 0)

    /** Soldiers [building] brings each week: every upgrade adds half of the base. */
    fun weekly(building: Building) = building.unit.weekly * (2 + upgrades[building.ordinal]) / 2

    fun maxed(building: Building) = upgrades[building.ordinal] >= MAX_UPGRADE

    /** Plain cookies for the next upgrade of [building]. */
    fun upgradePrice(building: Building) = (max(building.price, 100L) * UPGRADE_GROWTH.pow(upgrades[building.ordinal] + 1)).roundToLong()

    /** Special cookies for the next upgrade, for buildings that need them. */
    fun upgradeSpecialPrice(building: Building) = building.specialPrice * (upgrades[building.ordinal] + 1)

    val xpForNext get() = 100L * heroLevel * heroLevel

    val atHome get() = hero == map.castle

    fun changed() {
        version++
    }

    /** A brand new game: a few cookie monsters and this week's soldiers in the shop. */
    fun startFresh() {
        army.addUnits(UnitType.MONSTER, START_ARMY)
        weeklyGrowth()
    }

    fun thingAt(p: Point) = map.things.firstOrNull { it.at == p && it.id !in cleared }

    /** Tiles the hero can walk over on the way to [target]; armies block the way unless they are the target. */
    private fun passable(p: Point, target: Point): Boolean {
        if (!map.terrainAt(p).walkable) return false
        val thing = thingAt(p) ?: return true
        return p == target || (thing.kind != ThingKind.ENEMY && thing.kind != ThingKind.OMA_CASTLE)
    }

    /** The shortest way from the hero to [target], without the hero's own tile; null when it cannot be reached. */
    fun path(target: Point): List<Point>? {
        if (!map.inside(target) || target == hero || !passable(target, target)) return null
        val from = HashMap<Point, Point>()
        val queue = ArrayDeque(listOf(hero))
        from[hero] = hero
        while (queue.isNotEmpty()) {
            val p = queue.removeFirst()
            if (p == target) break
            for (next in map.neighbours(p)) {
                // Armies only let you in as the end of the road, never through.
                if (next !in from && passable(next, target)) {
                    from[next] = p
                    queue.addLast(next)
                }
            }
        }
        if (target !in from) return null
        val steps = ArrayList<Point>()
        var p = target
        while (p != hero) {
            steps += p
            p = from.getValue(p)
        }
        return steps.reversed()
    }

    /** Moves the hero one step and handles what lies there; armies are fought, not walked onto. */
    fun step(to: Point): MapEvent? {
        hero = to
        moves--
        val thing = thingAt(to)
        val event = when (thing?.kind) {
            ThingKind.TREASURE -> {
                cleared += thing.id
                MapEvent.Treasure(thing.amount)
            }
            ThingKind.CHEST -> {
                cleared += thing.id
                MapEvent.Chest(thing.special, thing.amount)
            }
            ThingKind.MINE -> if (owned.add(thing.id)) MapEvent.Mine(thing.amount) else null
            else -> if (atHome) comeHome() else null
        }
        changed()
        return event
    }

    private fun comeHome(): MapEvent? {
        var joined = 0
        val iterator = garrison.iterator()
        while (iterator.hasNext()) {
            val stack = iterator.next()
            if (army.addUnits(stack.type, stack.count)) {
                joined += stack.count
                iterator.remove()
            }
        }
        return if (joined > 0) MapEvent.Home(joined) else null
    }

    /** Ends the day; returns the cookies the bakeries brought in. */
    fun endDay(): Long {
        day++
        moves = MOVES_PER_DAY
        builtToday = false
        if ((day - 1) % DAYS_PER_WEEK == 0) weeklyGrowth()
        changed()
        return owned.sumOf { id -> map.things.first { it.id == id }.amount }
    }

    private fun weeklyGrowth() {
        for (building in built) available[building.unit.ordinal] += weekly(building)
    }

    /** Builds [building]; the caller has paid already. New buildings bring this week's soldiers right away. */
    fun build(building: Building) {
        if (builtToday) return
        if (built.add(building)) available[building.unit.ordinal] += weekly(building)
        builtToday = true
        changed()
    }

    /** Upgrades [building] one level; the caller has paid already. Uses up today's building. */
    fun upgrade(building: Building) {
        if (builtToday || building !in built || maxed(building)) return
        upgrades[building.ordinal]++
        builtToday = true
        changed()
    }

    /** Recruits [count] soldiers; the caller has paid already. They join the hero if the hero is home. */
    fun recruit(type: UnitType, count: Int) {
        available[type.ordinal] -= count
        if (!(atHome && army.addUnits(type, count))) garrison.addUnits(type, count)
        changed()
    }

    fun startBattle(thing: Thing) = Battle(army, thing.army, ::bonusFor)

    /** Settles a battle: the survivors stay with the hero; a win clears the army and pays out. */
    fun finishBattle(thing: Thing, battle: Battle, random: Random = Random.Default): Reward? {
        army.clear()
        army.addAll(battle.survivors(Side.PLAYER))
        if (battle.winner != Side.PLAYER) {
            // Beaten: the hero runs home, without an army.
            hero = map.castle
            moves = 0
            comeHome()
            changed()
            return null
        }
        cleared += thing.id
        hero = thing.at
        if (thing.kind == ThingKind.OMA_CASTLE) won = true
        val power = thing.army.sumOf { it.count.toLong() * it.type.health }
        val gained = power / 3
        xp += gained
        var levelUp = false
        while (xp >= xpForNext) {
            xp -= xpForNext
            heroLevel++
            levelUp = true
        }
        val specials = listOf(CookieKind.CHOCO, CookieKind.SPICY, CookieKind.BURST, CookieKind.RAINBOW)
        changed()
        return Reward(power * 2, gained, specials[random.nextInt(specials.size)], 1 + power / 150, levelUp)
    }

    /** The next, harder map; the hero keeps level, soldiers and castle. */
    fun next(): Campaign {
        val next = Campaign(seed + 1, level + 1)
        next.heroLevel = heroLevel
        next.xp = xp
        next.army.addAll(army)
        next.garrison.addAll(garrison)
        next.built.addAll(built)
        upgrades.copyInto(next.upgrades)
        available.copyInto(next.available)
        return next
    }
}

/** A fighting stack on the battlefield. [health] is what the top soldier has left. */
class Fighter(val type: UnitType, var count: Int, val side: Side, var at: Point) {
    var health = type.health
    var retaliated = false
    var defending = false
    val alive get() = count > 0
    val totalHealth get() = if (count == 0) 0 else (count - 1) * type.health + health
    val name get() = "${type.label} ×$count"
}

const val BATTLE_W = 9
const val BATTLE_H = 7
private val START_ROWS = intArrayOf(3, 1, 5, 0, 6)
private const val LOG_LINES = 4

/**
 * A turn-based battle like in Heroes: every stack takes its turn by speed, walks, and hits an
 * enemy next to it (who hits back once a round), or shoots from afar. [bonus] is the extra
 * attack and defense of each soldier type on the player's side.
 */
class Battle(playerArmy: List<Stack>, enemyArmy: List<Stack>, private val bonus: (UnitType) -> Int, private val random: Random = Random.Default) {
    val fighters = ArrayList<Fighter>()
    private val queue = ArrayDeque<Fighter>()
    var active: Fighter? = null
        private set
    var round = 0
        private set
    var winner: Side? = null
        private set
    val log = ArrayDeque<String>()
    /** The stack that was hit last, to flash it. */
    var lastHit: Fighter? = null
        private set

    var version by mutableIntStateOf(0)
        private set

    init {
        for ((i, stack) in playerArmy.withIndex()) {
            fighters += Fighter(stack.type, stack.count, Side.PLAYER, Point(0, START_ROWS[i % START_ROWS.size]))
        }
        for ((i, stack) in enemyArmy.withIndex()) {
            fighters += Fighter(stack.type, stack.count, Side.OMA, Point(BATTLE_W - 1, START_ROWS[i % START_ROWS.size]))
        }
        checkWinner()
        if (winner == null) nextTurn()
    }

    fun fighterAt(p: Point) = fighters.firstOrNull { it.alive && it.at == p }

    private fun inside(p: Point) = p.x in 0 until BATTLE_W && p.y in 0 until BATTLE_H

    /** Free tiles [fighter] can walk to this turn, with the steps it takes. */
    fun reachable(fighter: Fighter): Map<Point, Int> {
        val steps = HashMap<Point, Int>()
        val queue = ArrayDeque(listOf(fighter.at))
        steps[fighter.at] = 0
        while (queue.isNotEmpty()) {
            val p = queue.removeFirst()
            val taken = steps.getValue(p)
            if (taken == fighter.type.speed) continue
            for (dy in -1..1) for (dx in -1..1) {
                val next = Point(p.x + dx, p.y + dy)
                if (!inside(next) || next in steps || fighterAt(next) != null) continue
                steps[next] = taken + 1
                queue.addLast(next)
            }
        }
        return steps
    }

    /** Where [fighter] can stand to hit [target] this turn, or null when it is too far. */
    fun approach(fighter: Fighter, target: Fighter): Point? {
        if (distance(fighter.at, target.at) == 1) return fighter.at
        return reachable(fighter).entries
            .filter { distance(it.key, target.at) == 1 }
            .minByOrNull { it.value }
            ?.key
    }

    fun canShoot(fighter: Fighter) = fighter.type.ranged

    fun playerMove(to: Point): Boolean {
        val fighter = active ?: return false
        if (fighter.side != Side.PLAYER || to == fighter.at || to !in reachable(fighter)) return false
        fighter.at = to
        endTurn()
        return true
    }

    fun playerAttack(target: Fighter): Boolean {
        val fighter = active ?: return false
        if (fighter.side != Side.PLAYER || target.side == fighter.side || !target.alive) return false
        if (canShoot(fighter)) {
            strike(fighter, target, shot = true)
        } else {
            val spot = approach(fighter, target) ?: run {
                say("${target.type.label} is te ver weg!")
                return false
            }
            fighter.at = spot
            melee(fighter, target)
        }
        endTurn()
        return true
    }

    fun defend() {
        val fighter = active ?: return
        fighter.defending = true
        say("${fighter.name} verdedigt")
        endTurn()
    }

    /** Lets the computer play the active stack: oma's side, or the player's on automatic. */
    fun autoAct() {
        val fighter = active ?: return
        val enemies = fighters.filter { it.alive && it.side != fighter.side }
        if (enemies.isEmpty()) return
        if (canShoot(fighter)) {
            strike(fighter, enemies.maxBy { it.totalHealth }, shot = true)
        } else {
            val reachableTarget = enemies
                .mapNotNull { enemy -> approach(fighter, enemy)?.let { enemy to it } }
                .minByOrNull { (enemy, _) -> enemy.totalHealth }
            if (reachableTarget != null) {
                fighter.at = reachableTarget.second
                melee(fighter, reachableTarget.first)
            } else {
                // Walk as close as possible to the nearest enemy.
                val nearest = enemies.minBy { distance(it.at, fighter.at) }
                fighter.at = reachable(fighter).keys.minBy { distance(it, nearest.at) }
            }
        }
        endTurn()
    }

    fun survivors(side: Side) = fighters.filter { it.alive && it.side == side }.map { Stack(it.type, it.count) }

    private fun melee(attacker: Fighter, target: Fighter) {
        strike(attacker, target, shot = false)
        if (target.alive && !target.retaliated) {
            target.retaliated = true
            strike(target, attacker, shot = false)
        }
    }

    private fun strike(attacker: Fighter, target: Fighter, shot: Boolean) {
        val killed = hurt(target, damage(attacker, target))
        lastHit = target
        val verb = if (shot) "schiet op" else "valt aan:"
        say("${attacker.name} $verb ${target.type.label}, $killed verslagen")
    }

    private fun damage(attacker: Fighter, target: Fighter): Int {
        val attack = attacker.type.attack + if (attacker.side == Side.PLAYER) bonus(attacker.type) else 0
        var defense = (target.type.defense + if (target.side == Side.PLAYER) bonus(target.type) else 0).toDouble()
        if (target.defending) defense *= 1.3
        val rolls = minOf(attacker.count, 10)
        var total = 0
        repeat(rolls) { total += random.nextInt(attacker.type.minDamage, attacker.type.maxDamage + 1) }
        val base = total.toDouble() * attacker.count / rolls
        val difference = attack - defense
        val factor = if (difference >= 0) 1 + 0.05 * difference else 1 / (1 - 0.05 * difference)
        return max(1, (base * factor).roundToInt())
    }

    /** Takes [damage] off a stack and returns how many soldiers fell. */
    private fun hurt(target: Fighter, damage: Int): Int {
        val before = target.count
        val left = target.totalHealth - damage
        if (left <= 0) {
            target.count = 0
        } else {
            target.count = (left + target.type.health - 1) / target.type.health
            target.health = left - (target.count - 1) * target.type.health
        }
        return before - target.count
    }

    private fun say(text: String) {
        log.addLast(text)
        while (log.size > LOG_LINES) log.removeFirst()
        version++
    }

    private fun checkWinner() {
        val playerAlive = fighters.any { it.alive && it.side == Side.PLAYER }
        val omaAlive = fighters.any { it.alive && it.side == Side.OMA }
        winner = when {
            !playerAlive -> Side.OMA
            !omaAlive -> Side.PLAYER
            else -> null
        }
    }

    private fun endTurn() {
        checkWinner()
        if (winner != null) {
            active = null
            version++
            return
        }
        nextTurn()
    }

    private fun nextTurn() {
        while (queue.isNotEmpty() && !queue.first().alive) queue.removeFirst()
        if (queue.isEmpty()) {
            round++
            for (fighter in fighters) fighter.retaliated = false
            queue.addAll(
                fighters.filter { it.alive }
                    .sortedWith(compareByDescending<Fighter> { it.type.speed }.thenBy { it.side.ordinal }),
            )
        }
        val next = queue.removeFirst()
        next.defending = false
        active = next
        version++
    }
}

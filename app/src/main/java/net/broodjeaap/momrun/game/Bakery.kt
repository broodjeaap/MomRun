package net.broodjeaap.momrun.game

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import java.util.Locale
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToLong

private const val KEY_COOKIES = "bakery_cookies"
private const val KEY_LAST_TICK = "bakery_last_tick"
private const val KEY_HELPER_PREFIX = "helper_"
private const val KEY_BOOST_PREFIX = "boost_"
private const val KEY_LEVEL_PREFIX = "level_"
private const val KEY_WALLET_PREFIX = "wallet_"
private const val KEY_FLOOR = "bakery_floor"
private const val KEY_TOTAL_EATEN = "bakery_total_eaten"
private const val KEY_TAPS = "bakery_taps"
private const val KEY_EATEN_PREFIX = "eaten_"
private const val PRICE_GROWTH = 1.15
/** Oma bakes for at most this long while the app is closed. */
private const val MAX_OFFLINE_MS = 8L * 60 * 60 * 1000
/** Shorter breaks than this are not worth a "while you were away" message. */
private const val OFFLINE_MESSAGE_MS = 60_000L
private const val GOLDEN_MINIMUM = 10L

/** Helpers bake bakery cookies on their own; each one bought makes the next one dearer. */
enum class Helper(val label: String, val icon: String, val basePrice: Long, val perSecond: Double) {
    OPA("Opa", "👴", 15, 0.1),
    OVEN("Oven", "🔥", 100, 1.0),
    BAKER("Bakker", "🧑‍🍳", 500, 4.0),
    FACTORY("Koekjesfabriek", "🏭", 1500, 12.0),
    VAN("Koekjesbus", "🚚", 6000, 40.0),
    ROCKET("Koekjesraket", "🚀", 25_000, 150.0),
    VOLCANO("Koekjesvulkaan", "🌋", 100_000, 600.0),
    RAINBOW("Regenboogfabriek", "🌈", 500_000, 2500.0),
}

/*
 * What each upgrade does at a given level. Shared by the game and by the texts in the shop, so
 * the shop always tells the truth.
 */
fun tapAt(level: Int) = 1L + 2L * level
fun speedAt(level: Int) = 1.0 + 0.25 * level
fun specialAt(level: Int) = 1f + 0.15f * level
fun chocoAt(level: Int) = 5L + 3L * level
fun mouthAt(level: Int) = 1f + 0.12f * level
fun fireAt(level: Int) = 6f + 2f * level
/** How far the monster sucks cookies in, in mouth sizes; 0 is no suction at all. */
fun suctionAt(level: Int) = if (level == 0) 0f else 1.5f + 0.5f * level
fun burstAt(level: Int) = 10 + 5 * level
fun minisAt(level: Int) = level
fun rainbowFactorAt(level: Int) = 3L + level
fun rainbowTimeAt(level: Int) = 10f + 2f * level
fun luckAt(level: Int) = 1f + 0.5f * level
fun stomachAt(level: Int) = 2f * 0.8f.pow(level)
fun treasureAt(level: Int) = 30L + 15L * level

/**
 * Upgrades with levels: every level makes something faster or bigger, and the next level costs
 * more. Each upgrade is paid with one kind of cookie that the monster ate.
 */
enum class Upgrade(
    val label: String,
    val icon: String,
    val currency: CookieKind,
    val basePrice: Long,
    val growth: Double,
    val maxLevel: Int,
    val describe: (Int) -> String,
) {
    TAP("Sterke vinger", "👆", CookieKind.NORMAL, 25, 1.6, 20, { "Elke tik op de fabriek: +${tapAt(it)}" }),
    SPEED("Turbo-oven", "⚡", CookieKind.NORMAL, 100, 1.8, 25, { "Alle hulpjes bakken ${times(speedAt(it))} zo snel" }),
    RECIPE("Geheim recept", "📜", CookieKind.NORMAL, 200, 1.7, 10, {
        "Bijzondere koekjes komen ${times(specialAt(it).toDouble())} zo vaak"
    }),
    CHOCO("Extra chocola", "🍫", CookieKind.CHOCO, 5, 1.5, 20, { "Chocoladekoekjes zijn ${chocoAt(it)}× zoveel waard" }),
    MOUTH("Grote mond", "👄", CookieKind.CHOCO, 10, 1.6, 10, { "De mond is ${times(mouthAt(it).toDouble())} zo groot" }),
    FIRE("Heter pepertje", "🔥", CookieKind.SPICY, 3, 1.6, 10, { "Het vuurmonster duurt ${fireAt(it).toInt()} seconden" }),
    SUCTION("Zuigkracht", "🌪️", CookieKind.SPICY, 5, 1.7, 8, {
        if (it == 0) "Nog geen zuigkracht" else "Zuigt koekjes aan van ${times(suctionAt(it).toDouble())} de mond ver"
    }),
    BURST("Grotere knal", "💥", CookieKind.BURST, 3, 1.5, 10, { "Knalkoekjes knallen in ${burstAt(it)} koekjes" }),
    MINIS("Mini-monsters", "👾", CookieKind.BURST, 5, 2.2, 4, {
        if (it == 0) "Nog geen mini-monsters" else "${minisAt(it)} mini-monster${if (it == 1) "" else "s"} eten vanzelf mee"
    }),
    RAINBOW("Regenboogkracht", "🌈", CookieKind.RAINBOW, 2, 1.6, 10, {
        "Regenboog: alles ${rainbowFactorAt(it)}× voor ${rainbowTimeAt(it).toInt()} seconden"
    }),
    LUCK("Gelukskoekje", "🍀", CookieKind.RAINBOW, 3, 1.8, 6, { "Gouden koekjes komen ${times(luckAt(it).toDouble())} zo vaak" }),
    STOMACH("IJzeren maag", "🦾", CookieKind.BROCCOLI, 3, 1.5, 8, {
        "Na broccoli ${String.format(Locale.forLanguageTag("nl"), "%.1f", stomachAt(it))} seconden misselijk"
    }),
    TREASURE("Gouden schat", "💰", CookieKind.GOLDEN, 1, 1.5, 10, { "Een gouden koekje geeft ${treasureAt(it)} seconden bakken" }),
}

/** Power-ups for the next run, bought with bakery cookies. */
enum class Boost(val label: String, val icon: String, val price: Long, val description: String) {
    MAGNET("Magneet", "🧲", 50, "Trekt 30 seconden alle koekjes naar je toe"),
    SHIELD("Schild", "🛡️", 75, "Je mag één keer gratis ergens tegenaan botsen"),
    SPRING_SHOES("Springschoenen", "👟", 60, "30 seconden superhoog springen, zelfs over de bus!"),
    RAIN("Koekjesregen", "🌧️", 80, "20 seconden lang regent het koekjes"),
    DOUBLE("Dubbele koekjes", "✨", 100, "Elk koekje telt dubbel, het hele rondje"),
    NIGHTCAP("Slaapmuts voor oma", "😴", 120, "Oma is na een botsing maar 10 seconden gevaarlijk"),
}

/**
 * Oma's bakery, a cookie clicker in the style of Leaf Blower Revolution: the factory throws
 * everything that is baked onto the floor (also while the app is closed), and only what the
 * cookie monster eats counts. Plain cookies are the bakery cookies; every special kind eaten also
 * goes into its own stock, to pay for its own upgrades. Kept in [prefs]; main thread only.
 */
class Bakery(private val prefs: SharedPreferences, private val clock: () -> Long = System::currentTimeMillis) {
    /** Eaten bakery cookies, to spend. */
    var cookies by mutableDoubleStateOf(Double.fromBits(prefs.getLong(KEY_COOKIES, 0.0.toRawBits())))
        private set
    /** Cookies thrown out of the factory, waiting to be eaten. */
    val floor = CookieFloor().apply { pending = Double.fromBits(prefs.getLong(KEY_FLOOR, 0.0.toRawBits())) }
    private val helpers = mutableStateListOf<Int>().apply {
        for (helper in Helper.entries) add(prefs.getInt(KEY_HELPER_PREFIX + helper.name, 0))
    }
    private val boosts = mutableStateListOf<Int>().apply {
        for (boost in Boost.entries) add(prefs.getInt(KEY_BOOST_PREFIX + boost.name, 0))
    }
    private val levels = mutableStateListOf<Int>().apply {
        for (upgrade in Upgrade.entries) add(prefs.getInt(KEY_LEVEL_PREFIX + upgrade.name, 0))
    }
    /** How many of each special kind the monster ate and has not spent; plain cookies are [cookies]. */
    private val wallet = mutableStateListOf<Long>().apply {
        for (kind in CookieKind.entries) add(prefs.getLong(KEY_WALLET_PREFIX + kind.name, 0L))
    }
    private var lastTick = prefs.getLong(KEY_LAST_TICK, clock())
    /** Every bakery cookie ever earned, also the ones spent since; for the goals. */
    var totalEaten = Double.fromBits(prefs.getLong(KEY_TOTAL_EATEN, 0.0.toRawBits()))
        private set
    /** Taps on the factory, ever. */
    var taps = prefs.getLong(KEY_TAPS, 0L)
        private set
    /** How many cookies of each kind the monsters ever ate. */
    private val eatenKinds = LongArray(CookieKind.entries.size) { prefs.getLong(KEY_EATEN_PREFIX + CookieKind.entries[it].name, 0L) }
    /** What every eaten bakery cookie is multiplied by, thanks to the goals reached. */
    var goalBonus by mutableDoubleStateOf(1.0)

    /** Cookies thrown out while the app was closed, to tell the player about; 0 when there is nothing to tell. */
    var offlineGain by mutableLongStateOf(0L)

    init {
        syncFloor()
    }

    val perSecond get() = Helper.entries.sumOf { count(it) * rate(it) }

    /** What one [helper] bakes per second, upgrades included. */
    fun rate(helper: Helper) = helper.perSecond * speedAt(level(Upgrade.SPEED))

    val tapValue get() = tapAt(level(Upgrade.TAP))
    val goldenFrequency get() = luckAt(level(Upgrade.LUCK))
    val chocoFactor get() = chocoAt(level(Upgrade.CHOCO))
    val mouthSize get() = mouthAt(level(Upgrade.MOUTH))
    val fireTime get() = fireAt(level(Upgrade.FIRE))
    val suctionReach get() = suctionAt(level(Upgrade.SUCTION))
    val miniMonsters get() = minisAt(level(Upgrade.MINIS))
    val rainbowFactor get() = rainbowFactorAt(level(Upgrade.RAINBOW))
    val rainbowTime get() = rainbowTimeAt(level(Upgrade.RAINBOW))
    val sickTime get() = stomachAt(level(Upgrade.STOMACH))

    fun level(upgrade: Upgrade) = levels[upgrade.ordinal]

    fun count(helper: Helper) = helpers[helper.ordinal]

    fun count(boost: Boost) = boosts[boost.ordinal]

    fun eaten(kind: CookieKind) = eatenKinds[kind.ordinal]

    /** What the player has of [kind] to spend; for plain cookies that is the bakery cookies. */
    fun stock(kind: CookieKind): Long = if (kind == CookieKind.NORMAL) floor(cookies).toLong() else wallet[kind.ordinal]

    fun price(helper: Helper) = (helper.basePrice * PRICE_GROWTH.pow(count(helper))).roundToLong()

    /** The price of the next level, in [Upgrade.currency]. */
    fun price(upgrade: Upgrade) = (upgrade.basePrice * upgrade.growth.pow(level(upgrade))).roundToLong()

    fun maxed(upgrade: Upgrade) = level(upgrade) >= upgrade.maxLevel

    /** Sends what the helpers baked since the last call to the floor; after a long break, also tells the player. */
    fun tick() {
        val now = clock()
        val away = now - lastTick
        lastTick = now
        val gained = perSecond * away.coerceIn(0L, MAX_OFFLINE_MS) / 1000.0
        floor.pending += gained
        if (away >= OFFLINE_MESSAGE_MS && gained >= 1.0) offlineGain += gained.toLong()
    }

    /** Catches up on what was baked while the app was closed. */
    fun resume() {
        tick()
        save()
    }

    /** Throws one tap's worth of cookies out of the factory and returns how many. */
    fun tap(): Long {
        val value = tapValue
        floor.throwNow(value)
        taps++
        return value
    }

    /** The cookie monster ate [value] bakery cookies; the goals make them worth more. */
    fun eat(value: Long) {
        val gain = value * goalBonus
        cookies += gain
        totalEaten += gain
    }

    /** A monster ate one cookie of [kind], whatever it does. */
    fun ate(kind: CookieKind) {
        eatenKinds[kind.ordinal]++
    }

    /** The cookie monster ate a special cookie of [kind]: it goes into the stock for upgrades. */
    fun collect(kind: CookieKind) {
        wallet[kind.ordinal]++
    }

    /** The golden cookie: a while of baking at once, or a small gift when nothing bakes yet. */
    fun collectGolden(): Long {
        val bonus = max(GOLDEN_MINIMUM, (perSecond * treasureAt(level(Upgrade.TREASURE))).roundToLong())
        cookies += bonus
        totalEaten += bonus
        collect(CookieKind.GOLDEN)
        save()
        return bonus
    }

    fun buy(helper: Helper): Boolean {
        tick()
        val price = price(helper)
        if (cookies < price) return false
        cookies -= price
        helpers[helper.ordinal]++
        save()
        return true
    }

    fun buy(boost: Boost): Boolean {
        if (cookies < boost.price) return false
        cookies -= boost.price
        boosts[boost.ordinal]++
        save()
        return true
    }

    /** Buys the next level of [upgrade], paying in its own kind of cookie. */
    fun buy(upgrade: Upgrade): Boolean {
        if (maxed(upgrade) || !spend(upgrade.currency, price(upgrade))) return false
        levels[upgrade.ordinal]++
        syncFloor()
        save()
        return true
    }

    /** Pays [amount] cookies of [kind]; false, and nothing paid, when there are not enough. */
    fun spend(kind: CookieKind, amount: Long): Boolean {
        if (stock(kind) < amount) return false
        if (kind == CookieKind.NORMAL) cookies -= amount else wallet[kind.ordinal] -= amount
        save()
        return true
    }

    /** Hands out [amount] cookies of [kind], for example as loot. */
    fun gain(kind: CookieKind, amount: Long) {
        if (kind == CookieKind.NORMAL) cookies += amount else wallet[kind.ordinal] += amount
        save()
    }

    /** Takes one [boost] along on a run; false when there is none left. */
    fun use(boost: Boost): Boolean {
        if (boosts[boost.ordinal] == 0) return false
        boosts[boost.ordinal]--
        save()
        return true
    }

    fun save() = prefs.edit {
        putLong(KEY_COOKIES, cookies.toRawBits())
        putLong(KEY_FLOOR, floor.total.toRawBits())
        putLong(KEY_LAST_TICK, lastTick)
        for (helper in Helper.entries) putInt(KEY_HELPER_PREFIX + helper.name, count(helper))
        for (boost in Boost.entries) putInt(KEY_BOOST_PREFIX + boost.name, count(boost))
        for (upgrade in Upgrade.entries) putInt(KEY_LEVEL_PREFIX + upgrade.name, level(upgrade))
        for (kind in CookieKind.entries) putLong(KEY_WALLET_PREFIX + kind.name, wallet[kind.ordinal])
        putLong(KEY_TOTAL_EATEN, totalEaten.toRawBits())
        putLong(KEY_TAPS, taps)
        for (kind in CookieKind.entries) putLong(KEY_EATEN_PREFIX + kind.name, eatenKinds[kind.ordinal])
    }

    /** The factory upgrades change what comes out of it. */
    private fun syncFloor() {
        floor.specialChance = specialAt(level(Upgrade.RECIPE))
        floor.burstPieces = burstAt(level(Upgrade.BURST))
    }
}

/** A multiplier the way a kid reads it: "2×", "1,5×". */
private fun times(factor: Double): String =
    String.format(Locale.forLanguageTag("nl"), "%.2f", factor).trimEnd('0').trimEnd(',') + "×"

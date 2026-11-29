package net.broodjeaap.momrun.game

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToLong

private const val KEY_COOKIES = "bakery_cookies"
private const val KEY_LAST_TICK = "bakery_last_tick"
private const val KEY_HELPER_PREFIX = "helper_"
private const val KEY_BOOST_PREFIX = "boost_"
private const val KEY_UPGRADES = "upgrades"
private const val PRICE_GROWTH = 1.15
/** Oma bakes for at most this long while the app is closed. */
private const val MAX_OFFLINE_MS = 8L * 60 * 60 * 1000
/** Shorter breaks than this are not worth a "while you were away" message. */
private const val OFFLINE_MESSAGE_MS = 60_000L
private const val GOLDEN_SECONDS = 30.0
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

/** One-time improvements for the bakery; [helper] upgrades bake twice as fast for that helper. */
enum class Upgrade(val label: String, val icon: String, val price: Long, val description: String, val helper: Helper? = null) {
    STRONG_FINGER("Sterke vinger", "👆", 50, "Elke tik geeft 2× zoveel koekjes"),
    MILK("Melk voor opa", "🥛", 200, "Opa's bakken 2× zo snel", Helper.OPA),
    HOT_OVEN("Hetere oven", "🌡️", 1000, "Ovens bakken 2× zo snel", Helper.OVEN),
    GOLDEN_PIN("Gouden deegroller", "🏆", 2000, "Elke tik geeft nog eens 2× zoveel"),
    LUCKY("Gelukskoekje", "🍀", 2500, "Het gouden koekje komt 2× zo vaak"),
    CHEF_HAT("Koksmuts", "🎩", 5000, "Bakkers bakken 2× zo snel", Helper.BAKER),
    TURBO("Turbofabriek", "⚙️", 15_000, "Fabrieken bakken 2× zo snel", Helper.FACTORY),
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
 * Oma's bakery, the cookie clicker: tap the big cookie, buy helpers that bake on their own (also
 * while the app is closed), and spend the bakery cookies on helpers and power-ups for running.
 * Kept in [prefs]; main thread only.
 */
class Bakery(private val prefs: SharedPreferences, private val clock: () -> Long = System::currentTimeMillis) {
    var cookies by mutableDoubleStateOf(Double.fromBits(prefs.getLong(KEY_COOKIES, 0.0.toRawBits())))
        private set
    private val helpers = mutableStateListOf<Int>().apply {
        for (helper in Helper.entries) add(prefs.getInt(KEY_HELPER_PREFIX + helper.name, 0))
    }
    private val boosts = mutableStateListOf<Int>().apply {
        for (boost in Boost.entries) add(prefs.getInt(KEY_BOOST_PREFIX + boost.name, 0))
    }
    private var lastTick = prefs.getLong(KEY_LAST_TICK, clock())
    private var upgrades by mutableStateOf(
        prefs.getStringSet(KEY_UPGRADES, emptySet()).orEmpty()
            .mapNotNull { name -> Upgrade.entries.firstOrNull { it.name == name } }
            .toSet(),
    )

    /** Cookies baked while the app was closed, to tell the player about; 0 when there is nothing to tell. */
    var offlineGain by mutableLongStateOf(0L)

    val perSecond get() = Helper.entries.sumOf { count(it) * rate(it) }

    /** What one [helper] bakes per second, upgrades included. */
    fun rate(helper: Helper) = Upgrade.entries.fold(helper.perSecond) { rate, upgrade ->
        if (upgrade.helper == helper && upgrade in upgrades) rate * 2 else rate
    }

    /** Cookies per tap on the big cookie. */
    val tapValue get() = (if (has(Upgrade.STRONG_FINGER)) 2L else 1L) * (if (has(Upgrade.GOLDEN_PIN)) 2L else 1L)

    /** How much sooner the golden cookie shows up. */
    val goldenFrequency get() = if (has(Upgrade.LUCKY)) 2 else 1

    fun has(upgrade: Upgrade) = upgrade in upgrades

    fun count(helper: Helper) = helpers[helper.ordinal]

    fun count(boost: Boost) = boosts[boost.ordinal]

    fun price(helper: Helper) = (helper.basePrice * PRICE_GROWTH.pow(count(helper))).roundToLong()

    /** Adds what the helpers baked since the last call; after a long break, also tells the player. */
    fun tick() {
        val now = clock()
        val away = now - lastTick
        lastTick = now
        val gained = perSecond * away.coerceIn(0L, MAX_OFFLINE_MS) / 1000.0
        cookies += gained
        if (away >= OFFLINE_MESSAGE_MS && gained >= 1.0) offlineGain += gained.toLong()
    }

    /** Catches up on what was baked while the app was closed. */
    fun resume() {
        tick()
        save()
    }

    /** Bakes one tap's worth of cookies and returns how many. */
    fun tap(): Long {
        val value = tapValue
        cookies += value
        save()
        return value
    }

    /** The golden cookie: half a minute of baking, or a small gift when nothing bakes yet. */
    fun collectGolden(): Long {
        val bonus = max(GOLDEN_MINIMUM, (perSecond * GOLDEN_SECONDS).roundToLong())
        cookies += bonus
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

    fun buy(upgrade: Upgrade): Boolean {
        if (has(upgrade) || cookies < upgrade.price) return false
        tick()
        cookies -= upgrade.price
        upgrades = upgrades + upgrade
        save()
        return true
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
        putLong(KEY_LAST_TICK, lastTick)
        for (helper in Helper.entries) putInt(KEY_HELPER_PREFIX + helper.name, count(helper))
        for (boost in Boost.entries) putInt(KEY_BOOST_PREFIX + boost.name, count(boost))
        putStringSet(KEY_UPGRADES, upgrades.mapTo(HashSet()) { it.name })
    }
}

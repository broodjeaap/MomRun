package net.broodjeaap.momrun.game

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import net.broodjeaap.momrun.heroes.Building
import net.broodjeaap.momrun.heroes.MAX_UPGRADE
import net.broodjeaap.momrun.heroes.HeroesStore
import net.broodjeaap.momrun.heroes.ThingKind
import java.util.Locale
import kotlin.math.max

private const val KEY_DONE = "goals_done"
/** Counters the game itself does not keep, like jumps and seconds run, are kept under this prefix. */
private const val KEY_STAT_PREFIX = "goals_"
/** Every goal reached makes each eaten bakery cookie worth this many percent more. */
const val GOAL_BONUS_PERCENT = 0.1

/** A percentage the way a kid reads it, with two decimals: "0,01", "1,94". */
fun formatPercent(percent: Double): String = String.format(Locale.forLanguageTag("nl"), "%.2f", percent)

private val BACKGROUND = Color(0xFF3E2723)
private val GOLD = Color(0xFFFFD54F)
private val DONE_GREEN = Color(0xFF81C784)

/** One goal: reached once [progress] gets to [target]; once reached, it stays reached. */
class Goal(val id: String, val icon: String, val text: String, val target: Long, val progress: () -> Long)

/**
 * Lots of small goals all over the game, from the first cookie to beating Oma de Grote. Each one
 * reached gives [GOAL_BONUS_PERCENT] extra on every bakery cookie eaten. Main thread only.
 */
class Goals(
    private val prefs: SharedPreferences,
    private val bakery: Bakery,
    private val wardrobe: Wardrobe,
    heroes: HeroesStore,
) {
    private val reached = HashSet(prefs.getStringSet(KEY_DONE, null).orEmpty())
    var count by mutableIntStateOf(0)
        private set
    /** The text of the goal just reached, for a short message; null when there is nothing to tell. */
    var news by mutableStateOf<String?>(null)
    private var record = 0L
    private val stats = HashMap<String, Long>()

    val all: List<Goal> = buildList {
        fun tiers(id: String, icon: String, targets: List<Long>, text: (Long) -> String, progress: () -> Long) {
            for (target in targets) add(Goal("$id:$target", icon, text(target), target, progress))
        }

        // The bakery.
        add(Goal("first", "🍪", "Je eerste koekje!", 1) { bakery.totalEaten.toLong() })
        tiers("earned", "🍪", listOf(10, 100, 1_000, 10_000, 100_000, 1_000_000, 10_000_000, 100_000_000, 1_000_000_000),
            { "Verdien ${formatCount(it)} bakkerij-koekjes" }) { bakery.totalEaten.toLong() }
        tiers("stock", "🏦", listOf(100, 1_000, 10_000, 100_000, 1_000_000),
            { "Heb ${formatCount(it)} bakkerij-koekjes tegelijk" }) { bakery.cookies.toLong() }
        tiers("taps", "👆", listOf(1, 10, 100, 500, 1_000, 5_000, 10_000),
            { if (it == 1L) "Tik op de fabriek" else "Tik ${formatCount(it)} keer op de fabriek" }) { bakery.taps }
        tiers("rate", "⏱️", listOf(1, 10, 100, 1_000, 10_000, 100_000),
            { "Oma bakt ${formatCount(it)} koekjes per seconde" }) { bakery.perSecond.toLong() }
        tiers("helpers", "👵", listOf(10, 50, 100, 250, 500),
            { "Heb $it hulpjes" }) { Helper.entries.sumOf(bakery::count).toLong() }
        add(Goal("everyHelper", "🎪", "Koop van elk hulpje er één", Helper.entries.size.toLong()) {
            Helper.entries.count { bakery.count(it) > 0 }.toLong()
        })
        for (helper in Helper.entries) {
            tiers("helper_${helper.name}", helper.icon, listOf(1, 10, 25, 50, 100),
                { "Koop ${it}× ${helper.label}" }) { bakery.count(helper).toLong() }
        }
        for (upgrade in Upgrade.entries) {
            val half = upgrade.maxLevel / 2
            tiers("upgrade_${upgrade.name}", upgrade.icon, listOf(1L, half.toLong(), upgrade.maxLevel.toLong()).distinct(), {
                if (it == upgrade.maxLevel.toLong()) "${upgrade.label}: helemaal vol" else "${upgrade.label}: niveau $it"
            }) { bakery.level(upgrade).toLong() }
        }
        add(Goal("everyUpgrade", "🏅", "Zet alle upgrades helemaal vol", Upgrade.entries.size.toLong()) {
            Upgrade.entries.count(bakery::maxed).toLong()
        })
        for (kind in CookieKind.entries) {
            val plural = if (kind == CookieKind.NORMAL) "gewone koekjes" else kind.plural
            tiers("ate_${kind.name}", KIND_ICONS.getValue(kind), listOf(1, 10, 100, 1_000, 10_000), {
                if (it == 1L) "Eet je eerste ${kind.label.lowercase()}" else "Eet ${formatCount(it)} $plural"
            }) { bakery.eaten(kind) }
        }
        for (kind in listOf(CookieKind.CHOCO, CookieKind.BROCCOLI, CookieKind.BURST, CookieKind.SPICY, CookieKind.RAINBOW, CookieKind.GOLDEN)) {
            tiers("save_${kind.name}", KIND_ICONS.getValue(kind), listOf(10, 50, 250),
                { "Spaar $it ${kind.plural}" }) { bakery.stock(kind) }
        }

        // Running.
        tiers("runs", "👟", listOf(1, 5, 10, 25, 50, 100, 250, 500, 1_000),
            { if (it == 1L) "Ren je eerste rondje" else "Ren ${formatCount(it)} rondjes" }) { stat("runs") }
        tiers("seconds", "⏱️", listOf(10, 30, 60, 100, 180, 300, 600),
            { "Ren $it seconden in één rondje" }) { stat("best_seconds") }
        tiers("clean", "😇", listOf(10, 30, 60, 100, 180),
            { "Ren $it seconden zonder te botsen" }) { stat("best_clean") }
        tiers("totalSeconds", "⌛", listOf(5L, 15, 30, 60, 120, 300).map { it * 60 },
            { "Ren in totaal ${it / 60} minuten" }) { stat("total_seconds") }
        tiers("meters", "📏", listOf(100, 250, 500, 1_000, 2_500, 5_000),
            { "Ren ${formatCount(it)} meter in één rondje" }) { stat("best_meters") }
        tiers("totalMeters", "🛣️", listOf(1L, 5, 10, 25, 50, 100).map { it * 1_000 },
            { "Ren in totaal ${it / 1_000} kilometer" }) { stat("total_meters") }
        tiers("record", "🏃", listOf(1, 10, 25, 50, 100, 200, 500),
            { if (it == 1L) "Pak een koekje tijdens het rennen" else "Pak $it koekjes in één rondje" }) { record }
        tiers("runCookies", "🍪", listOf(10, 100, 500, 1_000, 5_000, 10_000, 50_000),
            { "Pak in totaal ${formatCount(it)} koekjes met rennen" }) { stat("run_cookies") }
        tiers("jumps", "🦘", listOf(1, 50, 250, 1_000, 5_000),
            { if (it == 1L) "Spring voor het eerst" else "Spring ${formatCount(it)} keer" }) { stat("jumps") }
        tiers("runJumps", "🐸", listOf(25, 50, 100),
            { "Spring $it keer in één rondje" }) { stat("best_jumps") }
        tiers("rolls", "🤸", listOf(1, 50, 250, 1_000, 5_000),
            { if (it == 1L) "Duik voor het eerst" else "Duik ${formatCount(it)} keer" }) { stat("rolls") }
        tiers("runRolls", "🐍", listOf(25, 50),
            { "Duik $it keer in één rondje" }) { stat("best_rolls") }
        tiers("lanes", "↔️", listOf(1, 100, 500, 2_500, 10_000),
            { if (it == 1L) "Wissel van baan" else "Wissel ${formatCount(it)} keer van baan" }) { stat("lanes") }
        tiers("crashes", "💫", listOf(1, 10, 50, 100),
            { if (it == 1L) "Bots ergens tegenaan. Au!" else "Bots $it keer ergens tegenaan" }) { stat("crashes") }
        tiers("shields", "🛡️", listOf(1, 5, 25),
            { if (it == 1L) "Je schild redt je" else "Je schild redt je $it keer" }) { stat("shields") }
        tiers("boosts", "🧲", listOf(1, 10, 50, 100),
            { if (it == 1L) "Neem een power-up mee" else "Neem $it power-ups mee" }) { stat("boosts") }
        tiers("bank", "🐷", listOf(50, 100, 250, 500),
            { "Spaar $it renkoekjes" }) { wardrobe.bank.toLong() }
        val forSale = Item.entries.filter { it.price > 0 }
        tiers("clothes", "👕", listOf(1L, 3L, 5L, 10L, forSale.size.toLong()), {
            when (it) {
                1L -> "Koop je eerste kleren"
                forSale.size.toLong() -> "Koop alle kleren"
                else -> "Koop $it kledingstukken"
            }
        }) { forSale.count(wardrobe::owns).toLong() }
        add(Goal("goldShirt", "✨", "Koop het gouden shirt", 1) { if (wardrobe.owns(Item.SHIRT_GOLD)) 1 else 0 })
        add(Goal("crown", "👑", "Koop de kroon", 1) { if (wardrobe.owns(Item.HAT_CROWN)) 1 else 0 })
        add(Goal("ranCrown", "🤴", "Ren met de kroon op", 1) { stat("ran_crown") })
        add(Goal("ranGold", "🌟", "Ren met de kroon en het gouden shirt", 1) { stat("ran_gold") })

        // The heroes.
        fun cleared(vararg kinds: ThingKind): Long = heroes.campaign.run {
            map.things.count { it.kind in kinds && it.id in cleared }.toLong()
        }
        tiers("heroLevel", "⭐", listOf(2, 3, 5, 8, 10), { "Held niveau $it" }) { heroes.campaign.heroLevel.toLong() }
        tiers("day", "☀️", listOf(2, 7, 14, 28), { "Haal dag $it" }) { heroes.campaign.day.toLong() }
        tiers("army", "🪖", listOf(30, 50, 100, 250, 500),
            { "Heb een leger van $it soldaten" }) { heroes.campaign.army.sumOf { it.count }.toLong() }
        tiers("buildings", "🏗️", listOf(2L, 3L, Building.entries.size.toLong()), {
            if (it == Building.entries.size.toLong()) "Bouw alle gebouwen" else "Bouw $it gebouwen"
        }) { heroes.campaign.built.size.toLong() }
        val allUpgrades = Building.entries.size.toLong() * MAX_UPGRADE
        tiers("upgrades", "⬆️", listOf(1L, 5L, 10L, 25L, 50L, allUpgrades), {
            when (it) {
                1L -> "Upgrade een gebouw"
                allUpgrades -> "Upgrade alle gebouwen helemaal"
                else -> "Upgrade $it keer een gebouw"
            }
        }) { heroes.campaign.upgrades.sum().toLong() }
        tiers("mines", "🏠", listOf(1, 3, 5),
            { if (it == 1L) "Verover een bakkerijtje" else "Verover $it bakkerijtjes" }) { heroes.campaign.owned.size.toLong() }
        tiers("treasure", "🎁", listOf(1, 5, 10, 20),
            { if (it == 1L) "Vind een schat" else "Vind $it schatten" }) { cleared(ThingKind.TREASURE, ThingKind.CHEST) }
        tiers("enemies", "⚔️", listOf(1, 3, 5, 8),
            { if (it == 1L) "Versla een leger van oma" else "Versla $it legers van oma" }) { cleared(ThingKind.ENEMY) }
        add(Goal("oma", "👵", "Versla Oma de Grote!", 1) { if (heroes.campaign.won) 1 else 0 })
        tiers("map", "🗺️", listOf(2, 3, 5, 10), { "Haal kaart $it" }) { heroes.campaign.level.toLong() }
    }

    /** Goals not reached yet, the only ones worth checking. */
    private val open = all.filterTo(ArrayList()) { it.id !in reached }

    init {
        update()
    }

    fun done(goal: Goal) = goal.id in reached

    /** Marks every goal that got reached since the last call; [record] is the best run so far. */
    fun check(record: Int) {
        this.record = record.toLong()
        var last: Goal? = null
        var fresh = 0
        open.removeAll { goal ->
            (goal.progress() >= goal.target).also {
                if (it) {
                    reached += goal.id
                    last = goal
                    fresh++
                }
            }
        }
        if (fresh == 0) return
        news = if (fresh == 1) last!!.let { "${it.icon} ${it.text}" } else "🏆 $fresh opdrachten gehaald!"
        update()
        prefs.edit { putStringSet(KEY_DONE, HashSet(reached)) }
    }

    /** A run just ended; [hud] holds what happened in it. */
    fun ranRun(hud: Hud) {
        bump("runs", 1)
        bump("run_cookies", hud.cookies.toLong())
        bump("total_seconds", hud.runSeconds.toLong())
        bump("total_meters", hud.meters.toLong())
        bump("jumps", hud.jumps.toLong())
        bump("rolls", hud.rolls.toLong())
        bump("lanes", hud.laneSwitches.toLong())
        bump("crashes", hud.crashes.toLong())
        bump("shields", hud.shieldSaves.toLong())
        best("best_seconds", hud.runSeconds.toLong())
        best("best_clean", hud.cleanSeconds.toLong())
        best("best_meters", hud.meters.toLong())
        best("best_jumps", hud.jumps.toLong())
        best("best_rolls", hud.rolls.toLong())
        val outfit = wardrobe.outfit
        if (outfit.hat == Item.HAT_CROWN) {
            best("ran_crown", 1)
            if (outfit.shirt == Item.SHIRT_GOLD) best("ran_gold", 1)
        }
        saveStats()
    }

    /** [taken] power-ups went along on a run. */
    fun tookBoosts(taken: Int) {
        if (taken == 0) return
        bump("boosts", taken.toLong())
        saveStats()
    }

    private fun stat(key: String): Long = stats.getOrPut(key) { prefs.getLong(KEY_STAT_PREFIX + key, 0L) }

    private fun bump(key: String, amount: Long) {
        stats[key] = stat(key) + amount
    }

    private fun best(key: String, value: Long) {
        stats[key] = max(stat(key), value)
    }

    private fun saveStats() = prefs.edit { for ((key, value) in stats) putLong(KEY_STAT_PREFIX + key, value) }

    private fun update() {
        count = all.count { it.id in reached }
        bakery.goalBonus = 1.0 + count * GOAL_BONUS_PERCENT / 100.0
    }
}

private val KIND_ICONS = mapOf(
    CookieKind.NORMAL to "🍪",
    CookieKind.CHOCO to "🍫",
    CookieKind.BROCCOLI to "🥦",
    CookieKind.BURST to "💥",
    CookieKind.SPICY to "🌶️",
    CookieKind.RAINBOW to "🌈",
    CookieKind.RUN to "🏃",
    CookieKind.GOLDEN to "🌟",
)

/** Every goal, the ones still to do first. */
@Composable
fun GoalsScreen(goals: Goals, onBack: () -> Unit) {
    val count = goals.count
    val list = remember(count) { goals.all.sortedBy(goals::done) }
    val title = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
    LazyColumn(
        Modifier
            .fillMaxSize()
            .background(BACKGROUND)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth()) {
                    Text(
                        "← Terug",
                        style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White),
                        modifier = Modifier
                            .background(Color.White.copy(alpha = 0.15f), RoundedCornerShape(16.dp))
                            .clickable(onClick = onBack)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
                Text("🏆 Opdrachten", style = TextStyle(fontSize = 36.sp, fontWeight = FontWeight.Bold, color = GOLD))
                Text("$count van ${goals.all.size} gehaald", style = title)
                Text(
                    "Elke opdracht: +${formatPercent(GOAL_BONUS_PERCENT)}% op elk bakkerij-koekje. Nu: +${formatPercent(count * GOAL_BONUS_PERCENT)}%",
                    style = TextStyle(fontSize = 14.sp, color = Color.White.copy(alpha = 0.8f)),
                )
                Spacer(Modifier.height(4.dp))
            }
        }
        items(list, key = { it.id }) { goal ->
            val done = goals.done(goal)
            val progress = goal.progress().coerceAtMost(goal.target)
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Color.White.copy(alpha = if (done) 0.06f else 0.12f), RoundedCornerShape(14.dp))
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(goal.icon, fontSize = 30.sp)
                Column(Modifier.weight(1f)) {
                    Text(goal.text, style = title.copy(color = if (done) DONE_GREEN else Color.White))
                    if (!done) {
                        Text(
                            "${formatCount(progress)} / ${formatCount(goal.target)}",
                            style = TextStyle(fontSize = 13.sp, color = Color.White.copy(alpha = 0.7f)),
                        )
                        LinearProgressIndicator(
                            progress = { progress.toFloat() / goal.target },
                            color = GOLD,
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        )
                    }
                }
                if (done) Text("✔", style = title.copy(color = DONE_GREEN, fontSize = 24.sp))
            }
        }
    }
}

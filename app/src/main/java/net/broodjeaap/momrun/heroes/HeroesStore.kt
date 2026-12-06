package net.broodjeaap.momrun.heroes

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random

private const val KEY_CAMPAIGN = "heroes_campaign"

/**
 * Keeps the Koekjeshelden game in [prefs]. The map is rebuilt from its seed; only what changed
 * on it is saved. Main thread only.
 */
class HeroesStore(private val prefs: SharedPreferences) {
    var campaign by mutableStateOf(load() ?: freshCampaign())
        private set

    /** After beating oma: on to the next, harder map. */
    fun nextMap() {
        campaign = campaign.next()
        save()
    }

    fun save() = prefs.edit { putString(KEY_CAMPAIGN, campaign.toJson().toString()) }

    private fun load(): Campaign? {
        val text = prefs.getString(KEY_CAMPAIGN, null) ?: return null
        return runCatching { campaignFrom(JSONObject(text)) }.getOrNull()
    }

    private fun freshCampaign() = Campaign(Random.nextLong(), level = 1).apply { startFresh() }
}

private fun Campaign.toJson() = JSONObject().apply {
    put("seed", seed)
    put("level", level)
    put("heroX", hero.x)
    put("heroY", hero.y)
    put("moves", moves)
    put("day", day)
    put("heroLevel", heroLevel)
    put("xp", xp)
    put("army", army.toJson())
    put("garrison", garrison.toJson())
    put("built", JSONArray(built.map { it.name }))
    put("available", JSONArray(available.toList()))
    put("cleared", JSONArray(cleared.toList()))
    put("owned", JSONArray(owned.toList()))
    put("won", won)
    put("upgrades", JSONArray(upgrades.toList()))
    put("builtToday", builtToday)
}

private fun List<Stack>.toJson() = JSONArray(map { JSONObject().put("type", it.type.name).put("count", it.count) })

private fun campaignFrom(json: JSONObject) = Campaign(json.getLong("seed"), json.getInt("level")).apply {
    hero = Point(json.getInt("heroX"), json.getInt("heroY"))
    moves = json.getInt("moves")
    day = json.getInt("day")
    heroLevel = json.getInt("heroLevel")
    xp = json.getLong("xp")
    army.addAll(stacksFrom(json.getJSONArray("army")))
    garrison.addAll(stacksFrom(json.getJSONArray("garrison")))
    val builtNames = json.getJSONArray("built")
    for (i in 0 until builtNames.length()) built += Building.valueOf(builtNames.getString(i))
    val counts = json.getJSONArray("available")
    for (i in 0 until minOf(counts.length(), available.size)) available[i] = counts.getInt(i)
    val clearedIds = json.getJSONArray("cleared")
    for (i in 0 until clearedIds.length()) cleared += clearedIds.getInt(i)
    val ownedIds = json.getJSONArray("owned")
    for (i in 0 until ownedIds.length()) owned += ownedIds.getInt(i)
    won = json.getBoolean("won")
    // Saves from before upgrades existed have neither.
    json.optJSONArray("upgrades")?.let { for (i in 0 until minOf(it.length(), upgrades.size)) upgrades[i] = it.getInt(i) }
    builtToday = json.optBoolean("builtToday")
}

private fun stacksFrom(array: JSONArray) = (0 until array.length()).map {
    val stack = array.getJSONObject(it)
    Stack(UnitType.valueOf(stack.getString("type")), stack.getInt("count"))
}

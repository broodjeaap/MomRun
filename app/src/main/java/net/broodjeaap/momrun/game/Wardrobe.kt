package net.broodjeaap.momrun.game

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

private const val KEY_BANK = "bank"
private const val KEY_OWNED = "owned"
private const val KEY_WEAR_PREFIX = "wear_"

enum class Category(val label: String) {
    SHIRT("Shirts"),
    PANTS("Broeken"),
    HAT("Hoeden"),
    GLASSES("Brillen"),
}

/** Clothes for sale in the shop; items that cost nothing are owned from the start. */
enum class Item(val category: Category, val label: String, val price: Int, val color: Int, val icon: String? = null) {
    SHIRT_RED(Category.SHIRT, "Rood", 0, 0xE53935),
    SHIRT_BLUE(Category.SHIRT, "Blauw", 10, 0x1E88E5),
    SHIRT_GREEN(Category.SHIRT, "Groen", 15, 0x43A047),
    SHIRT_PINK(Category.SHIRT, "Roze", 20, 0xEC407A),
    SHIRT_GOLD(Category.SHIRT, "Goud", 100, 0xFFC107),
    PANTS_JEANS(Category.PANTS, "Spijkerbroek", 0, 0x3A5BA0),
    PANTS_BLACK(Category.PANTS, "Zwart", 10, 0x37474F),
    PANTS_ORANGE(Category.PANTS, "Oranje", 15, 0xFB8C00),
    PANTS_PURPLE(Category.PANTS, "Paars", 20, 0x8E24AA),
    HAT_NONE(Category.HAT, "Geen", 0, 0xBDBDBD, "✖"),
    HAT_CAP(Category.HAT, "Pet", 20, 0x1E88E5, "🧢"),
    HAT_PARTY(Category.HAT, "Feestmuts", 30, 0xAB47BC, "🥳"),
    HAT_COWBOY(Category.HAT, "Cowboyhoed", 50, 0x8D6E63, "🤠"),
    HAT_CROWN(Category.HAT, "Kroon", 100, 0xFFD54F, "👑"),
    GLASSES_NONE(Category.GLASSES, "Geen", 0, 0xBDBDBD, "✖"),
    GLASSES_SUN(Category.GLASSES, "Zonnebril", 25, 0x212121, "😎"),
    GLASSES_PARTY(Category.GLASSES, "Feestbril", 40, 0xFF4081, "🤓"),
}

/** What the kid is wearing. */
data class Outfit(
    val shirt: Item = Item.SHIRT_RED,
    val pants: Item = Item.PANTS_JEANS,
    val hat: Item = Item.HAT_NONE,
    val glasses: Item = Item.GLASSES_NONE,
) {
    operator fun get(category: Category) = when (category) {
        Category.SHIRT -> shirt
        Category.PANTS -> pants
        Category.HAT -> hat
        Category.GLASSES -> glasses
    }

    fun with(item: Item) = when (item.category) {
        Category.SHIRT -> copy(shirt = item)
        Category.PANTS -> copy(pants = item)
        Category.HAT -> copy(hat = item)
        Category.GLASSES -> copy(glasses = item)
    }
}

/**
 * The cookies saved up over all runs, the clothes bought with them and the outfit being worn,
 * kept in [prefs]. Changed on the main thread; [outfit] is also read by the GL thread.
 */
class Wardrobe(private val prefs: SharedPreferences) {
    var bank by mutableIntStateOf(prefs.getInt(KEY_BANK, 0))
        private set
    private var owned by mutableStateOf(
        prefs.getStringSet(KEY_OWNED, emptySet()).orEmpty().mapNotNull(::itemNamed).toSet(),
    )
    var outfit by mutableStateOf(
        Category.entries.fold(Outfit()) { outfit, category ->
            val item = itemNamed(prefs.getString(KEY_WEAR_PREFIX + category.name, null))
            if (item != null && item.category == category && owns(item)) outfit.with(item) else outfit
        },
    )
        private set

    fun owns(item: Item) = item.price == 0 || item in owned

    fun addCookies(count: Int) {
        if (count <= 0) return
        bank += count
        save()
    }

    /** Puts [item] on, buying it first if needed; false when there are not enough cookies. */
    fun choose(item: Item): Boolean {
        if (!owns(item)) {
            if (bank < item.price) return false
            bank -= item.price
            owned = owned + item
        }
        outfit = outfit.with(item)
        save()
        return true
    }

    private fun save() = prefs.edit {
        putInt(KEY_BANK, bank)
        putStringSet(KEY_OWNED, owned.mapTo(HashSet()) { it.name })
        for (category in Category.entries) putString(KEY_WEAR_PREFIX + category.name, outfit[category].name)
    }
}

private fun itemNamed(name: String?) = Item.entries.firstOrNull { it.name == name }

package net.broodjeaap.momrun.heroes

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import net.broodjeaap.momrun.game.Bakery
import net.broodjeaap.momrun.game.CookieKind
import net.broodjeaap.momrun.game.CurrencyIcon
import kotlin.math.min

private val BACKGROUND = Color(0xFF2E3B2C)
private val PANEL = Color(0xFF3E5139)
private val CASTLE_STONE = Color(0xFF5D4E3C)
private val TEXT = Color(0xFFFFF8E1)
private val GOLD = Color(0xFFFFD54F)
private val GRASS = Color(0xFF7CB342)
private val GRASS_LIGHT = Color(0xFF8BC34A)
private val WATER = Color(0xFF4FC3F7)
private val WATER_WAVE = Color(0xFFB3E5FC)
private val TREE = Color(0xFF2E7D32)
private val TRUNK = Color(0xFF6D4C41)
private val MOUNTAIN = Color(0xFF8D8D8D)
private val SNOW = Color(0xFFF5F5F5)
private val PATH_NEAR = Color(0xFFFFFFFF)
private val PATH_FAR = Color(0xFFFF9800)
private val FLAG = Color(0xFF1E88E5)
private val ENEMY_MARK = Color(0xCCE53935)
private val FIELD_DARK = Color(0xFF9CCC65)
private val FIELD_LIGHT = Color(0xFFAED581)
private val REACH = Color(0xAAFFEE58)
private val PLAYER_TOKEN = Color(0xFF90CAF9)
private val OMA_TOKEN = Color(0xFFF8BBD0)
private val ACTIVE_RING = Color(0xFFFFEB3B)
private val HIT_RING = Color(0xFFE53935)
private val BADGE_PLAYER = Color(0xFF1565C0)
private val BADGE_OMA = Color(0xFFC62828)
private const val STEP_MILLIS = 150L

/** A battle on its way, and what came out of it once it is over. */
private class Fight(val thing: Thing, val battle: Battle) {
    var settled by mutableStateOf(false)
    var reward: Reward? = null
}

/**
 * Koekjeshelden, after Heroes of Might and Magic: walk the hero over the map day by day, build
 * up the castle, buy an army with bakery cookies and beat oma's armies in turn-based battles.
 */
@Composable
fun HeroesScreen(store: HeroesStore, bakery: Bakery, onBack: () -> Unit) {
    val campaign = store.campaign
    var inTown by rememberSaveable { mutableStateOf(false) }
    var fight by remember { mutableStateOf<Fight?>(null) }
    DisposableEffect(store) { onDispose { store.save() } }

    Box(
        Modifier
            .fillMaxSize()
            .background(BACKGROUND)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        val current = fight
        when {
            current != null -> {
                // Pays out as soon as the battle is decided, so the result screen can show it.
                val decided = current.battle.version >= 0 && current.battle.winner != null
                LaunchedEffect(current, decided) {
                    if (!decided || current.settled) return@LaunchedEffect
                    current.reward = campaign.finishBattle(current.thing, current.battle)?.also {
                        bakery.gain(CookieKind.NORMAL, it.cookies)
                        bakery.gain(it.special, it.specialAmount)
                    }
                    store.save()
                    current.settled = true
                }
                BattleScreen(current, onContinue = { fight = null })
            }
            inTown -> TownScreen(campaign, bakery, onLeave = {
                inTown = false
                store.save()
            })
            else -> MapScreen(
                campaign,
                bakery,
                onBack = onBack,
                onTown = { inTown = true },
                onFight = { thing -> fight = Fight(thing, campaign.startBattle(thing)) },
                onNextMap = store::nextMap,
            )
        }
    }
}

// region Map

@Composable
private fun MapScreen(
    campaign: Campaign,
    bakery: Bakery,
    onBack: () -> Unit,
    onTown: () -> Unit,
    onFight: (Thing) -> Unit,
    onNextMap: () -> Unit,
) {
    campaign.version
    var target by remember(campaign) { mutableStateOf<Point?>(null) }
    var walking by remember(campaign) { mutableStateOf<List<Point>?>(null) }
    var notice by remember(campaign) { mutableStateOf("Tik op de kaart om te kiezen waar je held heen gaat.") }
    val path = target?.let { campaign.path(it) }
    val measurer = rememberTextMeasurer(cacheSize = 32)

    LaunchedEffect(walking) {
        val steps = walking ?: return@LaunchedEffect
        for (step in steps) {
            if (campaign.moves <= 0) {
                notice = "Je held is moe. Tik op ☀️ Einde dag."
                break
            }
            val thing = campaign.thingAt(step)
            if (thing != null && (thing.kind == ThingKind.ENEMY || thing.kind == ThingKind.OMA_CASTLE)) {
                if (campaign.army.isEmpty()) {
                    notice = "Je hebt geen leger! Koop eerst soldaten in je kasteel."
                } else {
                    onFight(thing)
                }
                break
            }
            delay(STEP_MILLIS)
            when (val event = campaign.step(step)) {
                is MapEvent.Treasure -> {
                    bakery.gain(CookieKind.NORMAL, event.amount)
                    notice = "Een schat! +${event.amount} bakkerij-koekjes"
                }
                is MapEvent.Chest -> {
                    bakery.gain(event.kind, event.amount)
                    notice = "Een schatkist! +${event.amount} ${event.kind.plural}"
                }
                is MapEvent.Mine -> notice = "Bakkerijtje veroverd! Elke dag +${event.income} bakkerij-koekjes"
                is MapEvent.Home -> notice = "Thuis! ${event.joined} soldaten uit het kasteel gaan mee"
                null -> Unit
            }
        }
        target = null
        walking = null
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SmallButton("← Terug", onBack)
            Spacer(Modifier.weight(1f))
            Text("Dag ${campaign.day} · week ${campaign.week}", style = label(16.sp))
            Spacer(Modifier.width(12.dp))
            Text("👣 ${campaign.moves}", style = label(18.sp, GOLD))
        }
        Text("Koekjeshelden", style = label(30.sp, GOLD))
        Row(verticalAlignment = Alignment.CenterVertically) {
            CurrencyIcon(CookieKind.NORMAL, 22.dp)
            Spacer(Modifier.width(4.dp))
            Text("${bakery.stock(CookieKind.NORMAL)}", style = label(16.sp))
            Spacer(Modifier.width(16.dp))
            Text(
                "Held niveau ${campaign.heroLevel} (${campaign.xp}/${campaign.xpForNext})" +
                    if (campaign.bonus > 0) " · +${campaign.bonus} aanval/verdediging" else "",
                style = label(14.sp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Canvas(
            Modifier
                .fillMaxWidth()
                .aspectRatio(MAP_W.toFloat() / MAP_H)
                .pointerInput(campaign) {
                    detectTapGestures { offset ->
                        if (walking != null) return@detectTapGestures
                        val tile = size.width.toFloat() / MAP_W
                        val p = Point((offset.x / tile).toInt(), (offset.y / tile).toInt())
                        val way = campaign.path(p)
                        if (p == target && way != null) {
                            walking = way
                        } else {
                            target = p
                            notice = describe(campaign, p, way)
                        }
                    }
                },
        ) {
            drawMap(campaign, path, target, measurer)
        }
        Spacer(Modifier.height(8.dp))
        Text(notice, style = label(16.sp), modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BigButton("🏰 Kasteel", Modifier.weight(1f), onClick = onTown)
            BigButton("☀️ Einde dag", Modifier.weight(1f)) {
                val newWeek = campaign.day % DAYS_PER_WEEK == 0
                val income = campaign.endDay()
                if (income > 0) bakery.gain(CookieKind.NORMAL, income)
                notice = "Dag ${campaign.day}." +
                    (if (income > 0) " Je bakkerijtjes gaven +$income koekjes." else "") +
                    (if (newWeek) " Nieuwe week: nieuwe soldaten in je kasteel!" else "")
            }
        }
        Spacer(Modifier.height(8.dp))
        ArmyPanel("Leger van je held", campaign.army)
        if (campaign.garrison.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            ArmyPanel("Wacht in het kasteel", campaign.garrison)
        }
    }

    if (campaign.won) {
        Overlay {
            Text("🎉 Gewonnen! 🎉", style = label(36.sp, GOLD))
            Spacer(Modifier.height(12.dp))
            Text("Je hebt Oma's kasteel veroverd!", style = label(22.sp))
            Text("Oma de Grote geeft zich over en bakt voortaan koekjes voor jou.", style = label(16.sp))
            Spacer(Modifier.height(24.dp))
            BigButton("Volgende kaart (moeilijker!)", Modifier.fillMaxWidth(0.85f), onClick = onNextMap)
        }
    }
}

private fun describe(campaign: Campaign, p: Point, way: List<Point>?): String {
    if (!campaign.map.inside(p)) return ""
    val thing = campaign.thingAt(p)
    val there = when {
        p == campaign.hero -> return "Hier staat je held."
        p == campaign.map.castle -> "Je kasteel."
        thing == null -> "Daarheen lopen."
        thing.kind == ThingKind.TREASURE -> "Een hoop koekjes."
        thing.kind == ThingKind.CHEST -> "Een schatkist."
        thing.kind == ThingKind.MINE ->
            if (thing.id in campaign.owned) "Jouw bakkerijtje." else "Een bakkerijtje: elke dag +${thing.amount} koekjes als je het verovert."
        thing.kind == ThingKind.ENEMY -> "Oma's leger: ${thing.army.describe()}."
        else -> "Oma's kasteel met Oma de Grote: ${thing.army.describe()}."
    }
    if (way == null) return "$there Daar kun je niet komen."
    val fight = thing?.kind == ThingKind.ENEMY || thing?.kind == ThingKind.OMA_CASTLE
    val days = if (way.size > campaign.moves) " (${way.size} stappen, langer dan vandaag)" else " (${way.size} stappen)"
    return "$there Tik nog een keer om ${if (fight) "aan te vallen" else "te gaan"}$days."
}

private fun DrawScope.drawMap(campaign: Campaign, path: List<Point>?, target: Point?, measurer: TextMeasurer) {
    val tile = size.width / MAP_W
    for (y in 0 until MAP_H) for (x in 0 until MAP_W) {
        val topLeft = Offset(x * tile, y * tile)
        val center = topLeft + Offset(tile / 2f, tile / 2f)
        drawRect(if ((x + y) % 2 == 0) GRASS else GRASS_LIGHT, topLeft, Size(tile, tile))
        when (campaign.map.terrainAt(Point(x, y))) {
            Terrain.WATER -> {
                drawRect(WATER, topLeft, Size(tile, tile))
                drawLine(WATER_WAVE, center + Offset(-tile * 0.25f, 0f), center + Offset(tile * 0.25f, 0f), strokeWidth = tile * 0.06f)
            }
            Terrain.TREE -> {
                drawRect(TRUNK, center + Offset(-tile * 0.05f, tile * 0.1f), Size(tile * 0.1f, tile * 0.3f))
                drawCircle(TREE, tile * 0.3f, center - Offset(0f, tile * 0.08f))
            }
            Terrain.MOUNTAIN -> {
                val mountain = Path().apply {
                    moveTo(topLeft.x + tile * 0.08f, topLeft.y + tile * 0.9f)
                    lineTo(center.x, topLeft.y + tile * 0.12f)
                    lineTo(topLeft.x + tile * 0.92f, topLeft.y + tile * 0.9f)
                    close()
                }
                drawPath(mountain, MOUNTAIN)
                val snow = Path().apply {
                    moveTo(center.x - tile * 0.12f, topLeft.y + tile * 0.32f)
                    lineTo(center.x, topLeft.y + tile * 0.12f)
                    lineTo(center.x + tile * 0.12f, topLeft.y + tile * 0.32f)
                    close()
                }
                drawPath(snow, SNOW)
            }
            Terrain.GRASS -> Unit
        }
    }
    path?.forEachIndexed { i, p ->
        val center = Offset((p.x + 0.5f) * tile, (p.y + 0.5f) * tile)
        drawCircle(if (i < campaign.moves) PATH_NEAR else PATH_FAR, tile * 0.1f, center)
    }
    target?.let {
        if (campaign.map.inside(it)) {
            drawRect(GOLD, Offset(it.x * tile, it.y * tile), Size(tile, tile), style = Stroke(width = tile * 0.06f))
        }
    }
    emoji(measurer, "🏰", campaign.map.castle, tile, 0.8f)
    for (thing in campaign.map.things) {
        if (thing.id in campaign.cleared) continue
        when (thing.kind) {
            ThingKind.TREASURE -> emoji(measurer, "🍪", thing.at, tile, 0.6f)
            ThingKind.CHEST -> emoji(measurer, "🎁", thing.at, tile, 0.6f)
            ThingKind.MINE -> {
                emoji(measurer, "🏠", thing.at, tile, 0.65f)
                if (thing.id in campaign.owned) {
                    drawRect(FLAG, Offset((thing.at.x + 0.62f) * tile, (thing.at.y + 0.05f) * tile), Size(tile * 0.25f, tile * 0.16f))
                }
            }
            ThingKind.ENEMY -> {
                // A red ring says: this is one of oma's armies.
                val center = Offset((thing.at.x + 0.5f) * tile, (thing.at.y + 0.5f) * tile)
                drawCircle(ENEMY_MARK, tile * 0.44f, center, style = Stroke(width = tile * 0.07f))
                emoji(measurer, thing.army.maxBy { it.type.health }.type.icon, thing.at, tile, 0.6f)
            }
            ThingKind.OMA_CASTLE -> {
                emoji(measurer, "🏚️", thing.at, tile, 0.8f)
                emoji(measurer, "👑", thing.at, tile, 0.35f, lift = 0.38f)
            }
        }
    }
    emoji(measurer, "🏇", campaign.hero, tile, 0.75f)
}

/** Draws an emoji in the middle of a tile, [scale] times the tile size, raised by [lift] tiles. */
private fun DrawScope.emoji(measurer: TextMeasurer, text: String, at: Point, tile: Float, scale: Float, lift: Float = 0f) {
    val layout = measurer.measure(text, TextStyle(fontSize = (tile * scale).toSp()))
    val center = Offset((at.x + 0.5f) * tile, (at.y + 0.5f - lift) * tile)
    drawText(layout, topLeft = center - Offset(layout.size.width / 2f, layout.size.height / 2f))
}

// endregion

// region Town

@Composable
private fun TownScreen(campaign: Campaign, bakery: Bakery, onLeave: () -> Unit) {
    campaign.version
    Column(
        Modifier
            .fillMaxSize()
            .background(CASTLE_STONE)
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth()) { SmallButton("← Naar de kaart", onLeave) }
        Text("🏰 Koekjesburcht", style = label(30.sp, GOLD))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (kind in listOf(CookieKind.NORMAL, CookieKind.CHOCO, CookieKind.BURST, CookieKind.RAINBOW)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CurrencyIcon(kind, 20.dp)
                    Spacer(Modifier.width(3.dp))
                    Text("${bakery.stock(kind)}", style = label(15.sp))
                }
            }
        }
        Text(
            if (campaign.atHome) "Je held is thuis: nieuwe soldaten gaan meteen mee." else "Je held is op pad: nieuwe soldaten wachten hier tot hij thuiskomt.",
            style = label(14.sp),
        )
        Text("Elke week komen er nieuwe soldaten bij om te kopen.", style = label(14.sp))
        Spacer(Modifier.height(8.dp))
        for (building in Building.entries) {
            BuildingCard(campaign, bakery, building)
            Spacer(Modifier.height(8.dp))
        }
        ArmyPanel("Leger van je held", campaign.army)
        if (campaign.garrison.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            ArmyPanel("Wacht in het kasteel", campaign.garrison)
        }
    }
}

@Composable
private fun BuildingCard(campaign: Campaign, bakery: Bakery, building: Building) {
    val unit = building.unit
    Column(
        Modifier
            .fillMaxWidth()
            .background(PANEL, RoundedCornerShape(16.dp))
            .padding(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(building.icon, fontSize = 30.sp)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(building.label, style = label(18.sp, GOLD))
                Text("${unit.icon} ${unit.label}${if (unit.ranged) " (schiet)" else ""}", style = label(15.sp))
                Text(
                    "Aanval ${unit.attack} · verdediging ${unit.defense} · schade ${unit.minDamage}-${unit.maxDamage} · leven ${unit.health} · snelheid ${unit.speed}",
                    style = label(12.sp),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        if (building !in campaign.built) {
            val special = building.special
            val affordable = bakery.stock(CookieKind.NORMAL) >= building.price &&
                (special == null || bakery.stock(special) >= building.specialPrice)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Bouwen: ${building.price}", style = label(14.sp))
                CurrencyIcon(CookieKind.NORMAL, 16.dp)
                if (special != null) {
                    Text(" + ${building.specialPrice}", style = label(14.sp))
                    CurrencyIcon(special, 16.dp)
                }
                Spacer(Modifier.weight(1f))
                ActionButton("Bouwen", affordable) {
                    if (bakery.stock(CookieKind.NORMAL) >= building.price &&
                        (special == null || bakery.stock(special) >= building.specialPrice)
                    ) {
                        bakery.spend(CookieKind.NORMAL, building.price)
                        if (special != null) bakery.spend(special, building.specialPrice)
                        campaign.build(building)
                    }
                }
            }
            return@Column
        }
        val available = campaign.available[unit.ordinal]
        val affordable = (bakery.stock(CookieKind.NORMAL) / unit.price).toInt()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Te koop: $available · ${unit.price}", style = label(14.sp))
            CurrencyIcon(CookieKind.NORMAL, 16.dp)
            Text(" per stuk", style = label(14.sp))
        }
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((text, wanted) in listOf("+1" to 1, "+10" to 10, "Alles" to Int.MAX_VALUE)) {
                val count = min(wanted, min(available, affordable))
                ActionButton(text, count > 0) {
                    if (count > 0 && bakery.spend(CookieKind.NORMAL, unit.price * count)) campaign.recruit(unit, count)
                }
            }
        }
    }
}

// endregion

// region Battle

@Composable
private fun BattleScreen(fight: Fight, onContinue: () -> Unit) {
    val battle = fight.battle
    val version = battle.version
    var auto by remember(fight) { mutableStateOf(false) }
    val measurer = rememberTextMeasurer(cacheSize = 32)

    // Oma's soldiers, and the player's on automatic, take their turns with a short pause.
    LaunchedEffect(version, auto) {
        val fighter = battle.active ?: return@LaunchedEffect
        if (fighter.side == Side.OMA || auto) {
            delay(if (auto) 350L else 650L)
            battle.autoAct()
        }
    }

    val active = battle.active
    val playerTurn = active?.side == Side.PLAYER && !auto
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("⚔️ Gevecht · ronde ${battle.round}", style = label(26.sp, GOLD))
        Spacer(Modifier.height(8.dp))
        Canvas(
            Modifier
                .fillMaxWidth()
                .aspectRatio(BATTLE_W.toFloat() / BATTLE_H)
                .pointerInput(fight, auto) {
                    detectTapGestures { offset ->
                        if (battle.active?.side != Side.PLAYER || auto) return@detectTapGestures
                        val tile = size.width.toFloat() / BATTLE_W
                        val p = Point((offset.x / tile).toInt(), (offset.y / tile).toInt())
                        val there = battle.fighterAt(p)
                        if (there != null) {
                            if (there.side == Side.OMA) battle.playerAttack(there)
                        } else {
                            battle.playerMove(p)
                        }
                    }
                },
        ) {
            if (version >= 0) drawBattle(battle, playerTurn, measurer)
        }
        Spacer(Modifier.height(8.dp))
        if (active != null) {
            Text(
                "Aan de beurt: ${active.type.icon} ${active.name}" + if (active.side == Side.OMA) " (oma)" else "",
                style = label(17.sp, if (active.side == Side.PLAYER) GOLD else Color(0xFFFF8A80)),
            )
            if (playerTurn) {
                Text(
                    if (battle.canShoot(active)) "Tik op een vijand om te schieten, of op een geel vakje om te lopen."
                    else "Tik op een geel vakje om te lopen, of op een vijand om aan te vallen.",
                    style = label(14.sp),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        for (line in battle.log) Text(line, style = label(13.sp), modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BigButton("🛡️ Verdedigen", Modifier.weight(1f), enabled = playerTurn) { battle.defend() }
            BigButton(if (auto) "🤖 Automatisch: aan" else "🤖 Automatisch", Modifier.weight(1f)) { auto = !auto }
        }
    }

    if (battle.winner != null && fight.settled) {
        Overlay {
            val reward = fight.reward
            if (reward != null) {
                Text("Gewonnen! 🎉", style = label(36.sp, GOLD))
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("+${reward.cookies} ", style = label(22.sp))
                    CurrencyIcon(CookieKind.NORMAL, 26.dp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("+${reward.specialAmount} ", style = label(22.sp))
                    CurrencyIcon(reward.special, 26.dp)
                    Text(" ${reward.special.plural}", style = label(18.sp))
                }
                Text("+${reward.xp} ervaring", style = label(20.sp))
                if (reward.levelUp) Text("Je held is een niveau hoger! Al je soldaten worden sterker.", style = label(18.sp, GOLD))
            } else {
                Text("Verloren...", style = label(36.sp, Color(0xFFFF8A80)))
                Spacer(Modifier.height(12.dp))
                Text("Oma's leger was te sterk. Je held rent terug naar het kasteel.", style = label(18.sp))
                Text("Koop nieuwe soldaten en probeer het nog eens!", style = label(16.sp))
            }
            Spacer(Modifier.height(24.dp))
            BigButton("Verder", Modifier.fillMaxWidth(0.6f), onClick = onContinue)
        }
    }
}

private fun DrawScope.drawBattle(battle: Battle, playerTurn: Boolean, measurer: TextMeasurer) {
    val tile = size.width / BATTLE_W
    for (y in 0 until BATTLE_H) for (x in 0 until BATTLE_W) {
        drawRect(if ((x + y) % 2 == 0) FIELD_DARK else FIELD_LIGHT, Offset(x * tile, y * tile), Size(tile, tile))
    }
    val active = battle.active
    if (active != null && playerTurn) {
        for (p in battle.reachable(active).keys) {
            if (p != active.at) drawRect(REACH, Offset(p.x * tile, p.y * tile), Size(tile, tile))
        }
    }
    for (fighter in battle.fighters) {
        if (!fighter.alive) continue
        val center = Offset((fighter.at.x + 0.5f) * tile, (fighter.at.y + 0.5f) * tile)
        drawCircle(if (fighter.side == Side.PLAYER) PLAYER_TOKEN else OMA_TOKEN, tile * 0.45f, center)
        if (fighter == active) drawCircle(ACTIVE_RING, tile * 0.46f, center, style = Stroke(width = tile * 0.08f))
        if (fighter == battle.lastHit) drawCircle(HIT_RING, tile * 0.4f, center, style = Stroke(width = tile * 0.05f))
        emoji(measurer, fighter.type.icon, fighter.at, tile, 0.5f, lift = 0.05f)
        // How many soldiers are in the stack.
        val count = measurer.measure("${fighter.count}", TextStyle(fontSize = (tile * 0.24f).toSp(), color = Color.White, fontWeight = FontWeight.Bold))
        val badge = Size(count.size.width + tile * 0.12f, count.size.height.toFloat())
        val badgeTopLeft = Offset((fighter.at.x + 1f) * tile - badge.width - tile * 0.02f, (fighter.at.y + 1f) * tile - badge.height)
        drawRoundRect(
            if (fighter.side == Side.PLAYER) BADGE_PLAYER else BADGE_OMA,
            badgeTopLeft,
            badge,
            CornerRadius(badge.height / 2f),
        )
        drawText(count, topLeft = badgeTopLeft + Offset(tile * 0.06f, 0f))
    }
}

// endregion

@Composable
private fun ArmyPanel(title: String, army: List<Stack>) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(PANEL, RoundedCornerShape(16.dp))
            .padding(10.dp),
    ) {
        Text(title, style = label(16.sp, GOLD))
        if (army.isEmpty()) {
            Text("Nog niemand. Koop soldaten in je kasteel!", style = label(14.sp))
        } else {
            for (stack in army) Text("${stack.type.icon} ${stack.count} × ${stack.type.label}", style = label(15.sp))
        }
    }
}

@Composable
private fun Overlay(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.75f))
            // Swallows taps, so nothing behind it gets pressed.
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        content = content,
    )
}

@Composable
private fun SmallButton(text: String, onClick: () -> Unit) {
    Text(
        text,
        style = label(16.sp),
        modifier = Modifier
            .background(PANEL, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

@Composable
private fun BigButton(text: String, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = GOLD, disabledContainerColor = Color.Gray),
        shape = RoundedCornerShape(20.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
        modifier = modifier,
    ) {
        Text(text, style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color(0xFF3E2723)), maxLines = 1)
    }
}

@Composable
private fun ActionButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = GOLD, disabledContainerColor = Color.Gray),
        shape = RoundedCornerShape(14.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Text(text, style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color(0xFF3E2723)))
    }
}

private fun label(size: TextUnit, color: Color = TEXT) =
    TextStyle(fontSize = size, fontWeight = FontWeight.Bold, color = color, textAlign = TextAlign.Center)

package net.broodjeaap.momrun.heroes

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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import net.broodjeaap.momrun.game.Bakery
import net.broodjeaap.momrun.game.CookieKind
import net.broodjeaap.momrun.game.Camera
import net.broodjeaap.momrun.game.CurrencyIcon
import net.broodjeaap.momrun.game.Outfit
import net.broodjeaap.momrun.game.SceneView
import net.broodjeaap.momrun.game.Wardrobe
import kotlin.math.min

private val BACKGROUND = Color(0xFF2E3B2C)
private val PANEL = Color(0xFF3E5139)
private val CASTLE_STONE = Color(0xFF5D4E3C)
private val TEXT = Color(0xFFFFF8E1)
private val GOLD = Color(0xFFFFD54F)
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
fun HeroesScreen(store: HeroesStore, bakery: Bakery, wardrobe: Wardrobe, onBack: () -> Unit) {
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
                wardrobe.outfit,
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
    outfit: Outfit,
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
    val renderer = remember { MapRenderer() }
    val camera = remember { Camera() }
    SideEffect { renderer.show(campaign, path, target, outfit) }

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
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(MAP_ASPECT),
        ) {
            AndroidView(factory = { SceneView(it, renderer) }, modifier = Modifier.matchParentSize())
            Box(
                Modifier
                    .matchParentSize()
                    .onSizeChanged { renderer.aim(camera, it.width, it.height) }
                    .pointerInput(campaign) {
                        detectTapGestures { offset ->
                            if (walking != null) return@detectTapGestures
                            // A tap on something standing on the map picks its tile, not the one behind it.
                            val p = camera.tileAt(offset.x, offset.y, MAP_W, MAP_H, MAP_FIGURE_HEIGHT)
                                ?.takeIf { campaign.map.inside(it) && campaign.thingAt(it) != null }
                                ?: camera.tileAt(offset.x, offset.y, MAP_W, MAP_H)?.takeIf { campaign.map.inside(it) }
                                ?: return@detectTapGestures
                            val way = campaign.path(p)
                            if (p == target && way != null) {
                                walking = way
                            } else {
                                target = p
                                notice = describe(campaign, p, way)
                            }
                        }
                    },
            )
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
        Text(
            if (campaign.builtToday) "🔨 Vandaag is er al gebouwd. Morgen mag je weer!" else "🔨 Je mag één gebouw per dag bouwen of upgraden.",
            style = label(14.sp, GOLD),
        )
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
                val level = campaign.upgrades[building.ordinal]
                Text(
                    building.label + if (building in campaign.built) " · niveau $level/$MAX_UPGRADE" else "",
                    style = label(18.sp, GOLD),
                )
                Text("${unit.icon} ${unit.label}${if (unit.ranged) " (schiet)" else ""}", style = label(15.sp))
                Text(
                    "Aanval ${unit.attack} · verdediging ${unit.defense} · schade ${unit.minDamage}-${unit.maxDamage} · leven ${unit.health} · snelheid ${unit.speed}",
                    style = label(12.sp),
                )
                if (level > 0) Text("Upgrades: +$level aanval/verdediging · ${campaign.weekly(building)} per week", style = label(12.sp, GOLD))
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
                ActionButton("Bouwen", affordable && !campaign.builtToday) {
                    if (!campaign.builtToday &&
                        bakery.stock(CookieKind.NORMAL) >= building.price &&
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
        if (campaign.maxed(building)) {
            Spacer(Modifier.height(6.dp))
            Text("Helemaal geüpgraded! ⭐", style = label(14.sp, GOLD))
            return@Column
        }
        val price = campaign.upgradePrice(building)
        val special = building.special
        val specialPrice = campaign.upgradeSpecialPrice(building)
        fun canPay() = bakery.stock(CookieKind.NORMAL) >= price && (special == null || bakery.stock(special) >= specialPrice)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Upgrade: $price", style = label(14.sp))
            CurrencyIcon(CookieKind.NORMAL, 16.dp)
            if (special != null) {
                Text(" + $specialPrice", style = label(14.sp))
                CurrencyIcon(special, 16.dp)
            }
            Spacer(Modifier.weight(1f))
            ActionButton("⬆ Upgrade", canPay() && !campaign.builtToday) {
                if (!campaign.builtToday && canPay()) {
                    bakery.spend(CookieKind.NORMAL, price)
                    if (special != null) bakery.spend(special, specialPrice)
                    campaign.upgrade(building)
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
    val renderer = remember(fight) { BattleRenderer() }
    val camera = remember { Camera() }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }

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
    SideEffect { renderer.show(battle, playerTurn) }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("⚔️ Gevecht · ronde ${battle.round}", style = label(26.sp, GOLD))
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(BATTLE_ASPECT),
        ) {
            AndroidView(factory = { SceneView(it, renderer) }, modifier = Modifier.matchParentSize())
            Box(
                Modifier
                    .matchParentSize()
                    .onSizeChanged {
                        renderer.aim(camera, it.width, it.height)
                        viewSize = it
                    }
                    .pointerInput(fight, auto) {
                        detectTapGestures { offset ->
                            if (battle.active?.side != Side.PLAYER || auto) return@detectTapGestures
                            // A tap on a soldier picks its tile, not the one behind it.
                            val p = camera.tileAt(offset.x, offset.y, BATTLE_W, BATTLE_H, BATTLE_FIGURE_HEIGHT)
                                ?.takeIf { battle.fighterAt(it) != null }
                                ?: camera.tileAt(offset.x, offset.y, BATTLE_W, BATTLE_H)
                                ?: return@detectTapGestures
                            val there = battle.fighterAt(p)
                            if (there != null) {
                                if (there.side == Side.OMA) battle.playerAttack(there)
                            } else {
                                battle.playerMove(p)
                            }
                        }
                    },
            ) {
                if (viewSize != IntSize.Zero) {
                    for (fighter in battle.fighters) {
                        if (!fighter.alive) continue
                        // How many soldiers are in the stack, at the front right of its tile.
                        val x = tileCenter(fighter.at.x, BATTLE_W) + 0.3f
                        val z = tileCenter(fighter.at.y, BATTLE_H) + 0.35f
                        if (!camera.project(x, 0f, z)) continue
                        val badgeX = camera.screenX
                        val badgeY = camera.screenY
                        Text(
                            "${fighter.count}",
                            style = label(13.sp, Color.White),
                            modifier = Modifier
                                .layout { measurable, constraints ->
                                    val badge = measurable.measure(constraints)
                                    layout(badge.width, badge.height) {
                                        badge.place((badgeX - badge.width / 2f).toInt(), (badgeY - badge.height / 2f).toInt())
                                    }
                                }
                                .background(if (fighter.side == Side.PLAYER) BADGE_PLAYER else BADGE_OMA, RoundedCornerShape(50))
                                .padding(horizontal = 6.dp),
                        )
                    }
                }
            }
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

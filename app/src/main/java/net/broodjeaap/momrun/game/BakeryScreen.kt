package net.broodjeaap.momrun.game

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

private val DOUGH = Color(0xFFE0A96D)
private val ICING = Color(0xFFF48FB1)
private val CHOCOLATE = Color(0xFF4E2A14)
private val CHOCO_DOUGH = Color(0xFF6D4C41)
private val CHOCO_CHIP = Color(0xFF2E1B12)
private val RUN_BROWN = Color(0xFFC68642)
private val BROCCOLI_GREEN = Color(0xFF7CB342)
private val BROCCOLI_DARK = Color(0xFF33691E)
private val BURST_YELLOW = Color(0xFFFFEB3B)
private val BURST_RED = Color(0xFFE53935)
private val SPICY_RED = Color(0xFFD32F2F)
private val FLAME = Color(0xFFFF9800)
private val GOLD = Color(0xFFFFC107)
private val GOLD_DARK = Color(0xFFFF8F00)
private val BROWN_TEXT = Color(0xFF5D3A1A)
private val SPRINKLES = listOf(Color(0xFF64B5F6), Color(0xFFFFF176), Color(0xFF81C784), Color.White, Color(0xFFBA68C8))
private val RAINBOW = listOf(
    Color(0xFFE53935), Color(0xFFFF9800), Color(0xFFFFEB3B), Color(0xFF43A047), Color(0xFF1E88E5), Color(0xFF8E24AA),
)
private val SPRINKLE_SPOTS = listOf(
    -0.3f to -0.25f, 0.2f to -0.35f, 0.35f to 0.05f, -0.05f to 0.3f, -0.35f to 0.15f, 0.1f to -0.05f, 0.25f to 0.3f,
)
private val WALL = Color(0xFFFFE0B2)
private val FLOOR_WOOD = Color(0xFFD7A86E)
private val FLOOR_LINE = Color(0xFFC08F55)
private val BRICK = Color(0xFFC0533A)
private val ROOF = Color(0xFF6D3B2A)
private val DOOR = Color(0xFF3E2723)
private val WINDOW_GLOW = Color(0xFFFFF59D)
private val SMOKE = Color(0xFFEEEEEE)
private val BELT_DARK = Color(0xFF455A64)
private val ROLLER = Color(0xFF90A4AE)
private val PIPE_GREY = Color(0xFF78909C)
private val PIPE_DARK = Color(0xFF37474F)
private val MONSTER_BLUE = Color(0xFF1E88E5)
private val MONSTER_FUR = Color(0xFF1565C0)
private val FIRE_ORANGE = Color(0xFFFF7043)
private val FIRE_FUR = Color(0xFFE64A19)
private val SICK_GREEN = Color(0xFF9CCC65)
private val SICK_FUR = Color(0xFF689F38)
private val MINI_PURPLE = Color(0xFF8E24AA)
private val MINI_FUR = Color(0xFF6A1B9A)
private val MOUTH_DARK = Color(0xFF1A1A1A)
private const val POPUP_NANOS = 900_000_000L
private const val MONSTER_RADIUS = 0.075f
private const val MINI_RADIUS = 0.045f
private const val MONSTER_SPEED = 3f
private const val MINI_SPEED = 0.3f
private const val FIRE_GROWTH = 1.8f
/** At most this often a "+N" pops up over a monster, so a feast stays readable. */
private const val POPUP_INTERVAL = 0.15f
/** The factory panel is this many times as tall as it is wide. */
private const val FACTORY_HEIGHT = 0.42f

private class TapPopup(val text: String, val x: Float, val y: Float, val born: Long, val big: Boolean, val color: Color)

/** A cookie monster on the eating field, in field coordinates. */
private class Monster(var x: Float, var y: Float) {
    var targetX = x
    var targetY = y
    var lookX = 0f
    var lookY = 1f
    /** Seconds of chomping left. */
    var chomp = 0f
    /** Seconds of feeling sick from broccoli: no eating. */
    var sick = 0f
    /** Seconds of being a fire monster with a huge mouth. */
    var fire = 0f
    /** Eaten but not shown in a "+N" yet. */
    var unshown = 0L
    var popupTimer = 0f

    fun moveTowards(toX: Float, toY: Float, speed: Float, dt: Float) {
        val dx = toX - x
        val dy = toY - y
        val distance = hypot(dx, dy)
        if (distance < 1e-4f) return
        val step = min(speed * dt, distance)
        x += dx / distance * step
        y += dy / distance * step
        lookX = dx / distance
        lookY = dy / distance
    }
}

/** Effects that last a while, shared by both monsters. */
private class Feast {
    var rainbow = 0f
}

/**
 * Oma's bakery: the factory sends all kinds of cookies down a pipe onto the eating field, and the
 * player, as the cookie monster, eats them up. Bakery cookies buy helpers, upgrades and power-ups
 * for the next run.
 */
@Composable
fun BakeryScreen(bakery: Bakery, wardrobe: Wardrobe, onBack: () -> Unit) {
    val baked by remember { derivedStateOf { floor(bakery.cookies).toLong() } }
    Column(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFFFFF3E0), Color(0xFFFFCC80))))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth()) {
            Text(
                "← Terug",
                style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold, color = BROWN_TEXT),
                modifier = Modifier
                    .background(Color.White.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
                    .clickable(onClick = onBack)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
        Text("Oma's Bakkerij", style = TextStyle(fontSize = 38.sp, fontWeight = FontWeight.Bold, color = BROWN_TEXT))
        Row(verticalAlignment = Alignment.CenterVertically) {
            BakeryCookieIcon(34.dp)
            Spacer(Modifier.width(8.dp))
            Text(formatCount(baked), style = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Bold, color = BROWN_TEXT))
        }
        Text("bakkerij-koekjes", style = label(16.sp))
        Spacer(Modifier.height(6.dp))
        StockRow(bakery)
        Text("Oma bakt ${formatRate(bakery.perSecond)} koekjes per seconde", style = label(15.sp))
        Spacer(Modifier.height(8.dp))

        CookieWorks(bakery, wardrobe)
        Text("Sleep het koekiemonster over de koekjes!", style = label(18.sp))
        Text("Tik op de fabriek: +${bakery.tapValue}", style = label(15.sp))

        Spacer(Modifier.height(16.dp))
        SectionTitle("Koekjesgids")
        Text("Wat gebeurt er als het monster ze opeet?", style = label(14.sp))
        Spacer(Modifier.height(8.dp))
        CookieGuide(bakery)

        Spacer(Modifier.height(16.dp))
        SectionTitle("Hulpjes")
        Text("Die bakken vanzelf, ook als de app dicht is!", style = label(14.sp))
        Spacer(Modifier.height(8.dp))
        for (helper in Helper.entries) {
            val price = bakery.price(helper)
            ShopRow(
                icon = helper.icon,
                title = helper.label,
                subtitle = "Bakt ${helperRate(bakery.rate(helper))}",
                owned = "Je hebt er: ${bakery.count(helper)}",
                price = price,
                affordable = baked >= price,
            ) { bakery.buy(helper) }
            Spacer(Modifier.height(8.dp))
        }

        Spacer(Modifier.height(8.dp))
        SectionTitle("Upgrades")
        Text("Elk niveau maakt het sneller en meer! Betaal met de koekjes die erbij staan.", style = label(14.sp))
        Spacer(Modifier.height(8.dp))
        for (upgrade in Upgrade.entries) {
            UpgradeRow(bakery, upgrade)
            Spacer(Modifier.height(8.dp))
        }

        Spacer(Modifier.height(8.dp))
        SectionTitle("Voor het rennen")
        Text("Gaat vanzelf mee bij je volgende rondje", style = label(14.sp))
        Spacer(Modifier.height(8.dp))
        for (boost in Boost.entries) {
            ShopRow(
                icon = boost.icon,
                title = boost.label,
                subtitle = boost.description,
                owned = "Je hebt er: ${bakery.count(boost)}",
                price = boost.price,
                affordable = baked >= boost.price,
            ) { bakery.buy(boost) }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/**
 * The factory with its conveyor belt and, apart from it, the field where the cookies drop in
 * through the pipe. Like Leaf Blower Revolution: drag the cookie monster over the cookies to eat
 * them; every kind of cookie does something else.
 */
@Composable
private fun CookieWorks(bakery: Bakery, wardrobe: Wardrobe) {
    val floor = bakery.floor
    val scope = rememberCoroutineScope()
    val pulse = remember { Animatable(1f) }
    val popups = remember { mutableStateListOf<TapPopup>() }
    // Start in the corners, away from the heap, so the player picks what to eat first.
    val monster = remember { Monster(0.12f, 0.12f) }
    val minis = remember { listOf(Monster(0.88f, 0.9f), Monster(0.12f, 0.9f), Monster(0.5f, 0.9f), Monster(0.88f, 0.3f)) }
    val feast = remember { Feast() }
    val textMeasurer = rememberTextMeasurer()
    var now by remember { mutableLongStateOf(0L) }

    // Eating does not save on every bite; leaving the bakery does.
    DisposableEffect(bakery) { onDispose { bakery.save() } }
    LaunchedEffect(bakery) {
        // Whatever was baked while nobody watched lies on the floor in a big heap.
        floor.dumpPile()
        val eaten = ArrayList<FloorCookie>()
        var last = 0L

        fun announce(text: String, eater: Monster, color: Color, frame: Long) {
            popups.add(TapPopup(text, eater.x, eater.y - 0.14f, frame, big = true, color = color))
        }

        fun feed(eater: Monster, radius: Float, dt: Float, frame: Long) {
            eater.chomp = max(0f, eater.chomp - dt)
            eater.sick = max(0f, eater.sick - dt)
            eater.fire = max(0f, eater.fire - dt)
            eater.popupTimer -= dt
            if (eater.unshown > 0 && eater.popupTimer <= 0f) {
                popups.add(TapPopup("+${formatCount(eater.unshown)}", eater.x, eater.y - radius, frame, big = false, color = BROWN_TEXT))
                eater.unshown = 0
                eater.popupTimer = POPUP_INTERVAL
            }
            if (eater.sick > 0f) return
            floor.eat(eater.x, eater.y, radius, eaten)
            val factor = if (feast.rainbow > 0f) bakery.rainbowFactor else 1L
            for (cookie in eaten) {
                eater.chomp = 0.3f
                // Special cookies also go into their own stock, to pay for upgrades.
                if (cookie.kind != CookieKind.NORMAL && cookie.kind != CookieKind.RUN && cookie.kind != CookieKind.GOLDEN) {
                    bakery.collect(cookie.kind)
                }
                val gain = when (cookie.kind) {
                    CookieKind.NORMAL -> cookie.value
                    CookieKind.CHOCO -> cookie.value * bakery.chocoFactor
                    CookieKind.BURST -> {
                        floor.burst(cookie)
                        announce("KNAL!", eater, BURST_RED, frame)
                        cookie.value
                    }
                    CookieKind.SPICY -> {
                        monster.fire = bakery.fireTime
                        announce("VUURMONSTER!", eater, FIRE_ORANGE, frame)
                        0L
                    }
                    CookieKind.RAINBOW -> {
                        feast.rainbow = bakery.rainbowTime
                        announce("REGENBOOG ×${bakery.rainbowFactor}!", eater, RAINBOW[4], frame)
                        0L
                    }
                    CookieKind.RUN -> {
                        wardrobe.addCookies(1)
                        announce("+1 renkoekje!", eater, RUN_BROWN, frame)
                        0L
                    }
                    CookieKind.BROCCOLI -> {
                        eater.sick = bakery.sickTime
                        announce("BAH!", eater, BROCCOLI_DARK, frame)
                        0L
                    }
                    CookieKind.GOLDEN -> {
                        announce("+${formatCount(bakery.collectGolden())}!", eater, GOLD_DARK, frame)
                        0L
                    }
                } * factor
                if (gain > 0) {
                    bakery.eat(gain)
                    eater.unshown += gain
                }
            }
        }

        while (true) withFrameNanos { frame ->
            val dt = if (last == 0L) 0f else ((frame - last) / 1_000_000_000f).coerceAtMost(0.05f)
            last = frame
            now = frame
            floor.update(dt, bakery.perSecond)
            feast.rainbow = max(0f, feast.rainbow - dt)

            val mouth = monsterRadius(bakery, monster)
            monster.moveTowards(monster.targetX, monster.targetY, MONSTER_SPEED, dt)
            val reach = bakery.suctionReach
            if (reach > 0f && monster.sick <= 0f) floor.pull(monster.x, monster.y, mouth * reach, dt)
            feed(monster, mouth, dt, frame)
            for (i in 0 until bakery.miniMonsters) {
                val mini = minis[i]
                floor.nearestTasty(mini.x, mini.y)?.let { mini.moveTowards(it.x, it.y, MINI_SPEED, dt) }
                feed(mini, MINI_RADIUS, dt, frame)
            }
            popups.removeAll { frame - it.born > POPUP_NANOS }
        }
    }
    LaunchedEffect(bakery) {
        while (true) {
            delay((Random.nextLong(20_000, 45_000) / bakery.goldenFrequency).toLong())
            floor.throwGolden()
        }
    }

    // The factory, in its own panel: tap it to send more cookies down the pipe.
    Canvas(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1f / FACTORY_HEIGHT)
            .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            .pointerInput(bakery) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    bakery.tap()
                    scope.launch {
                        pulse.snapTo(1.08f)
                        pulse.animateTo(1f, spring(dampingRatio = 0.35f))
                    }
                }
            },
    ) {
        val shift = if (floor.throwTimer > 0f) 1f - floor.throwTimer * THROWS_PER_SECOND else 1f
        drawFactoryPanel(floor.belt, shift, now / 1_000_000_000f, pulse.value)
        drawText(
            textMeasurer,
            "KOEKJESFABRIEK",
            topLeft = Offset(size.width * 0.42f, size.height * 0.1f),
            style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold, color = BROWN_TEXT),
        )
    }
    Spacer(Modifier.height(6.dp))

    // The eating field, apart from the factory.
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1f / FIELD_HEIGHT)
            .clip(RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp))
            .pointerInput(bakery) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val width = size.width.toFloat()
                    down.consume()
                    // The monster follows the finger around the floor.
                    monster.targetX = (down.position.x / width).coerceIn(0f, 1f)
                    monster.targetY = (down.position.y / width).coerceIn(0f, FIELD_HEIGHT)
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        monster.targetX = (change.position.x / width).coerceIn(0f, 1f)
                        monster.targetY = (change.position.y / width).coerceIn(0f, FIELD_HEIGHT)
                        change.consume()
                    }
                }
            },
    ) {
        val widthPx = constraints.maxWidth.toFloat()
        Canvas(Modifier.fillMaxSize()) {
            val time = now / 1_000_000_000f
            drawFloor()
            // Landed cookies first, so flying ones pass over them.
            for (cookie in floor.cookies) if (cookie.landed) drawFloorCookie(cookie, time)
            for (cookie in floor.cookies) if (!cookie.landed) drawFloorCookie(cookie, time)
            drawPipeOutlet()
            for (i in 0 until bakery.miniMonsters) {
                val mini = minis[i]
                drawMonster(mini, MINI_RADIUS, if (mini.sick > 0f) SICK_GREEN else MINI_PURPLE, MINI_FUR, time)
            }
            val (body, fur) = when {
                monster.sick > 0f -> SICK_GREEN to SICK_FUR
                monster.fire > 0f -> FIRE_ORANGE to FIRE_FUR
                else -> MONSTER_BLUE to MONSTER_FUR
            }
            drawMonster(monster, monsterRadius(bakery, monster), body, fur, time)
            if (feast.rainbow > 0f) {
                drawRect(Brush.sweepGradient(RAINBOW + RAINBOW.first()), style = Stroke(width = size.width * 0.025f))
                drawText(
                    textMeasurer,
                    "🌈 ×${bakery.rainbowFactor} nog ${ceil(feast.rainbow).toInt()}",
                    topLeft = Offset(size.width * 0.04f, size.width * 0.03f),
                    style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold, color = BROWN_TEXT),
                )
            }
            drawText(
                textMeasurer,
                "Op de vloer: ${formatCount(floor.total.toLong())}",
                topLeft = Offset(size.width * 0.03f, size.width * (FIELD_HEIGHT - 0.07f)),
                style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Bold, color = BROWN_TEXT),
            )
        }
        for (popup in popups) {
            Text(
                popup.text,
                style = TextStyle(fontSize = if (popup.big) 26.sp else 22.sp, fontWeight = FontWeight.Bold, color = popup.color),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset {
                        val rise = (now - popup.born) / 1_000_000_000f * 90.dp.toPx()
                        IntOffset(
                            (popup.x * widthPx).roundToInt() - 16.dp.roundToPx(),
                            (popup.y * widthPx - rise).roundToInt() - 16.dp.roundToPx(),
                        )
                    }
                    .graphicsLayer { alpha = (1f - (now - popup.born).toFloat() / POPUP_NANOS).coerceIn(0f, 1f) },
            )
        }
    }
}

private fun monsterRadius(bakery: Bakery, monster: Monster): Float {
    val mouth = MONSTER_RADIUS * bakery.mouthSize
    return if (monster.fire > 0f) mouth * FIRE_GROWTH else mouth
}

/** What the player has of every special kind, to pay for upgrades. */
@Composable
private fun StockRow(bakery: Bakery) {
    val kinds = listOf(CookieKind.CHOCO, CookieKind.SPICY, CookieKind.BURST, CookieKind.RAINBOW, CookieKind.BROCCOLI, CookieKind.GOLDEN)
    Column(
        Modifier
            .fillMaxWidth()
            .background(Color.White.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Je voorraad", style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Bold, color = BROWN_TEXT))
        for (row in kinds.chunked(3)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                for (kind in row) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CurrencyIcon(kind, 22.dp)
                        Spacer(Modifier.width(4.dp))
                        Text(formatCount(bakery.stock(kind)), style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold, color = BROWN_TEXT))
                    }
                }
            }
        }
    }
}

/** One upgrade: its level, what it does now and after the next level, and the price in its own cookies. */
@Composable
private fun UpgradeRow(bakery: Bakery, upgrade: Upgrade) {
    val level = bakery.level(upgrade)
    val maxed = bakery.maxed(upgrade)
    val price = bakery.price(upgrade)
    Row(
        Modifier
            .fillMaxWidth()
            .background(Color.White.copy(alpha = 0.85f), RoundedCornerShape(16.dp))
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(upgrade.icon, fontSize = 36.sp)
        Column(Modifier.weight(1f)) {
            Text(
                "${upgrade.label} · niveau $level/${upgrade.maxLevel}",
                style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Bold, color = BROWN_TEXT),
            )
            Text("Nu: ${upgrade.describe(level)}", style = TextStyle(fontSize = 13.sp, color = Color.DarkGray))
            if (!maxed) {
                Text(
                    "Straks: ${upgrade.describe(level + 1)}",
                    style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32)),
                )
            }
        }
        if (maxed) {
            Text("MAX ✔", style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32)))
            return@Row
        }
        Button(
            onClick = { bakery.buy(upgrade) },
            enabled = bakery.stock(upgrade.currency) >= price,
            colors = ButtonDefaults.buttonColors(containerColor = GOLD, disabledContainerColor = Color.LightGray),
            shape = RoundedCornerShape(16.dp),
        ) {
            CurrencyIcon(upgrade.currency, 18.dp)
            Spacer(Modifier.width(4.dp))
            Text(formatCount(price), style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold, color = BROWN_TEXT))
        }
    }
}

@Composable
fun CurrencyIcon(kind: CookieKind, size: Dp) {
    Canvas(Modifier.size(size)) { drawCookieKind(kind, center, this.size.minDimension / 2f, 0, 0f) }
}

/** Every kind of cookie with what it does, with today's upgrade levels. */
@Composable
private fun CookieGuide(bakery: Bakery) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Color.White.copy(alpha = 0.85f), RoundedCornerShape(16.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (kind in CookieKind.entries) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CurrencyIcon(kind, 34.dp)
                Column {
                    Text(kind.label, style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold, color = BROWN_TEXT))
                    Text(guideText(kind, bakery), style = TextStyle(fontSize = 13.sp, color = Color.DarkGray))
                }
            }
        }
    }
}

private fun guideText(kind: CookieKind, bakery: Bakery) = when (kind) {
    CookieKind.NORMAL -> "Lekker! Wordt een bakkerij-koekje"
    CookieKind.CHOCO -> "Is ${bakery.chocoFactor}× zoveel waard"
    CookieKind.BROCCOLI -> "Bah! Het monster kan ${String.format(Locale.forLanguageTag("nl"), "%.1f", bakery.sickTime)} seconden niks eten"
    CookieKind.BURST -> "Knalt uit elkaar in ${bakery.floor.burstPieces} koekjes"
    CookieKind.SPICY -> "Vuurmonster: ${bakery.fireTime.toInt()} seconden een enorme mond"
    CookieKind.RAINBOW -> "${bakery.rainbowTime.toInt()} seconden lang is alles ${bakery.rainbowFactor}× zoveel waard"
    CookieKind.RUN -> "Geeft 1 renkoekje voor de kledingwinkel"
    CookieKind.GOLDEN -> "Een flinke bonus! Komt af en toe vanzelf"
} + if (kind == CookieKind.NORMAL || kind == CookieKind.RUN) "" else ". Bewaar ze voor upgrades!"

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, color = BROWN_TEXT))
}

@Composable
private fun ShopRow(
    icon: String,
    title: String,
    subtitle: String,
    owned: String?,
    /** Null once bought for good. */
    price: Long?,
    affordable: Boolean,
    onBuy: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Color.White.copy(alpha = 0.85f), RoundedCornerShape(16.dp))
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(icon, fontSize = 36.sp)
        Column(Modifier.weight(1f)) {
            Text(title, style = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold, color = BROWN_TEXT))
            Text(subtitle, style = TextStyle(fontSize = 13.sp, color = Color.DarkGray))
            owned?.let { Text(it, style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Bold, color = BROWN_TEXT)) }
        }
        if (price == null) {
            Text("Gekocht ✔", style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32)))
            return@Row
        }
        Button(
            onClick = onBuy,
            enabled = affordable,
            colors = ButtonDefaults.buttonColors(containerColor = GOLD, disabledContainerColor = Color.LightGray),
            shape = RoundedCornerShape(16.dp),
        ) {
            BakeryCookieIcon(18.dp)
            Spacer(Modifier.width(4.dp))
            Text(formatCount(price), style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold, color = BROWN_TEXT))
        }
    }
}

/** A bakery cookie: pink icing and sprinkles, so it never gets mixed up with a run cookie. */
@Composable
fun BakeryCookieIcon(size: Dp) {
    Canvas(Modifier.size(size)) { drawBakeryCookie() }
}

private fun DrawScope.drawBakeryCookie() {
    val radius = size.minDimension / 2f
    drawCircle(DOUGH, radius)
    drawCircle(ICING, radius * 0.72f)
    for ((i, spot) in SPRINKLE_SPOTS.withIndex()) {
        drawCircle(SPRINKLES[i % SPRINKLES.size], radius * 0.07f, center + Offset(spot.first * radius, spot.second * radius))
    }
}

/** One cookie of the given kind; [seed] picks the sprinkle colours. */
private fun DrawScope.drawCookieKind(kind: CookieKind, center: Offset, r: Float, seed: Int, time: Float) {
    fun dots(color: Color, size: Float, count: Int) {
        for (i in 0 until count) {
            val spot = SPRINKLE_SPOTS[i * 2 % SPRINKLE_SPOTS.size]
            drawCircle(color, r * size, center + Offset(spot.first * r, spot.second * r))
        }
    }
    when (kind) {
        CookieKind.NORMAL -> {
            drawCircle(DOUGH, r, center)
            drawCircle(ICING, r * 0.7f, center)
            for (i in 0..2) {
                val spot = SPRINKLE_SPOTS[i * 2]
                drawCircle(
                    SPRINKLES[(seed ushr (i * 3)).mod(SPRINKLES.size)],
                    r * 0.13f,
                    center + Offset(spot.first * r, spot.second * r),
                )
            }
        }
        CookieKind.CHOCO -> {
            drawCircle(CHOCO_DOUGH, r, center)
            dots(CHOCO_CHIP, 0.16f, 4)
            drawCircle(Color.White.copy(alpha = 0.25f), r * 0.2f, center + Offset(-r * 0.35f, -r * 0.4f))
        }
        CookieKind.RUN -> {
            drawCircle(RUN_BROWN, r, center)
            dots(CHOCOLATE, 0.15f, 4)
        }
        CookieKind.BROCCOLI -> {
            drawCircle(BROCCOLI_GREEN, r, center)
            // Little florets on top.
            for (i in 0..2) {
                val angle = -1.57f + (i - 1) * 0.9f
                drawCircle(BROCCOLI_DARK, r * 0.32f, center + Offset(cos(angle) * r * 0.45f, sin(angle) * r * 0.45f))
            }
        }
        CookieKind.BURST -> {
            for (i in 0 until 8) {
                val angle = i * 0.785f + time * 2f
                drawCircle(BURST_RED, r * 0.22f, center + Offset(cos(angle) * r * 0.95f, sin(angle) * r * 0.95f))
            }
            drawCircle(BURST_YELLOW, r, center)
            dots(BURST_RED, 0.14f, 3)
        }
        CookieKind.SPICY -> {
            drawCircle(DOUGH, r, center)
            drawCircle(SPICY_RED, r * 0.75f, center)
            dots(FLAME, 0.16f, 3)
        }
        CookieKind.RAINBOW -> {
            for ((i, color) in RAINBOW.withIndex()) drawCircle(color, r * (1f - i * 0.15f), center)
        }
        CookieKind.GOLDEN -> {
            drawCircle(GOLD.copy(alpha = 0.35f), r * (1.4f + sin(time * 6f) * 0.15f), center)
            drawCircle(GOLD_DARK, r, center)
            drawCircle(GOLD, r * 0.85f, center)
            drawCircle(Color.White.copy(alpha = 0.7f), r * 0.2f, center + Offset(-r * 0.35f, -r * 0.4f))
        }
    }
}

/** The factory, puffing smoke, with its conveyor belt carrying the next cookies to the pipe. */
private fun DrawScope.drawFactoryPanel(belt: ArrayDeque<CookieKind>, shift: Float, time: Float, pulse: Float) {
    val w = size.width
    val h = size.height
    drawRect(WALL)
    for (i in 0..2) {
        val rise = (time * 0.35f + i / 3f) % 1f
        drawCircle(
            SMOKE.copy(alpha = 1f - rise),
            w * (0.025f + rise * 0.03f),
            Offset(w * (0.295f + sin(time + i) * 0.01f), h * (0.12f - rise * 0.12f)),
        )
    }
    scale(pulse, pivot = Offset(0.2f * w, h)) {
        drawRect(BRICK, topLeft = Offset(0.27f * w, 0.1f * h), size = Size(0.05f * w, 0.2f * h))
        val roof = Path().apply {
            moveTo(0.02f * w, 0.34f * h)
            lineTo(0.2f * w, 0.14f * h)
            lineTo(0.38f * w, 0.34f * h)
            close()
        }
        drawPath(roof, ROOF)
        drawRect(BRICK, topLeft = Offset(0.04f * w, 0.34f * h), size = Size(0.32f * w, 0.66f * h))
        for (windowX in floatArrayOf(0.08f, 0.24f)) {
            drawRect(WINDOW_GLOW, topLeft = Offset(windowX * w, 0.44f * h), size = Size(0.08f * w, 0.14f * h))
        }
        drawRect(DOOR, topLeft = Offset(0.27f * w, 0.66f * h), size = Size(0.09f * w, 0.34f * h))
        drawBakeryEmblem(Offset(0.15f * w, 0.78f * h), 0.045f * w)
    }

    // Conveyor belt from the factory door to the pipe.
    val beltLeft = 0.36f * w
    val beltRight = (PIPE_X - 0.04f) * w
    val beltTop = 0.8f * h
    val beltHeight = 0.08f * h
    drawRoundRect(BELT_DARK, Offset(beltLeft, beltTop), Size(beltRight - beltLeft, beltHeight), CornerRadius(beltHeight / 2f))
    val rollers = 7
    for (i in 0..rollers) {
        val center = Offset(beltLeft + (beltRight - beltLeft) * i / rollers, beltTop + beltHeight / 2f)
        drawCircle(ROLLER, beltHeight * 0.32f, center)
        val angle = time * 8f + i
        drawLine(BELT_DARK, center, center + Offset(cos(angle), sin(angle)) * (beltHeight * 0.3f), strokeWidth = w * 0.004f)
    }
    val cookieRadius = 0.034f * w
    val spacing = 0.075f * w
    for ((i, kind) in belt.withIndex()) {
        val x = beltRight - (i + 1f - shift) * spacing
        if (x < beltLeft + cookieRadius) break
        drawCookieKind(kind, Offset(x, beltTop - cookieRadius * 0.9f), cookieRadius, i * 977, time)
    }

    // The pipe that takes the cookies down to the eating field.
    drawRect(PIPE_GREY, topLeft = Offset((PIPE_X - 0.04f) * w, 0.66f * h), size = Size(0.08f * w, 0.34f * h))
    drawRect(PIPE_DARK, topLeft = Offset((PIPE_X - 0.05f) * w, 0.62f * h), size = Size(0.1f * w, 0.05f * h))
}

private fun DrawScope.drawBakeryEmblem(center: Offset, radius: Float) {
    drawCircle(DOUGH, radius, center)
    drawCircle(ICING, radius * 0.7f, center)
}

private fun DrawScope.drawFloor() {
    val s = size.width
    drawRect(FLOOR_WOOD)
    var y = 0.1f
    while (y < FIELD_HEIGHT) {
        drawLine(FLOOR_LINE, Offset(0f, y * s), Offset(s, y * s), strokeWidth = s * 0.004f)
        y += 0.1f
    }
}

/** Where the pipe from the factory comes out, at the top of the field. */
private fun DrawScope.drawPipeOutlet() {
    val s = size.width
    drawRect(PIPE_GREY, topLeft = Offset((PIPE_X - 0.04f) * s, 0f), size = Size(0.08f * s, 0.03f * s))
    drawRect(PIPE_DARK, topLeft = Offset((PIPE_X - 0.05f) * s, 0.03f * s), size = Size(0.1f * s, 0.025f * s))
}

private fun DrawScope.drawFloorCookie(cookie: FloorCookie, time: Float) {
    val s = size.width
    val radius = cookieRadius(cookie) * s
    val center = Offset(cookie.shownX() * s, cookie.shownY() * s)
    if (!cookie.landed) {
        drawCircle(Color.Black.copy(alpha = 0.15f), radius * 0.8f, Offset(center.x, center.y + cookie.lift * s))
    }
    // The golden cookie blinks when it is about to vanish.
    if (cookie.kind == CookieKind.GOLDEN && cookie.age > 9f && (time * 8f).toInt() % 2 == 0) return
    drawCookieKind(cookie.kind, center, radius, cookie.hashCode(), time)
}

/** A fuzzy monster with googly eyes looking where it goes, chomping while it eats. */
private fun DrawScope.drawMonster(monster: Monster, radius: Float, body: Color, fur: Color, time: Float) {
    val s = size.width
    val center = Offset(monster.x * s, monster.y * s)
    val r = radius * s
    for (i in 0 until 16) {
        val angle = i * 0.3927f + sin(time * 6f + i) * 0.08f
        drawCircle(fur, r * 0.3f, center + Offset(cos(angle) * r * 0.9f, sin(angle) * r * 0.9f))
    }
    drawCircle(body, r, center)
    val open = if (monster.chomp > 0f) abs(sin(monster.chomp * 30f)) else 0.15f
    drawOval(
        MOUTH_DARK,
        topLeft = Offset(center.x - r * 0.6f, center.y + r * 0.05f),
        size = Size(r * 1.2f, r * (0.2f + 0.55f * open)),
    )
    for (side in SIDES) {
        val eye = center + Offset(side * r * 0.36f, -r * 0.72f)
        drawCircle(Color.White, r * 0.3f, eye)
        drawCircle(Color.Black, r * 0.12f, eye + Offset(monster.lookX * r * 0.13f, monster.lookY * r * 0.13f))
    }
}

private val SIDES = floatArrayOf(-1f, 1f)

private fun helperRate(perSecond: Double) = when {
    perSecond < 1.0 -> "1 koekje per ${(1.0 / perSecond).roundToInt()} seconden"
    perSecond == 1.0 -> "1 koekje per seconde"
    else -> "${formatRate(perSecond)} koekjes per seconde"
}

private fun formatCount(count: Long): String = String.format(Locale.forLanguageTag("nl"), "%,d", count)

private fun formatRate(perSecond: Double): String =
    if (perSecond == floor(perSecond)) "${perSecond.toLong()}" else String.format(Locale.forLanguageTag("nl"), "%.1f", perSecond)

private fun label(size: TextUnit) = TextStyle(fontSize = size, color = BROWN_TEXT)

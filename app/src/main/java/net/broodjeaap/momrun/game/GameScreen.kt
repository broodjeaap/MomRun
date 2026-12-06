package net.broodjeaap.momrun.game

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import net.broodjeaap.momrun.heroes.HeroesScreen
import net.broodjeaap.momrun.heroes.HeroesStore

private val YELLOW = Color(0xFFFFD54F)
private val OUCH = Color(0xFFFF5252)
private val COOKIE_BROWN = Color(0xFFC68642)
private val CHOCOLATE_BROWN = Color(0xFF4E2A14)
private val WORN_GREEN = Color(0xFF2E7D32)
private val HINT_BLUE = Color(0xFFB3E5FC)
private val SHIELD_BLUE = Color(0xFF81D4FA)

/** The 3D game with the shop, the score, oma's shouts and the game over screen drawn on top. */
@Composable
fun GameScreen(view: GameView, hud: Hud, wardrobe: Wardrobe, bakery: Bakery, heroes: HeroesStore, goals: Goals, modifier: Modifier = Modifier) {
    val ui = remember { HudUi() }
    var showBakery by rememberSaveable { mutableStateOf(false) }
    var showHeroes by rememberSaveable { mutableStateOf(false) }
    var showGoals by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(hud) {
        while (true) withFrameNanos {
            ui.sync(hud)
            bakery.tick()
            // Cookies of a finished run go into the piggy bank, once.
            if (ui.phase == Phase.GAME_OVER && ui.runId != ui.bankedRun) {
                wardrobe.addCookies(ui.cookies)
                // The run is over, so the GL thread no longer changes these.
                goals.ranRun(hud)
                ui.bankedRun = ui.runId
            }
            goals.check(ui.record)
        }
    }
    LaunchedEffect(goals.news) {
        if (goals.news != null) {
            delay(2500)
            goals.news = null
        }
    }
    // The bakery and the heroes have their own 3D view; the street behind them need not be drawn.
    val covered = ui.phase == Phase.TITLE && (showBakery || showHeroes || showGoals)
    DisposableEffect(covered) {
        if (covered) view.onPause() else view.onResume()
        onDispose { }
    }
    // Power-ups bought in the bakery go along automatically.
    val play = {
        val taken = Boost.entries.filterTo(HashSet()) { bakery.use(it) }
        goals.tookBoosts(taken.size)
        view.startRun(taken)
    }
    Box(modifier.fillMaxSize()) {
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
        when (ui.phase) {
            Phase.TITLE -> when {
                showHeroes -> HeroesScreen(heroes, bakery, wardrobe, onBack = { showHeroes = false })
                showBakery -> BakeryScreen(bakery, wardrobe, onBack = { showBakery = false })
                showGoals -> GoalsScreen(goals, onBack = { showGoals = false })
                else -> TitleScreen(
                    wardrobe,
                    bakery,
                    goals,
                    ui.record,
                    onPlay = play,
                    onBakery = { showBakery = true },
                    onHeroes = { showHeroes = true },
                    onGoals = { showGoals = true },
                )
            }
            Phase.RUNNING, Phase.CAUGHT -> RunHud(ui)
            Phase.PAUSED -> {
                RunHud(ui)
                Overlay {
                    Text("Pauze", style = outlined(48.sp, YELLOW))
                    Spacer(Modifier.height(16.dp))
                    Text("Tik om verder te rennen!", style = outlined(26.sp))
                }
            }
            Phase.GAME_OVER -> GameOverScreen(ui, wardrobe.bank, onAgain = play, onShop = view::showTitle)
        }
        if (ui.phase == Phase.TITLE && bakery.offlineGain > 0) {
            // Swallows taps, so nothing behind it gets bought by accident.
            Overlay(Modifier.pointerInput(Unit) { detectTapGestures { } }) {
                Text("Welkom terug!", style = outlined(40.sp, YELLOW))
                Spacer(Modifier.height(16.dp))
                Text("Terwijl je weg was heeft de fabriek", style = outlined(22.sp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BakeryCookieIcon(36.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("${bakery.offlineGain}", style = outlined(40.sp, YELLOW))
                }
                Text("koekjes op de hoop gegooid!", style = outlined(22.sp))
                Text("Eet ze op met het koekiemonster!", style = outlined(18.sp))
                Spacer(Modifier.height(28.dp))
                BigButton("Smullen!", primary = true) {
                    bakery.offlineGain = 0
                    showHeroes = false
                    showBakery = true
                }
            }
        }
        goals.news?.let {
            Text(
                it,
                style = plain(20.sp, CHOCOLATE_BROWN),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(top = 64.dp, start = 16.dp, end = 16.dp)
                    .background(YELLOW, RoundedCornerShape(20.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }
}

/** Compose-side copy of [Hud], so the overlay only redraws what changed. */
private class HudUi {
    var phase by mutableStateOf(Phase.TITLE)
    var runId = 0
    /** The last run whose cookies went into the bank. */
    var bankedRun = 0
    var cookies by mutableIntStateOf(0)
    var record by mutableIntStateOf(0)
    var meters by mutableIntStateOf(0)
    var cookieAge by mutableFloatStateOf(99f)
    var dangerSeconds by mutableIntStateOf(0)
    var magnetSeconds by mutableIntStateOf(0)
    var hasShield by mutableStateOf(false)
    var superJumpSeconds by mutableIntStateOf(0)
    var rainSeconds by mutableIntStateOf(0)
    var doubleCookies by mutableStateOf(false)
    var omaSleepy by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
    var messageAge by mutableFloatStateOf(0f)
    var messageX by mutableFloatStateOf(0f)
    var messageY by mutableFloatStateOf(0f)
    var shout by mutableStateOf<String?>(null)
    var shoutX by mutableFloatStateOf(0f)
    var shoutY by mutableFloatStateOf(0f)

    fun sync(hud: Hud) {
        // Phase first: the GL thread writes it last, so everything read after it is as new.
        phase = hud.phase
        runId = hud.runId
        cookies = hud.cookies
        record = hud.record
        meters = hud.meters
        cookieAge = hud.cookieAge
        dangerSeconds = ceil(hud.dangerTime).toInt()
        magnetSeconds = ceil(hud.magnetTime).toInt()
        hasShield = hud.hasShield
        superJumpSeconds = ceil(hud.superJumpTime).toInt()
        rainSeconds = ceil(hud.rainTime).toInt()
        doubleCookies = hud.doubleCookies
        omaSleepy = hud.omaSleepy
        message = hud.message
        messageAge = hud.messageAge
        messageX = hud.messageX
        messageY = hud.messageY
        shout = hud.shout
        shoutX = hud.shoutX
        shoutY = hud.shoutY
    }
}

// region Start screen and shop

@Composable
private fun TitleScreen(
    wardrobe: Wardrobe,
    bakery: Bakery,
    goals: Goals,
    record: Int,
    onPlay: () -> Unit,
    onBakery: () -> Unit,
    onHeroes: () -> Unit,
    onGoals: () -> Unit,
) {
    val baked by remember { derivedStateOf { floor(bakery.cookies).toLong() } }
    var category by remember { mutableStateOf(Category.SHIRT) }
    var notice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(1800)
            notice = null
        }
    }
    Column(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("MOM RUN 3D", style = outlined(48.sp, YELLOW))
        Row(verticalAlignment = Alignment.CenterVertically) {
            CookieIcon(30.dp)
            Spacer(Modifier.width(8.dp))
            Text("${wardrobe.bank} renkoekjes", style = outlined(24.sp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            BakeryCookieIcon(24.dp)
            Spacer(Modifier.width(8.dp))
            Text("$baked bakkerij-koekjes", style = outlined(18.sp))
        }
        Text("Record: $record koekjes in één keer", style = outlined(14.sp))
        Spacer(Modifier.height(12.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
                .padding(12.dp),
        ) {
            Text("Kledingwinkel · betaal met renkoekjes", style = outlined(20.sp, YELLOW), modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (option in Category.entries) {
                    val selected = option == category
                    Text(
                        option.label,
                        style = TextStyle(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) CHOCOLATE_BROWN else Color.White,
                        ),
                        modifier = Modifier
                            .background(
                                if (selected) YELLOW else Color.White.copy(alpha = 0.2f),
                                RoundedCornerShape(16.dp),
                            )
                            .clickable { category = option }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (item in Item.entries) {
                    if (item.category != category) continue
                    ItemCard(
                        item,
                        worn = wardrobe.outfit[category] == item,
                        owned = wardrobe.owns(item),
                        affordable = wardrobe.bank >= item.price,
                    ) {
                        val bought = !wardrobe.owns(item)
                        notice = when {
                            !wardrobe.choose(item) -> "Je hebt nog niet genoeg renkoekjes!"
                            bought -> "Gekocht: ${item.label}!"
                            else -> null
                        }
                    }
                }
            }
        }
        notice?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, style = outlined(20.sp, YELLOW))
        }
        // The kid stands here in 3D, wearing the outfit.
        Spacer(Modifier.weight(1f))
        val boosts = Boost.entries.filter { bakery.count(it) > 0 }
        if (boosts.isNotEmpty()) {
            Text(
                "Je neemt mee: " + boosts.joinToString("  ") { it.icon },
                style = outlined(18.sp),
            )
            Spacer(Modifier.height(6.dp))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BigButton("🧁 Bakkerij", primary = false, modifier = Modifier.weight(1f), onClick = onBakery)
            BigButton("⚔️ Helden", primary = false, modifier = Modifier.weight(1f), onClick = onHeroes)
        }
        Spacer(Modifier.height(8.dp))
        BigButton("🏆 Opdrachten ${goals.count}/${goals.all.size}", primary = false, modifier = Modifier.fillMaxWidth(), onClick = onGoals)
        Spacer(Modifier.height(8.dp))
        BigButton("SPELEN!", primary = true, modifier = Modifier.fillMaxWidth(), onClick = onPlay)
        Spacer(Modifier.height(8.dp))
        Text("Veeg opzij: andere baan · omhoog: springen · omlaag: duiken", style = outlined(14.sp, HINT_BLUE))
    }
}

@Composable
private fun ItemCard(item: Item, worn: Boolean, owned: Boolean, affordable: Boolean, onClick: () -> Unit) {
    Column(
        Modifier
            .width(96.dp)
            .background(Color.White, RoundedCornerShape(14.dp))
            .border(3.dp, if (worn) WORN_GREEN else Color.Transparent, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(46.dp)
                .background(Color(item.color or 0xFF000000.toInt()), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            item.icon?.let { Text(it, fontSize = 24.sp) }
        }
        Spacer(Modifier.height(4.dp))
        Text(item.label, style = plain(13.sp, Color.Black), maxLines = 1)
        when {
            worn -> Text("Aan ✔", style = plain(14.sp, WORN_GREEN))
            owned -> Text("Aantrekken", style = plain(12.sp, Color.DarkGray))
            else -> Row(verticalAlignment = Alignment.CenterVertically) {
                CookieIcon(16.dp)
                Spacer(Modifier.width(4.dp))
                Text("${item.price}", style = plain(15.sp, if (affordable) Color.Black else OUCH))
            }
        }
    }
}

// endregion

// region Running

@Composable
private fun RunHud(ui: HudUi) {
    ui.shout?.let { Shout(it, ui) }
    ui.message?.let { Message(it, ui) }
    Column(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.graphicsLayer {
                    // Pop the counter when a cookie is grabbed.
                    val pop = 1f + 0.3f * max(0f, 1f - ui.cookieAge / 0.25f)
                    scaleX = pop
                    scaleY = pop
                    transformOrigin = TransformOrigin(0f, 0.5f)
                },
            ) {
                CookieIcon(36.dp)
                Spacer(Modifier.width(8.dp))
                Text("${ui.cookies}", style = outlined(34.sp))
            }
            Spacer(Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End) {
                Text("Record: ${ui.record}", style = outlined(20.sp))
                Text("${ui.meters} m", style = outlined(20.sp))
            }
        }
        val powers = buildList {
            if (ui.magnetSeconds > 0) add("🧲 ${ui.magnetSeconds}")
            if (ui.hasShield) add("🛡️")
            if (ui.superJumpSeconds > 0) add("👟 ${ui.superJumpSeconds}")
            if (ui.rainSeconds > 0) add("🌧️ ${ui.rainSeconds}")
            if (ui.doubleCookies) add("✨×2")
            if (ui.omaSleepy) add("😴")
        }
        if (powers.isNotEmpty()) Text(powers.joinToString("   "), style = outlined(22.sp))
        if (ui.dangerSeconds > 0 && ui.phase == Phase.RUNNING) {
            Spacer(Modifier.height(8.dp))
            Text(
                "⚠ Pas op! Oma zit achter je! ${ui.dangerSeconds}",
                style = outlined(18.sp),
                modifier = Modifier
                    .background(OUCH.copy(alpha = 0.85f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun Message(text: String, ui: HudUi) {
    Text(
        text,
        style = outlined(
            if (text.startsWith("BONK")) 56.sp else 48.sp,
            if (text.startsWith("SCHILD")) SHIELD_BLUE else OUCH,
        ),
        modifier = Modifier
            .anchoredAt({ ui.messageX }, { ui.messageY })
            .graphicsLayer {
                val age = ui.messageAge
                alpha = (1f - age / MESSAGE_LIFE).coerceIn(0f, 1f)
                val pop = 1f + max(0f, 0.25f - age) * 2f
                scaleX = pop
                scaleY = pop
                translationY = -age * 60f
            },
    )
}

@Composable
private fun Shout(text: String, ui: HudUi) {
    Text(
        text,
        style = plain(18.sp, Color.Black),
        modifier = Modifier
            .anchoredAt({ ui.shoutX }, { ui.shoutY })
            .background(Color.White, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

// endregion

@Composable
private fun GameOverScreen(ui: HudUi, bank: Int, onAgain: () -> Unit, onShop: () -> Unit) {
    Overlay {
        Text("AF!", style = outlined(80.sp, OUCH))
        Text("Oma heeft je te pakken!", style = outlined(26.sp))
        Spacer(Modifier.height(24.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            CookieIcon(40.dp)
            Spacer(Modifier.width(8.dp))
            Text("+${ui.cookies}", style = outlined(40.sp, YELLOW))
        }
        Text("koekjes verdiend", style = outlined(20.sp))
        Spacer(Modifier.height(8.dp))
        Text("${ui.meters} m gerend", style = outlined(20.sp))
        Text("Je hebt nu $bank renkoekjes", style = outlined(20.sp))
        Spacer(Modifier.height(32.dp))
        BigButton("Opnieuw!", primary = true, onClick = onAgain)
        Spacer(Modifier.height(12.dp))
        BigButton("Naar de winkel", primary = false, onClick = onShop)
    }
}

@Composable
private fun BigButton(text: String, primary: Boolean, modifier: Modifier = Modifier.fillMaxWidth(0.75f), onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = if (primary) YELLOW else Color.White),
        shape = RoundedCornerShape(28.dp),
        modifier = modifier.height(64.dp),
        contentPadding = PaddingValues(horizontal = 8.dp),
    ) {
        Text(text, style = plain(24.sp, CHOCOLATE_BROWN), maxLines = 1)
    }
}

@Composable
private fun CookieIcon(size: Dp) {
    Canvas(Modifier.size(size)) {
        val radius = this.size.minDimension / 2f
        drawCircle(COOKIE_BROWN, radius)
        for ((x, y) in CHIPS) drawCircle(CHOCOLATE_BROWN, radius * 0.14f, center + Offset(x * radius, y * radius))
    }
}

private val CHIPS = listOf(-0.35f to -0.3f, 0.3f to -0.1f, -0.1f to 0.4f, 0.4f to 0.4f)

@Composable
private fun Overlay(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.5f))
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        content = content,
    )
}

/**
 * Places the element with its bottom centre at the given pixel position, kept inside the parent.
 * The position is read during placement, so moving it does not recompose.
 */
private fun Modifier.anchoredAt(x: () -> Float, y: () -> Float) = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
    layout(constraints.maxWidth, constraints.maxHeight) {
        val left = (x() - placeable.width / 2f).coerceIn(0f, max(0f, (constraints.maxWidth - placeable.width).toFloat()))
        val top = (y() - placeable.height).coerceIn(0f, max(0f, (constraints.maxHeight - placeable.height).toFloat()))
        placeable.place(left.roundToInt(), top.roundToInt())
    }
}

private fun plain(size: TextUnit, color: Color) = TextStyle(fontSize = size, fontWeight = FontWeight.Bold, color = color)

private fun outlined(size: TextUnit, color: Color = Color.White) = TextStyle(
    fontSize = size,
    fontWeight = FontWeight.Bold,
    color = color,
    textAlign = TextAlign.Center,
    shadow = Shadow(Color.Black.copy(alpha = 0.6f), Offset(3f, 3f), 6f),
)

package net.broodjeaap.momrun.game

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

private val DOUGH = Color(0xFFE0A96D)
private val ICING = Color(0xFFF48FB1)
private val CHOCOLATE = Color(0xFF4E2A14)
private val GOLD = Color(0xFFFFC107)
private val GOLD_DARK = Color(0xFFFF8F00)
private val BROWN_TEXT = Color(0xFF5D3A1A)
private val SPRINKLES = listOf(Color(0xFF64B5F6), Color(0xFFFFF176), Color(0xFF81C784), Color.White, Color(0xFFBA68C8))
private val SPRINKLE_SPOTS = listOf(
    -0.3f to -0.25f, 0.2f to -0.35f, 0.35f to 0.05f, -0.05f to 0.3f, -0.35f to 0.15f, 0.1f to -0.05f, 0.25f to 0.3f,
)
private const val POPUP_NANOS = 900_000_000L
private const val BIG_COOKIE_DP = 210
private const val GOLDEN_DP = 70

private class TapPopup(val text: String, val x: Float, val y: Float, val born: Long, val big: Boolean)

/**
 * Oma's bakery, the cookie clicker: tap the big cookie, catch the golden cookie, and spend bakery
 * cookies on helpers that bake on their own and on power-ups for the next run.
 */
@Composable
fun BakeryScreen(bakery: Bakery, onBack: () -> Unit) {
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
        Text("Oma bakt ${formatRate(bakery.perSecond)} koekjes per seconde", style = label(15.sp))

        CookieArea(bakery)
        Text("Tik op het koekje! Elke tik: +${bakery.tapValue}", style = label(18.sp))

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
        Text("Koop je één keer, werkt voor altijd", style = label(14.sp))
        Spacer(Modifier.height(8.dp))
        for (upgrade in Upgrade.entries) {
            val bought = bakery.has(upgrade)
            ShopRow(
                icon = upgrade.icon,
                title = upgrade.label,
                subtitle = upgrade.description,
                owned = null,
                price = if (bought) null else upgrade.price,
                affordable = !bought && baked >= upgrade.price,
            ) { bakery.buy(upgrade) }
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

/** The big cookie to tap, with flying "+1"s and now and then a golden cookie. */
@Composable
private fun CookieArea(bakery: Bakery) {
    val scope = rememberCoroutineScope()
    val squish = remember { Animatable(1f) }
    val popups = remember { mutableStateListOf<TapPopup>() }
    var now by remember { mutableLongStateOf(0L) }
    /** Where the golden cookie is, as fractions of the area; null while there is none. */
    var golden by remember { mutableStateOf<Offset?>(null) }

    LaunchedEffect(Unit) {
        while (true) withFrameNanos { frame ->
            now = frame
            popups.removeAll { frame - it.born > POPUP_NANOS }
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(Random.nextLong(20_000, 45_000) / bakery.goldenFrequency)
            golden = Offset(0.1f + Random.nextFloat() * 0.6f, 0.05f + Random.nextFloat() * 0.6f)
            delay(7_000)
            golden = null
        }
    }

    val density = LocalDensity.current
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(280.dp),
        contentAlignment = Alignment.Center,
    ) {
        val areaWidth = constraints.maxWidth.toFloat()
        val areaHeight = constraints.maxHeight.toFloat()
        val cookiePx = with(density) { BIG_COOKIE_DP.dp.toPx() }
        val goldenPx = with(density) { GOLDEN_DP.dp.toPx() }

        Canvas(
            Modifier
                .size(BIG_COOKIE_DP.dp)
                .graphicsLayer {
                    scaleX = squish.value
                    scaleY = squish.value
                }
                .pointerInput(Unit) {
                    detectTapGestures { position ->
                        val value = bakery.tap()
                        popups.add(
                            TapPopup(
                                "+$value",
                                (areaWidth - cookiePx) / 2f + position.x,
                                (areaHeight - cookiePx) / 2f + position.y,
                                now,
                                big = false,
                            ),
                        )
                        scope.launch {
                            squish.snapTo(0.9f)
                            squish.animateTo(1f, spring(dampingRatio = 0.35f))
                        }
                    }
                },
        ) { drawBakeryCookie() }

        golden?.let { spot ->
            val left = spot.x * (areaWidth - goldenPx)
            val top = spot.y * (areaHeight - goldenPx)
            Canvas(
                Modifier
                    .align(Alignment.TopStart)
                    .offset { IntOffset(left.roundToInt(), top.roundToInt()) }
                    .size(GOLDEN_DP.dp)
                    .graphicsLayer {
                        rotationZ = sin(now / 150_000_000.0).toFloat() * 20f
                        val pulse = 1f + sin(now / 90_000_000.0).toFloat() * 0.08f
                        scaleX = pulse
                        scaleY = pulse
                    }
                    .clickable {
                        val bonus = bakery.collectGolden()
                        popups.add(TapPopup("+$bonus!", left + goldenPx / 2f, top, now, big = true))
                        golden = null
                    },
            ) { drawGoldenCookie() }
        }

        for (popup in popups) {
            Text(
                popup.text,
                style = TextStyle(
                    fontSize = if (popup.big) 34.sp else 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (popup.big) GOLD_DARK else BROWN_TEXT,
                ),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset {
                        val rise = (now - popup.born) / 1_000_000_000f * 120.dp.toPx()
                        IntOffset(popup.x.roundToInt() - 20.dp.roundToPx(), (popup.y - rise).roundToInt() - 20.dp.roundToPx())
                    }
                    .graphicsLayer { alpha = (1f - (now - popup.born).toFloat() / POPUP_NANOS).coerceIn(0f, 1f) },
            )
        }
    }
}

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

private fun DrawScope.drawGoldenCookie() {
    val radius = size.minDimension / 2f
    drawCircle(GOLD_DARK, radius)
    drawCircle(GOLD, radius * 0.85f)
    for (spot in SPRINKLE_SPOTS.take(4)) {
        drawCircle(CHOCOLATE, radius * 0.1f, center + Offset(spot.first * radius, spot.second * radius))
    }
    drawCircle(Color.White.copy(alpha = 0.7f), radius * 0.15f, center + Offset(-radius * 0.35f, -radius * 0.4f))
}

private fun helperRate(perSecond: Double) = when {
    perSecond < 1.0 -> "1 koekje per ${(1.0 / perSecond).roundToInt()} seconden"
    perSecond == 1.0 -> "1 koekje per seconde"
    else -> "${formatRate(perSecond)} koekjes per seconde"
}

private fun formatCount(count: Long): String = String.format(Locale.forLanguageTag("nl"), "%,d", count)

private fun formatRate(perSecond: Double): String =
    if (perSecond == floor(perSecond)) "${perSecond.toLong()}" else String.format(Locale.forLanguageTag("nl"), "%.1f", perSecond)

private fun label(size: TextUnit) = TextStyle(fontSize = size, color = BROWN_TEXT)

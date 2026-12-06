package net.broodjeaap.momrun

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.edit
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import net.broodjeaap.momrun.game.Bakery
import net.broodjeaap.momrun.game.GameScreen
import net.broodjeaap.momrun.game.GameState
import net.broodjeaap.momrun.game.GameView
import net.broodjeaap.momrun.game.Goals
import net.broodjeaap.momrun.game.Hud
import net.broodjeaap.momrun.game.Wardrobe
import net.broodjeaap.momrun.heroes.HeroesStore
import net.broodjeaap.momrun.ui.theme.MomRunTheme

private const val KEY_RECORD = "record"

class MainActivity : ComponentActivity() {
    private val game = GameState()
    private val hud = Hud()
    private lateinit var wardrobe: Wardrobe
    private lateinit var bakery: Bakery
    private lateinit var heroes: HeroesStore
    private lateinit var goals: Goals
    private lateinit var gameView: GameView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Set before the GL thread starts; from then on only that thread touches the game.
        val prefs = getPreferences(MODE_PRIVATE)
        game.record = prefs.getInt(KEY_RECORD, 0)
        hud.record = game.record
        wardrobe = Wardrobe(prefs)
        bakery = Bakery(prefs)
        heroes = HeroesStore(prefs)
        goals = Goals(prefs, bakery, wardrobe, heroes)
        gameView = GameView(this, game, hud) { wardrobe.outfit }
        enableEdgeToEdge()
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            MomRunTheme {
                GameScreen(gameView, hud, wardrobe, bakery, heroes, goals)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        gameView.onResume()
        // Oma kept baking while the app was closed.
        bakery.resume()
    }

    override fun onPause() {
        super.onPause()
        gameView.pauseGame()
        bakery.tick()
        bakery.save()
        heroes.save()
        getPreferences(MODE_PRIVATE).edit { putInt(KEY_RECORD, hud.record) }
    }
}

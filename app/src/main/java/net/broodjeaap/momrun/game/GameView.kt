package net.broodjeaap.momrun.game

import android.annotation.SuppressLint
import android.content.Context
import android.opengl.GLSurfaceView
import android.view.MotionEvent
import kotlin.math.abs
import kotlin.math.max

/** How far a finger has to move before it counts as a swipe instead of a tap. */
private const val SWIPE_DP = 30f

/**
 * Shows the 3D game and turns touches into swipes. The game itself lives on the GL thread, so
 * input is handed over with [queueEvent].
 */
@SuppressLint("ViewConstructor")
class GameView(context: Context, private val game: GameState, hud: Hud, outfit: () -> Outfit) : GLSurfaceView(context) {
    private val swipeDistance = SWIPE_DP * resources.displayMetrics.density
    private var downX = 0f
    private var downY = 0f
    private var swiped = false

    init {
        setEGLContextClientVersion(2)
        preserveEGLContextOnPause = true
        setRenderer(GameRenderer(game, hud, outfit))
    }

    fun startRun(boosts: Set<Boost>) = queueEvent { game.start(boosts) }

    fun showTitle() = queueEvent { game.toTitle() }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                swiped = false
            }

            MotionEvent.ACTION_MOVE -> if (!swiped) {
                val dx = event.x - downX
                val dy = event.y - downY
                if (max(abs(dx), abs(dy)) >= swipeDistance) {
                    swiped = true
                    val swipe = when {
                        abs(dx) > abs(dy) -> if (dx > 0f) Swipe.RIGHT else Swipe.LEFT
                        dy < 0f -> Swipe.UP
                        else -> Swipe.DOWN
                    }
                    queueEvent { game.input(swipe) }
                }
            }

            MotionEvent.ACTION_UP -> if (!swiped) {
                performClick()
                queueEvent { game.input(Swipe.TAP) }
            }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    /** Pauses the game, then the GL thread. */
    fun pauseGame() {
        queueEvent { game.pause() }
        onPause()
    }
}

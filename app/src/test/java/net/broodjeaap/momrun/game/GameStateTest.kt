package net.broodjeaap.momrun.game

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

/** The run counters the goals are built on. */
class GameStateTest {
    @Test
    fun countsOnlyRealMoves() {
        val game = GameState(Random(1))
        game.start(emptySet())
        game.input(Swipe.LEFT)
        game.input(Swipe.LEFT) // already in the left lane: no switch
        game.input(Swipe.RIGHT)
        assertEquals(2, game.laneSwitches)

        game.input(Swipe.UP)
        game.update(0.016f)
        game.input(Swipe.UP) // in the air: no second jump
        game.update(0.016f)
        assertEquals(1, game.jumps)

        game.input(Swipe.DOWN)
        assertEquals(1, game.rolls)
    }

    @Test
    fun startsEveryRunFromZero() {
        val game = GameState(Random(1))
        game.start(emptySet())
        game.input(Swipe.LEFT)
        game.update(0.5f)
        game.start(emptySet())
        assertEquals(0, game.laneSwitches)
        assertEquals(0f, game.cleanTime)
    }
}

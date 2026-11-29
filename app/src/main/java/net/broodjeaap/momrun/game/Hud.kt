package net.broodjeaap.momrun.game

/**
 * What the Compose overlay shows, published by the GL thread after every frame. Screen
 * positions are in pixels of the game view. [phase] is written last, so once the overlay sees a
 * phase, the other fields are at least as new.
 */
class Hud {
    @Volatile var phase = Phase.TITLE
    @Volatile var runId = 0
    @Volatile var cookies = 0
    @Volatile var record = 0
    @Volatile var meters = 0
    @Volatile var cookieAge = 99f
    @Volatile var dangerTime = 0f
    @Volatile var magnetTime = 0f
    @Volatile var hasShield = false
    @Volatile var superJumpTime = 0f
    @Volatile var rainTime = 0f
    @Volatile var doubleCookies = false
    @Volatile var omaSleepy = false

    @Volatile var message: String? = null
    @Volatile var messageAge = 0f
    @Volatile var messageX = 0f
    @Volatile var messageY = 0f

    @Volatile var shout: String? = null
    @Volatile var shoutX = 0f
    @Volatile var shoutY = 0f
}

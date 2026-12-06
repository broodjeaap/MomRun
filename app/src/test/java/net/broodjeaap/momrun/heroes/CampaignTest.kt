package net.broodjeaap.momrun.heroes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** One building action a day; upgrades make soldiers stronger and more plentiful. */
class CampaignTest {
    @Test
    fun oneBuildingActionPerDay() {
        val campaign = Campaign(seed = 1, level = 1)
        campaign.build(Building.GINGER_HOUSE)
        campaign.build(Building.CHOCO_BARRACKS) // same day: refused
        campaign.upgrade(Building.STALL) // same day: refused
        assertEquals(setOf(Building.STALL, Building.GINGER_HOUSE), campaign.built)
        assertEquals(0, campaign.upgrades[Building.STALL.ordinal])

        campaign.endDay()
        campaign.upgrade(Building.STALL)
        assertEquals(1, campaign.upgrades[Building.STALL.ordinal])
        assertTrue(campaign.builtToday)
    }

    @Test
    fun upgradesStrengthenOnlyTheirSoldiers() {
        val campaign = Campaign(seed = 1, level = 1)
        val before = campaign.weekly(Building.STALL)
        campaign.upgrade(Building.STALL)
        assertEquals(1, campaign.bonusFor(UnitType.MONSTER))
        assertEquals(0, campaign.bonusFor(UnitType.GINGER))
        assertEquals(before * 3 / 2, campaign.weekly(Building.STALL))
    }

    @Test
    fun stopsAtTheTop() {
        val campaign = Campaign(seed = 1, level = 1)
        repeat(MAX_UPGRADE + 3) {
            campaign.upgrade(Building.STALL)
            campaign.endDay()
        }
        assertEquals(MAX_UPGRADE, campaign.upgrades[Building.STALL.ordinal])
    }
}

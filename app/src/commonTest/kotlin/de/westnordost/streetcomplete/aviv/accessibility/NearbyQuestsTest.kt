package de.westnordost.streetcomplete.aviv.accessibility

import de.westnordost.streetcomplete.data.osm.mapdata.LatLon
import de.westnordost.streetcomplete.testutils.QUEST_TYPE
import de.westnordost.streetcomplete.testutils.osmQuest
import de.westnordost.streetcomplete.testutils.pGeom
import kotlin.test.Test
import kotlin.test.assertEquals

class NearbyQuestsTest {

    private val here = LatLon(0.0, 0.0)
    // 0.001° latitude ≈ 111 m
    private fun questAt(id: Long, lat: Double, lon: Double) =
        osmQuest(elementId = id, geometry = pGeom(lat, lon))

    @Test fun `only quests within the radius, nearest first, at most the limit`() {
        val quests = listOf(
            questAt(1, 0.002, 0.0), // ~222 m
            questAt(2, 0.0005, 0.0), // ~56 m
            questAt(3, 0.003, 0.0), // ~334 m: too far
            questAt(4, 0.001, 0.0), // ~111 m
        )
        assertEquals(listOf(2L, 4L, 1L), nearestQuests(quests, here).map { it.key.elementId() })
        assertEquals(listOf(2L, 4L), nearestQuests(quests, here, limit = 2).map { it.key.elementId() })
    }

    @Test fun `distance in whole meters and the quest type's name`() {
        val quest = nearestQuests(listOf(questAt(1, 0.001, 0.0)), here).single()
        assertEquals(111, quest.distanceMeters)
        assertEquals(QUEST_TYPE.name, quest.name)
    }

    @Test fun `direction is from the user to the quest`() {
        fun directionTo(lat: Double, lon: Double) =
            nearestQuests(listOf(questAt(1, lat, lon)), here).single().direction
        assertEquals(CompassDirection.North, directionTo(0.001, 0.0))
        assertEquals(CompassDirection.East, directionTo(0.0, 0.001))
        assertEquals(CompassDirection.SouthWest, directionTo(-0.001, -0.001))
        assertEquals(CompassDirection.NorthWest, directionTo(0.001, -0.001))
    }

    @Test fun `compass direction sectors`() {
        assertEquals(CompassDirection.North, compassDirection(0.0))
        assertEquals(CompassDirection.North, compassDirection(359.0))
        assertEquals(CompassDirection.North, compassDirection(-10.0))
        assertEquals(CompassDirection.NorthEast, compassDirection(22.5))
        assertEquals(CompassDirection.East, compassDirection(90.0))
        assertEquals(CompassDirection.South, compassDirection(180.0))
        assertEquals(CompassDirection.West, compassDirection(-90.0))
        assertEquals(CompassDirection.NorthWest, compassDirection(337.0))
    }

    private fun de.westnordost.streetcomplete.data.quest.QuestKey.elementId(): Long =
        (this as de.westnordost.streetcomplete.data.quest.OsmQuestKey).elementId
}

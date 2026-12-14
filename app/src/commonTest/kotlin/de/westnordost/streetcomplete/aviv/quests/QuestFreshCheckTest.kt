package de.westnordost.streetcomplete.aviv.quests

import de.westnordost.streetcomplete.data.osm.mapdata.ElementType
import de.westnordost.streetcomplete.data.osm.mapdata.MapDataApiClient
import de.westnordost.streetcomplete.data.osm.mapdata.MapDataController
import de.westnordost.streetcomplete.data.osm.mapdata.MapDataUpdates
import de.westnordost.streetcomplete.data.osm.mapdata.MutableMapData
import de.westnordost.streetcomplete.data.osm.osmquests.OsmElementQuestType
import de.westnordost.streetcomplete.data.quest.OsmQuestKey
import de.westnordost.streetcomplete.testutils.node
import de.westnordost.streetcomplete.testutils.way
import dev.mokkery.answering.calls
import dev.mokkery.answering.returns
import dev.mokkery.answering.throws
import dev.mokkery.every
import dev.mokkery.everySuspend
import dev.mokkery.matcher.any
import dev.mokkery.mock
import dev.mokkery.verify
import dev.mokkery.verify.VerifyMode.Companion.not
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

class QuestFreshCheckTest {
    private lateinit var api: MapDataApiClient
    private lateinit var mapDataController: MapDataController
    private lateinit var questType: OsmElementQuestType<*>
    private lateinit var check: QuestFreshCheck
    private val stored = mutableListOf<MapDataUpdates>()

    private val key = OsmQuestKey(ElementType.WAY, 1, "Sidewalks")
    private val nodes = listOf(node(1), node(2))
    private val fresh = way(1, nodes = listOf(1, 2), tags = mapOf("surface" to "asphalt"))

    @BeforeTest fun setUp() {
        api = mock()
        mapDataController = mock()
        questType = mock()
        every { mapDataController.updateAll(any()) } calls { (updates: MapDataUpdates) -> stored += updates }
        check = QuestFreshCheck(api, mapDataController, timeout = 200.milliseconds)
    }

    @Test fun `stores the latest way with its nodes and opens the form`(): Unit = runBlocking {
        everySuspend { api.getWayComplete(1) } returns MutableMapData(nodes, listOf(fresh))
        every { questType.isApplicableTo(any()) } returns true

        assertTrue(check.check(key, questType))

        assertEquals((nodes + fresh).toSet(), stored.single().updated.toSet())
        assertEquals(QuestFreshCheck.State.Idle, check.state.value)
    }

    @Test fun `answered by someone else is not opened`(): Unit = runBlocking {
        everySuspend { api.getWayComplete(1) } returns MutableMapData(nodes, listOf(fresh))
        every { questType.isApplicableTo(any()) } returns false

        assertFalse(check.check(key, questType))

        assertEquals(1, stored.size) // the pin goes away
        assertEquals(QuestFreshCheck.State.AlreadyAnswered, check.state.value)
        check.dismiss()
        assertEquals(QuestFreshCheck.State.Idle, check.state.value)
    }

    @Test fun `offline opens the form with the local data`(): Unit = runBlocking {
        everySuspend { api.getWayComplete(1) } throws RuntimeException("offline")

        assertTrue(check.check(key, questType))

        verify(not) { mapDataController.updateAll(any()) }
        assertEquals(QuestFreshCheck.State.Idle, check.state.value)
    }

    @Test fun `too slow opens the form with the local data`(): Unit = runBlocking {
        everySuspend { api.getWayComplete(1) } calls { awaitCancellation() }

        assertTrue(check.check(key, questType))
        assertEquals(QuestFreshCheck.State.Idle, check.state.value)
    }
}

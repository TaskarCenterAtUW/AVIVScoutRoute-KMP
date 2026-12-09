package de.westnordost.streetcomplete.aviv.accessibility

import de.westnordost.streetcomplete.data.osm.mapdata.LatLon
import de.westnordost.streetcomplete.data.quest.Quest
import de.westnordost.streetcomplete.data.quest.QuestKey
import de.westnordost.streetcomplete.util.math.distanceTo
import de.westnordost.streetcomplete.util.math.initialBearingTo
import kotlin.math.roundToInt

/** As the old app's screen reader mode: quests up to this far away are listed… */
const val NEARBY_QUESTS_RADIUS_METERS = 250.0
/** …at most this many, nearest first */
const val NEARBY_QUESTS_LIMIT = 5

enum class CompassDirection { North, NorthEast, East, SouthEast, South, SouthWest, West, NorthWest }

data class NearbyQuest(
    val key: QuestKey,
    /** the quest type's name, as in Manage Quests (e.g. "Sidewalks") */
    val name: String,
    val distanceMeters: Int,
    /** where the quest is, seen from the user */
    val direction: CompassDirection,
)

/** The quests the screen reader mode lists for a user at [position].
 *
 *  Unlike the old app, whose direction was the user's own heading (the same for every quest), the
 *  direction is the one from the user to the quest. */
fun nearestQuests(
    quests: Collection<Quest>,
    position: LatLon,
    radiusMeters: Double = NEARBY_QUESTS_RADIUS_METERS,
    limit: Int = NEARBY_QUESTS_LIMIT,
): List<NearbyQuest> =
    quests.asSequence()
        .map { it to position.distanceTo(it.position) }
        .filter { (_, distance) -> distance <= radiusMeters }
        .sortedBy { (_, distance) -> distance }
        .take(limit)
        .map { (quest, distance) ->
            NearbyQuest(
                key = quest.key,
                name = quest.type.name,
                distanceMeters = distance.roundToInt(),
                direction = compassDirection(position.initialBearingTo(quest.position)),
            )
        }
        .toList()

/** [bearing] in degrees clockwise from north (any range) as one of 8 compass directions */
fun compassDirection(bearing: Double): CompassDirection {
    val normalized = ((bearing % 360) + 360) % 360
    val sector = ((normalized + 22.5) / 45).toInt() % 8
    return CompassDirection.entries[sector]
}

package de.westnordost.streetcomplete.aviv

import de.westnordost.streetcomplete.aviv.longform.AddLongForm
import de.westnordost.streetcomplete.aviv.longform.LongFormResponse
import de.westnordost.streetcomplete.aviv.longform.SPIKE_LONG_FORM
import de.westnordost.streetcomplete.aviv.workspace.DEFAULT_RECENCY_PERIOD_DAYS
import de.westnordost.streetcomplete.aviv.workspace.WorkspaceDetailsStore
import de.westnordost.streetcomplete.aviv.workspace.WorkspaceRef
import de.westnordost.streetcomplete.aviv.workspace.parseLongForm
import de.westnordost.streetcomplete.data.elementfilter.toElementFilterExpression
import de.westnordost.streetcomplete.data.quest.QuestTypeRegistry
import de.westnordost.streetcomplete.util.logs.Log

/** The quest types of AVIV ScoutRoute, used instead of upstream's questTypeRegistry: no upstream
 *  quests (not even note quests, like the old app), only the long form of the current
 *  [workspace], one quest type per element type. Each workspace has its own process (the app
 *  restarts when switching), so this is built once at start. */
fun avivQuestTypeRegistry(workspace: WorkspaceRef?, detailsStore: WorkspaceDetailsStore): QuestTypeRegistry {
    // TODO PHASE 2: remove once the app shell requires a workspace before showing the map
    if (workspace == null) return longFormQuestTypeRegistry(SPIKE_LONG_FORM)

    val longForm = try {
        detailsStore.get(workspace)?.parseLongForm()
    } catch (e: Exception) {
        Log.w(TAG, "Long form of workspace $workspace is invalid", e)
        null
    }
    if (longForm == null) Log.w(TAG, "No long form for workspace $workspace")
    return longFormQuestTypeRegistry(longForm)
}

/** One quest type per element type of [longForm]. Element types without a name, with an invalid
 *  quest query or a duplicate name are skipped (a broken workspace configuration must not crash
 *  the app). */
fun longFormQuestTypeRegistry(longForm: LongFormResponse?): QuestTypeRegistry {
    if (longForm == null) return QuestTypeRegistry(emptyList())
    val recencyPeriodInDays = longForm.recencyPeriodInDays ?: DEFAULT_RECENCY_PERIOD_DAYS
    val names = HashSet<String>()
    val questTypes = longForm.elements.filter { element ->
        val name = element.elementType
        val query = element.questQuery
        when {
            name.isNullOrBlank() || query.isNullOrBlank() -> {
                Log.w(TAG, "Skipping element type without name or query: $name")
                false
            }
            !names.add(name) -> {
                Log.w(TAG, "Skipping duplicate element type $name")
                false
            }
            !isValidQuery(query) -> {
                Log.w(TAG, "Skipping element type $name: invalid quest query \"$query\"")
                false
            }
            else -> true
        }
    }.map { AddLongForm(it, recencyPeriodInDays, longForm.customIcons) }

    // ordinals: only used to store and order quest types locally, names identify them in edits
    return QuestTypeRegistry(questTypes.mapIndexed { index, questType -> (index + 1) to questType })
}

private fun isValidQuery(query: String): Boolean =
    try {
        query.toElementFilterExpression()
        true
    } catch (e: Exception) {
        false
    }

private const val TAG = "AvivQuestTypes"

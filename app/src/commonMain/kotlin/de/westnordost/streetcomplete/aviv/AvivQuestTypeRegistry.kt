package de.westnordost.streetcomplete.aviv

import de.westnordost.streetcomplete.aviv.longform.AddLongForm
import de.westnordost.streetcomplete.aviv.longform.SPIKE_LONG_FORM
import de.westnordost.streetcomplete.data.quest.QuestTypeRegistry

/** The quest types of AVIV ScoutRoute, used instead of upstream's [questTypeRegistry]
 *  [de.westnordost.streetcomplete.quests.questTypeRegistry]: no upstream quests (not even note
 *  quests, like the old app), only workspace long forms.
 *
 *  TODO PHASE 2/3: build the long-form quest types from the selected workspace's schema instead
 *  of the hard-coded spike schema. */
fun avivQuestTypeRegistry(): QuestTypeRegistry = QuestTypeRegistry(
    listOf(
        1000 to AddLongForm(
            SPIKE_LONG_FORM.elements.single(),
            SPIKE_LONG_FORM.recencyPeriodInDays ?: 365,
            SPIKE_LONG_FORM.customIcons,
        ),
    )
)

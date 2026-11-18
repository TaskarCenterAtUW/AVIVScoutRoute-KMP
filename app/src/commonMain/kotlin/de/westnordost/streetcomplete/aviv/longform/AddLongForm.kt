package de.westnordost.streetcomplete.aviv.longform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import de.westnordost.streetcomplete.aviv.icons.HasCustomPinIcon
import de.westnordost.streetcomplete.data.elementfilter.toElementFilterExpression
import de.westnordost.streetcomplete.data.meta.CountryInfo
import de.westnordost.streetcomplete.data.osm.geometry.ElementGeometry
import de.westnordost.streetcomplete.data.osm.mapdata.Element
import de.westnordost.streetcomplete.data.osm.mapdata.MapDataWithGeometry
import de.westnordost.streetcomplete.data.osm.mapdata.filter
import de.westnordost.streetcomplete.data.osm.osmquests.Answer
import de.westnordost.streetcomplete.data.osm.osmquests.OsmElementQuestType
import de.westnordost.streetcomplete.data.osm.osmquests.QuestAction
import de.westnordost.streetcomplete.data.user.achievements.EditTypeAchievement.PEDESTRIAN
import de.westnordost.streetcomplete.osm.Tags
import de.westnordost.streetcomplete.resources.*
import de.westnordost.streetcomplete.ui.common.quest.QuestForm
import de.westnordost.streetcomplete.ui.util.rememberSerializable
import de.westnordost.streetcomplete.util.ktx.nowAsEpochMilliseconds
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource

private const val MILLIS_PER_DAY = 24L * 60 * 60 * 1000

/** One workspace long-form quest type per `element_type` of the workspace schema. Replaces the
 *  old app's `AddGenericLong` + `AddGenericLongForm` + `ALongForm` + `LongFormAdapter`.
 *
 *  PHASE 0 SPIKE: not yet done here: photos / choice follow-ups, remote images
 *  (`quest_image_url`, choice `image_url`), custom icons outside of map pins, multi-select,
 *  analytics, translated error strings. */
class AddLongForm(
    private val schema: LongFormElement,
    private val recencyPeriodInDays: Int,
    customIcons: List<CustomIcon> = emptyList(),
) : OsmElementQuestType<LongFormAnswer>, HasCustomPinIcon {

    private val questions = schema.questions
    private val filter by lazy { schema.questQuery!!.toElementFilterExpression() }

    override val name: String = schema.elementType!!
    override val changesetComment = "Changes to ${schema.elementType}"
    override val wikiLink = "Key:${schema.elementType?.lowercase()}"
    override val achievements = listOf(PEDESTRIAN)

    /* Same order as the old app: element_type_icon names a built-in "quest_<name>" drawable, or
       else a workspace custom icon of type "quest". Without element_type_icon, a few known
       element types have a built-in icon. */
    private val builtInIcon: DrawableResource? =
        schema.elementTypeIcon?.let { Res.allDrawableResources["quest_$it"] }

    override val icon: DrawableResource = builtInIcon ?: when (schema.elementType?.lowercase()) {
        "kerb" -> Res.drawable.quest_kerb_type
        "crossings" -> Res.drawable.quest_pedestrian_crossing
        "sidewalks" -> Res.drawable.quest_sidewalk
        else -> Res.drawable.quest_notes
    }

    // TODO port (F8): also show the custom icon in the form header, edit history, statistics
    override val customPinIconUrl: String? =
        if (builtInIcon != null) {
            null
        } else {
            schema.elementTypeIcon?.let { name ->
                customIcons.firstOrNull { it.name == name && it.type == "quest" }?.url
            }
        }

    // like the old app: two element types have an upstream title, all others the curb title
    override val title: StringResource = when (schema.elementType?.lowercase()) {
        "sidewalks" -> Res.string.quest_sidewalk_title
        "crossings" -> Res.string.quest_crossing_title2
        else -> Res.string.aviv_quest_kerb_title
    }

    override fun getApplicableElements(mapData: MapDataWithGeometry): Iterable<Element> =
        mapData.filter(filter).filter { isApplicableTo(it) }.asIterable()

    override fun isApplicableTo(element: Element): Boolean {
        if (!filter.matches(element)) return false
        if (questions.hasUnansweredQuestions(element.tags)) return true
        // all applicable questions are answered: resurface for a recheck once the element's own
        // last-edited timestamp is older than the workspace's recency period
        val ageInMillis = nowAsEpochMilliseconds() - element.timestampEdited
        return ageInMillis >= recencyPeriodInDays * MILLIS_PER_DAY
    }

    override fun getHighlightedElements(element: Element, mapData: MapDataWithGeometry) =
        mapData.filter(filter)

    @Composable
    override fun Form(
        on: (QuestAction<LongFormAnswer>) -> Unit,
        element: Element,
        geometry: ElementGeometry,
        countryInfo: CountryInfo,
    ) {
        val seeded = remember(element) { questions.seedAnswers(element.tags) }
        var answers by rememberSerializable(element.id) { mutableStateOf(seeded) }
        val changes = questions.tagChanges(seeded, answers)

        QuestForm(
            on = on,
            isComplete = changes.isNotEmpty() && !questions.hasErrors(answers),
            hasChanges = answers != seeded,
            onClickOk = { on(Answer(LongFormAnswer(changes))) },
        ) {
            LongFormContent(
                questions = questions,
                answers = answers,
                onAnswersChange = { answers = it },
            )
        }
    }

    override fun applyAnswerTo(
        answer: LongFormAnswer,
        tags: Tags,
        geometry: ElementGeometry,
        timestampEdited: Long,
    ) {
        for ((key, value) in answer.tagChanges) {
            if (value == null) tags.remove(key) else tags[key] = value
        }
    }
}

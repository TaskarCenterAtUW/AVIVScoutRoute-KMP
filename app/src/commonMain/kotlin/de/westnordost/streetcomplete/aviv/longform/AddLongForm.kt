package de.westnordost.streetcomplete.aviv.longform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import de.westnordost.streetcomplete.aviv.telemetry.AvivTelemetry
import de.westnordost.streetcomplete.aviv.multiselect.MultiSelectController
import de.westnordost.streetcomplete.resources.aviv_multi_select_form_title
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.LocalContentColor
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.AnnotatedString
import de.westnordost.streetcomplete.data.osm.osmquests.Action
import de.westnordost.streetcomplete.ui.common.dialogs.ConfirmDiscardDialog
import de.westnordost.streetcomplete.ui.common.dialogs.ConfirmationDialog
import org.jetbrains.compose.resources.painterResource
import de.westnordost.streetcomplete.aviv.photos.rememberPhotoCapture
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import org.koin.compose.koinInject
import org.koin.core.qualifier.named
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
import de.westnordost.streetcomplete.ui.common.ToastPopup
import de.westnordost.streetcomplete.ui.common.quest.QuestForm
import de.westnordost.streetcomplete.ui.util.rememberSerializable
import de.westnordost.streetcomplete.util.ktx.nowAsEpochMilliseconds
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.dp

private const val MILLIS_PER_DAY = 24L * 60 * 60 * 1000

/** One workspace long-form quest type per `element_type` of the workspace schema. Replaces the
 *  old app's `AddGenericLong` + `AddGenericLongForm` + `ALongForm` + `LongFormAdapter`.
 *
 *  In multi-select (see MultiSelectController), the form is answered once for all selected
 *  elements: it starts empty instead of with one element's values.
 *
 *  Not yet: taking photos for choice follow-ups (F5), analytics. */
class AddLongForm(
    private val schema: LongFormElement,
    private val recencyPeriodInDays: Int,
    customIcons: List<CustomIcon> = emptyList(),
) : OsmElementQuestType<LongFormAnswer>, HasCustomPinIcon {

    private val questions = schema.questions

    /** The title of the question that sets [tag] (for showing a tag conflict), or null */
    fun questionTitle(tag: String): String? =
        questions.firstOrNull { it.tag == tag }?.title?.takeIf { it.isNotBlank() }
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

    // shown wherever the quest type's icon is (F8): pins, selected pin, edit history, quest lists,
    // conflict sheet, "quest solved" animation (see customPinIconUrlOf). Form header/statistics: hidden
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

    // no getHighlightedElements: the other elements of this type around the one being answered
    // (pink lines) only cluttered the map (user, 2026-12-14)

    @Composable
    override fun Form(
        on: (QuestAction<LongFormAnswer>) -> Unit,
        element: Element,
        geometry: ElementGeometry,
        countryInfo: CountryInfo,
    ) {
        // multi-select (old app): one answer for all selected elements, so nothing is pre-filled
        // from this one, and no recheck of an unchanged answer (see tagChanges)
        val multiSelect: MultiSelectController = koinInject()
        val multiSelection = remember(element) {
            multiSelect.selection.value?.takeIf { multiSelect.isFormOpen && it.contains(element.type, element.id) }
        }
        val isMulti = multiSelection != null
        // pins can still be added and removed while the form is open
        val liveSelection by multiSelect.selection.collectAsState()
        val selectedCount = liveSelection?.quests?.size ?: multiSelection?.quests?.size ?: 0
        val seedTags = if (isMulti) emptyMap() else element.tags
        val seeded = remember(element) { questions.seedAnswers(seedTags) }
        var answers by rememberSerializable(element.id) { mutableStateOf(seeded) }
        val initialPhotoState = remember(element) { initialPhotoState(seedTags) }
        var photoState by rememberSerializable(element.id) { mutableStateOf(initialPhotoState) }
        var toast by remember { mutableStateOf<StringResource?>(null) }
        var confirmHide by remember { mutableStateOf(false) }
        var confirmDiscard by remember { mutableStateOf(false) }
        val hasErrors = questions.hasErrors(answers)
        // whether the user changed anything that a submit would apply (asks before discarding):
        // not the raw state, which differs e.g. after selecting and deselecting a choice
        val hasChanges = questions.tagChanges(seeded, answers, recheckEnabled = false).isNotEmpty() ||
            photoState != initialPhotoState
        // what a submit would apply now; nothing → submit button disabled (incl. the recheck, see tagChanges)
        val pendingChanges = questions.tagChanges(seeded, answers, recheckEnabled = !isMulti) +
            computePhotoSubmission(questions, answers, photoState, seedTags).tagChanges

        val photosDir: Path = koinInject(named("avivPhotosDir"))
        val fileSystem: FileSystem = koinInject()
        fun deletePhoto(fileName: String?) {
            if (fileName != null) fileSystem.delete(Path(photosDir, fileName), mustExist = false)
        }
        fun apply(transition: PhotoTransition) {
            deletePhoto(transition.fileToDelete)
            photoState = transition.state
        }
        val takePhoto = rememberPhotoCapture(position = geometry.center) { photo ->
            apply(photoState.afterPhotoCaptured(photo))
        }
        val onAction = on
        // closing without submitting: a photo taken in this form belongs to nobody
        val on: (QuestAction<LongFormAnswer>) -> Unit = { action ->
            if (action !is Answer<*>) deletePhoto((photoState.attachment as? PhotoAttachment.Pending)?.photo?.fileName)
            on(action)
        }

        // like the old app: no floating OK button, but a submit button below the questions;
        // title, subtitle and the hide + close buttons in the header as in the old app
        QuestForm(
            on = on,
            answers = emptyList(),
            title = if (multiSelection != null) {
                stringResource(Res.string.aviv_multi_select_form_title, schema.elementType.orEmpty(), selectedCount)
            } else {
                longFormTitle(element)
            },
            subtitle = if (isMulti) null else longFormSubtitle(element)?.let { AnnotatedString(it) },
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            showOtherAnswers = false,
            hasChanges = hasChanges,
            headerActions = {
                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colors.secondary) {
                    // hiding is for one quest; in multi-select it would be unclear which
                    if (!isMulti) {
                        IconButton(onClick = { confirmHide = true }) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_aviv_visibility_off_24),
                                contentDescription = stringResource(Res.string.aviv_hide_quest),
                            )
                        }
                    }
                    IconButton(onClick = {
                        if (hasChanges) confirmDiscard = true else on(Action.Dismiss)
                    }) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_aviv_close_24),
                            contentDescription = stringResource(Res.string.aviv_action_close),
                        )
                    }
                }
            },
        ) {
            LongFormContent(
                questions = questions,
                answers = answers,
                onAnswersChange = { answers = it },
                hasErrors = hasErrors,
                canSubmit = pendingChanges.isNotEmpty(),
                onClickSubmit = {
                    val photo = computePhotoSubmission(questions, answers, photoState, seedTags)
                    // an orphaned photo (no selected choice asks for it any more) is discarded
                    // whether anything is submitted or not
                    photo.transition?.let { apply(it) }
                    val changes = questions.tagChanges(seeded, answers, recheckEnabled = !isMulti) + photo.tagChanges
                    when {
                        hasErrors -> toast = Res.string.aviv_long_form_fix_errors
                        changes.isEmpty() -> toast = Res.string.aviv_long_form_no_changes
                        multiSelection != null -> {
                            // an edit for each selected element; the photo stays (it is used)
                            multiSelect.submit(this@AddLongForm, LongFormAnswer(changes), multiSelect.selection.value ?: multiSelection)
                            onAction(Action.Dismiss)
                        }
                        else -> on(Answer(LongFormAnswer(changes)))
                    }
                },
                photoAttachment = photoState.attachment,
                onTakePhoto = {
                    try {
                        takePhoto()
                    } catch (e: Exception) {
                        toast = Res.string.aviv_photo_no_camera
                    }
                },
                onRemovePhoto = { apply(photoState.afterPhotoDeleted()) },
                onUndoPhotoRemoval = { photoState = photoState.afterPhotoUndoRemoval() },
            )
        }
        toast?.let { ToastPopup(onDismissRequest = { toast = null }, text = stringResource(it)) }
        if (confirmHide) {
            ConfirmationDialog(
                onDismissRequest = { confirmHide = false },
                onConfirmed = { on(Action.HideQuest) },
                text = { Text(stringResource(Res.string.aviv_confirmation_hide_quest)) },
                confirmButtonText = stringResource(Res.string.aviv_confirmation_hide_quest_yes),
                cancelButtonText = stringResource(Res.string.short_no_answer_on_button),
            )
        }
        if (confirmDiscard) {
            ConfirmDiscardDialog(
                onDismissRequest = { confirmDiscard = false },
                onConfirmed = { on(Action.Dismiss) },
            )
        }
    }

    /** like the old app: "Sidewalks — Way #6" (the element type alone doesn't tell apart several
     *  quests of the same type) */
    private fun longFormTitle(element: Element): String {
        val type = element.type.name.lowercase().replaceFirstChar { it.uppercase() }
        return "${schema.elementType} — $type #${element.id}"
    }

    /** like the old app: the name and the intersection, if the element has them */
    private fun longFormSubtitle(element: Element): String? =
        listOfNotNull(
            element.tags["name"]?.let { "Name : $it" },
            element.tags["ext:intersection_at"]?.let { "Intersection : $it" },
        ).joinToString("\n").ifEmpty { null }

    override fun applyAnswerTo(
        answer: LongFormAnswer,
        tags: Tags,
        geometry: ElementGeometry,
        timestampEdited: Long,
    ) {
        for ((key, value) in answer.tagChanges) {
            if (value == null) tags.remove(key) else tags[key] = value
        }
        // called once per answered element (also per element of a multi-select)
        schema.elementType?.let { AvivTelemetry.questAnswered(it) }
    }
}

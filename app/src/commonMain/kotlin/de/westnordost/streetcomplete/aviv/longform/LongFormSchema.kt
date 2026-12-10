package de.westnordost.streetcomplete.aviv.longform

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonTransformingSerializer

/* The workspace long-form schema (same JSON as the old app's `sidewalk_long_form.data` models).
 *
 * Unlike the old models, these are immutable: the user's in-progress answers live in a separate
 * [LongFormAnswers] map held as Compose state, so one element's answers can never leak into the
 * next element through shared, mutated schema instances. */

/** Same config the old app (WorkspaceViewModel) decodes workspace long forms with. */
val longFormJson = Json { ignoreUnknownKeys = true }

@Serializable
data class LongFormResponse(
    val version: String? = null,
    @SerialName("recency_period") val recencyPeriodInDays: Int? = null,
    val elements: List<LongFormElement> = emptyList(),
    @SerialName("custom-icons") val customIcons: List<CustomIcon> = emptyList(),
    /** what can be added with "Add new feature" from the long-press menu (F11) */
    @SerialName("feature-presets") val featurePresets: List<FeaturePreset> = emptyList(),
)

/** A kind of feature that can be added as a new node with [tags]. [icon] names a built-in preset
 *  drawable (e.g. "preset_temaki_bench") or a [CustomIcon] of type "feature-preset". */
@Serializable
data class FeaturePreset(
    val name: String,
    val icon: String? = null,
    val tags: Map<String, String> = emptyMap(),
)

/** A workspace-defined icon downloaded from [url]. [type] is "quest" (for an element's
 *  `element_type_icon`) or "feature-preset". */
@Serializable
data class CustomIcon(
    val name: String,
    val url: String,
    val type: String? = null,
)

@Serializable
data class LongFormElement(
    @SerialName("element_type") val elementType: String? = null,
    @SerialName("element_type_icon") val elementTypeIcon: String? = null,
    @SerialName("quest_query") val questQuery: String? = null,
    @SerialName("quests") val questions: List<LongFormQuestion> = emptyList(),
)

@Serializable
data class LongFormQuestion(
    @SerialName("quest_id") val id: Int,
    @SerialName("quest_type") val type: String? = null,
    @SerialName("quest_tag") val tag: String? = null,
    @SerialName("quest_title") val title: String? = null,
    @SerialName("quest_description") val description: String? = null,
    @SerialName("quest_image_url") val imageUrl: String? = null,
    @SerialName("quest_answer_choices") val choices: List<LongFormChoice> = emptyList(),
    @SerialName("quest_answer_dependency")
    @Serializable(with = DependenciesSerializer::class)
    val dependencies: List<LongFormDependency> = emptyList(),
    @SerialName("quest_answer_validation") val validation: LongFormValidation? = null,
    /** AutoCapture only: PointNMap attribute key (e.g. "ac_width") → OSM tag to write */
    @SerialName("auto_capture_attributes") val autoCaptureAttributes: Map<String, String> = emptyMap(),
) {
    val kind: LongFormQuestionKind get() = when (type) {
        "ExclusiveChoice" -> LongFormQuestionKind.ExclusiveChoice
        "MultipleChoice" -> LongFormQuestionKind.MultipleChoice
        "Numeric" -> LongFormQuestionKind.Numeric
        "TextEntry" -> LongFormQuestionKind.TextEntry
        "AutoCapture" -> LongFormQuestionKind.AutoCapture
        else -> LongFormQuestionKind.Unknown
    }
}

enum class LongFormQuestionKind { ExclusiveChoice, MultipleChoice, Numeric, TextEntry, AutoCapture, Unknown }

@Serializable
data class LongFormChoice(
    val value: String? = null,
    @SerialName("choice_text") val text: String? = null,
    @SerialName("image_url") val imageUrl: String? = null,
    @SerialName("choice_follow_up") val followUp: String? = null,
)

@Serializable
data class LongFormDependency(
    @SerialName("question_id") val questionId: Int? = null,
    @SerialName("required_value")
    @Serializable(with = RequiredValuesSerializer::class)
    val requiredValues: List<String>? = null,
)

@Serializable
data class LongFormValidation(
    val min: Int? = null,
    val max: Int? = null,
)

/** `quest_answer_dependency` comes either as one object or as an array of them. */
object DependenciesSerializer : JsonTransformingSerializer<List<LongFormDependency>>(
    ListSerializer(LongFormDependency.serializer())
) {
    override fun transformDeserialize(element: JsonElement): JsonElement = when (element) {
        is JsonArray -> element
        JsonNull -> JsonArray(emptyList())
        else -> JsonArray(listOf(element))
    }
}

/** `required_value` comes either as one value or as an array, and values may be unquoted
 *  (e.g. numbers or booleans). All are read as strings. */
object RequiredValuesSerializer : JsonTransformingSerializer<List<String>>(
    ListSerializer(String.serializer())
) {
    override fun transformDeserialize(element: JsonElement): JsonElement {
        val items = if (element is JsonArray) element else listOf(element)
        return JsonArray(items.map { JsonPrimitive((it as JsonPrimitive).content) })
    }
}

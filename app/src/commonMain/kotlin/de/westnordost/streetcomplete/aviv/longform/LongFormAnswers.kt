package de.westnordost.streetcomplete.aviv.longform

import kotlinx.serialization.Serializable

/** The user's answers in an open long form: question id → answer values. A choice question
 *  holds the selected choice values, a numeric or text question holds one raw string. A missing
 *  or empty entry means "unanswered". */
typealias LongFormAnswers = Map<Int, List<String>>

/** What a long-form submit applies to the element: tag key → new value, or null to remove it. */
@Serializable
data class LongFormAnswer(val tagChanges: Map<String, String?>)

private const val MULTI_VALUE_SEPARATOR = ";"

/** The answers already present on an element with [tags], so the form opens pre-filled. */
fun List<LongFormQuestion>.seedAnswers(tags: Map<String, String>): LongFormAnswers =
    // AutoCapture always starts with no captures (as in the iOS app)
    filter { it.kind != LongFormQuestionKind.AutoCapture }.mapNotNull { question ->
        val value = question.tag?.let { tags[it] } ?: return@mapNotNull null
        val values = if (question.kind == LongFormQuestionKind.MultipleChoice) {
            value.split(MULTI_VALUE_SEPARATOR)
        } else {
            listOf(value)
        }
        question.id to values
    }.toMap()

/** Ids of the questions whose `quest_answer_dependency` is satisfied by [answers].
 *
 *  A dependency on a question that doesn't exist is ignored (same as the old app). A dependency
 *  on a question that is itself hidden counts as unsatisfied, so hiding cascades down a chain of
 *  dependent questions. */
fun List<LongFormQuestion>.visibleQuestionIds(answers: LongFormAnswers): Set<Int> {
    val ids = mapTo(HashSet()) { it.id }
    var visible: Set<Int> = ids
    // a fixed point: dependencies may point forward or backward in the list
    repeat(size + 1) {
        val next = filterTo(ArrayList()) { question ->
            question.dependencies.all { dependency ->
                val required = dependency.requiredValues ?: return@all true
                val otherId = dependency.questionId ?: return@all true
                if (otherId !in ids) return@all true
                if (otherId !in visible) return@all false
                answers[otherId].orEmpty().any { it in required }
            }
        }.mapTo(HashSet()) { it.id }
        if (next == visible) return visible
        visible = next
    }
    return visible
}

enum class NumericError { NotANumber, TooSmall, TooLarge }

/** The validation error of a numeric [raw] input, or null if it is valid or empty. As in the old
 *  app, the minimum defaults to 0. */
fun LongFormQuestion.numericError(raw: String?): NumericError? {
    if (raw.isNullOrBlank()) return null
    val number = raw.trim().toDoubleOrNull() ?: return NumericError.NotANumber
    if (number < (validation?.min ?: 0)) return NumericError.TooSmall
    val max = validation?.max
    if (max != null && number > max) return NumericError.TooLarge
    return null
}

/** Whether any visible numeric question currently has an invalid input, which blocks submit. */
fun List<LongFormQuestion>.hasErrors(answers: LongFormAnswers): Boolean {
    val visible = visibleQuestionIds(answers)
    return any { it.id in visible && it.kind == LongFormQuestionKind.Numeric &&
        it.numericError(answers[it.id]?.firstOrNull()) != null }
}

/** The tag changes a submit should apply, given the answers the form was opened with
 *  ([seeded]) and the current ones ([current]). Ports the old `computeLongFormSubmission`
 *  (without the photo part):
 *
 *  - Only questions whose answer differs from the seeded one are submitted (multiple-choice
 *    values compare as sets). Clearing an answer removes the tag.
 *  - A question hidden by its dependency counts as cleared, so a stale value from before is
 *    removed. Its typed input stays in [current], so un-hiding it again before submitting
 *    restores it.
 *  - **Recheck:** if nothing changed but every visible question already had an answer (the
 *    element was resurfaced only because of the recency period), all those answers are
 *    resubmitted unchanged, so the edit bumps the element's timestamp. Off in multi-select.
 *
 *  - **AutoCapture** (iOS app's `handleAutoCaptureTags`): each OSM tag gets its values of all
 *    captures, comma separated, and `ext:autoCapture:ignored=no`. Without captures, on a device
 *    that can capture, `ext:autoCapture:ignored=yes` is added to an otherwise non-empty submit
 *    (it never makes an edit on its own).
 *
 *  An empty result means there is nothing to submit. */
fun List<LongFormQuestion>.tagChanges(
    seeded: LongFormAnswers,
    current: LongFormAnswers,
    recheckEnabled: Boolean = true,
    autoCaptureSupported: Boolean = isAutoCaptureSupported,
): Map<String, String?> {
    val changes = choiceTagChanges(seeded, current, recheckEnabled)
    val visible = visibleQuestionIds(current)
    val autoCaptureQuestions = filter { it.kind == LongFormQuestionKind.AutoCapture && it.id in visible }
    if (autoCaptureQuestions.isEmpty()) return changes

    val captures = autoCaptureQuestions.flatMap { current[it.id].orEmpty() }.map { decodeCapture(it) }
    val valuesByTag = LinkedHashMap<String, MutableList<String>>()
    for (capture in captures) {
        for ((tag, value) in capture) valuesByTag.getOrPut(tag) { ArrayList() }.add(value)
    }
    return when {
        valuesByTag.isNotEmpty() ->
            changes + valuesByTag.mapValues { it.value.joinToString(",") } + (AUTO_CAPTURE_IGNORED_TAG to "no")
        autoCaptureSupported && changes.isNotEmpty() ->
            changes + (AUTO_CAPTURE_IGNORED_TAG to "yes")
        else -> changes
    }
}

private fun List<LongFormQuestion>.choiceTagChanges(
    seeded: LongFormAnswers,
    current: LongFormAnswers,
    recheckEnabled: Boolean,
): Map<String, String?> {
    val visible = visibleQuestionIds(current)
    val answerable = filter {
        it.tag != null && it.kind != LongFormQuestionKind.Unknown && it.kind != LongFormQuestionKind.AutoCapture
    }

    fun valueOf(question: LongFormQuestion, answers: LongFormAnswers): String? =
        answers[question.id].orEmpty()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .takeIf { it.isNotEmpty() }
            ?.joinToString(MULTI_VALUE_SEPARATOR)

    fun sameAnswer(question: LongFormQuestion, a: String?, b: String?): Boolean =
        if (question.kind == LongFormQuestionKind.MultipleChoice) {
            a?.split(MULTI_VALUE_SEPARATOR)?.toSet() == b?.split(MULTI_VALUE_SEPARATOR)?.toSet()
        } else {
            a == b
        }

    val edited = LinkedHashMap<String, String?>()
    for (question in answerable) {
        val new = if (question.id in visible) valueOf(question, current) else null
        val old = valueOf(question, seeded)
        if (!sameAnswer(question, new, old)) edited[question.tag!!] = new
    }
    if (edited.isNotEmpty() || !recheckEnabled) return edited

    val visibleAnswerable = answerable.filter { it.id in visible }
    val isFullyAnswered = visibleAnswerable.isNotEmpty() &&
        visibleAnswerable.all { valueOf(it, seeded) != null }
    if (!isFullyAnswered) return emptyMap()
    return visibleAnswerable.associate { it.tag!! to valueOf(it, seeded) }
}

/** Whether an element with [tags] still has unanswered applicable questions. Uses the same
 *  visibility rules as the form, so the map and the form always agree.
 *
 *  Unlike the old app, questions without a tag or of an unknown kind don't count: they can never
 *  be answered, so they would keep the pin on the map forever.
 *
 *  An AutoCapture question (iOS app's `LongFormElement+Completion`) is answered when any of its
 *  OSM tags is set, and never blocks on a device that can't capture. */
fun List<LongFormQuestion>.hasUnansweredQuestions(
    tags: Map<String, String>,
    autoCaptureSupported: Boolean = isAutoCaptureSupported,
): Boolean {
    val answers = seedAnswers(tags)
    val visible = visibleQuestionIds(answers)
    return any {
        it.id in visible && when (it.kind) {
            LongFormQuestionKind.Unknown -> false
            LongFormQuestionKind.AutoCapture ->
                autoCaptureSupported && it.autoCaptureAttributes.isNotEmpty() &&
                    it.autoCaptureAttributes.values.all { tag -> tags[tag].isNullOrBlank() }
            else -> it.tag != null && tags[it.tag].isNullOrBlank()
        }
    }
}

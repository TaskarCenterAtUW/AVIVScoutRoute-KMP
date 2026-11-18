package de.westnordost.streetcomplete.aviv.longform

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.ContentAlpha
import androidx.compose.material.LocalContentAlpha
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import de.westnordost.streetcomplete.resources.Res
import de.westnordost.streetcomplete.resources.aviv_long_form_invalid_number
import de.westnordost.streetcomplete.resources.aviv_long_form_value_at_least
import de.westnordost.streetcomplete.resources.aviv_long_form_value_at_most
import de.westnordost.streetcomplete.ui.common.CheckboxGroup
import de.westnordost.streetcomplete.ui.common.RadioGroup
import de.westnordost.streetcomplete.ui.common.TextField2
import org.jetbrains.compose.resources.stringResource

/** The questions of a long form, one below the other. Only questions whose dependencies are
 *  satisfied by [answers] are shown.
 *
 *  Uses a plain [Column], not a LazyColumn: the quest bottom sheet already scrolls its content,
 *  and a workspace form has tens of questions, not thousands. */
@Composable
fun LongFormContent(
    questions: List<LongFormQuestion>,
    answers: LongFormAnswers,
    onAnswersChange: (LongFormAnswers) -> Unit,
    modifier: Modifier = Modifier,
) {
    val visible = questions.visibleQuestionIds(answers)
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        for (question in questions) {
            if (question.id !in visible || question.kind == LongFormQuestionKind.Unknown) continue
            LongFormQuestionItem(
                question = question,
                values = answers[question.id].orEmpty(),
                onValuesChange = { onAnswersChange(answers + (question.id to it)) },
            )
        }
    }
}

@Composable
private fun LongFormQuestionItem(
    question: LongFormQuestion,
    values: List<String>,
    onValuesChange: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        question.title?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.subtitle1,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() },
            )
        }
        question.description?.takeIf { it.isNotBlank() }?.let {
            CompositionLocalProvider(LocalContentAlpha provides ContentAlpha.medium) {
                Text(it, style = MaterialTheme.typography.body2)
            }
        }
        when (question.kind) {
            LongFormQuestionKind.ExclusiveChoice -> {
                RadioGroup(
                    options = question.choices,
                    onSelectionChange = { choice -> onValuesChange(listOfNotNull(choice.value)) },
                    selectedOption = question.choices.firstOrNull { it.value in values },
                    itemContent = { Text(it.text ?: it.value.orEmpty()) },
                )
            }
            LongFormQuestionKind.MultipleChoice -> {
                CheckboxGroup(
                    options = question.choices,
                    onSelectionsChange = { selected ->
                        // keep the schema's order, not the tapping order
                        onValuesChange(question.choices.filter { it in selected }.mapNotNull { it.value })
                    },
                    selectedOptions = question.choices.filterTo(HashSet()) { it.value in values },
                    itemContent = { Text(it.text ?: it.value.orEmpty()) },
                )
            }
            LongFormQuestionKind.Numeric -> {
                val raw = values.firstOrNull().orEmpty()
                val error = question.numericError(raw)
                TextField2(
                    value = raw,
                    onValueChange = { onValuesChange(listOf(it)) },
                    isError = error != null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error != null) {
                    Text(
                        text = when (error) {
                            NumericError.NotANumber ->
                                stringResource(Res.string.aviv_long_form_invalid_number)
                            NumericError.TooSmall ->
                                stringResource(Res.string.aviv_long_form_value_at_least, "${question.validation?.min ?: 0}")
                            NumericError.TooLarge ->
                                stringResource(Res.string.aviv_long_form_value_at_most, "${question.validation?.max}")
                        },
                        color = MaterialTheme.colors.error,
                        style = MaterialTheme.typography.caption,
                    )
                }
            }
            LongFormQuestionKind.TextEntry -> {
                TextField2(
                    value = values.firstOrNull().orEmpty(),
                    onValueChange = { onValuesChange(listOf(it)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            LongFormQuestionKind.Unknown -> {}
        }
    }
}

@Composable
@Preview
private fun LongFormContentPreview() {
    val questions = remember { SPIKE_LONG_FORM.elements.first().questions }
    var answers by remember { mutableStateOf<LongFormAnswers>(mapOf(1 to listOf("concrete"))) }
    Surface {
        LongFormContent(
            questions = questions,
            answers = answers,
            onAnswersChange = { answers = it },
        )
    }
}

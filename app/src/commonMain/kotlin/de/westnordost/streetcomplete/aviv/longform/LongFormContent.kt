package de.westnordost.streetcomplete.aviv.longform

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.ContentAlpha
import androidx.compose.material.Icon
import androidx.compose.material.LocalContentAlpha
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.material.TextField
import androidx.compose.material.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.westnordost.streetcomplete.aviv.images.RemoteImage
import de.westnordost.streetcomplete.aviv.images.showQuestImages
import de.westnordost.streetcomplete.resources.Res
import de.westnordost.streetcomplete.resources.aviv_enter_text
import de.westnordost.streetcomplete.resources.aviv_enter_value
import de.westnordost.streetcomplete.resources.aviv_long_form_choose_one
import de.westnordost.streetcomplete.resources.aviv_long_form_choose_one_or_more
import de.westnordost.streetcomplete.resources.aviv_long_form_invalid_number
import de.westnordost.streetcomplete.resources.aviv_show_image_larger
import de.westnordost.streetcomplete.resources.aviv_long_form_value_at_least
import de.westnordost.streetcomplete.resources.aviv_long_form_value_at_most
import de.westnordost.streetcomplete.resources.aviv_submit
import de.westnordost.streetcomplete.resources.ic_aviv_camera_outlined
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/* The long form looks like the old app's (layouts quest_long_form_list, cell_long_form_item_image_grid,
 * cell_long_form_item_input, cell_long_form_text_entry_item, cell_labeled_image_select). Sizes,
 * margins and colors are taken from those layouts. */

private const val TEXT_ENTRY_MAX_LENGTH = 255

/** Colors of the old app's resources that upstream's Material 2 theme doesn't have. */
@Immutable
private data class LongFormColors(
    /** old `inverted_background`: image borders, text field background */
    val invertedBackground: Color,
    /** old `background`: text in the text fields (on [invertedBackground]) */
    val background: Color,
    val primary: Color,
    val accent: Color,
    /** old `primary_text`: text on the submit button */
    val onPrimary: Color,
)

@Composable
private fun longFormColors(): LongFormColors =
    if (MaterialTheme.colors.isLight) {
        LongFormColors(
            invertedBackground = Color(0xFF666666),
            background = Color.White,
            primary = Color(0xFF32006E),
            accent = Color(0xFFB5007A),
            onPrimary = Color.White,
        )
    } else {
        LongFormColors(
            invertedBackground = Color(0xFFAAAAAA),
            background = Color(0xFF121212),
            primary = Color(0xFFCBBEFF),
            accent = Color(0xFFC5B4E3),
            onPrimary = Color(0xFF32006E),
        )
    }

/** What the full-image dialog currently shows */
private data class ShownImage(val url: String, val question: LongFormQuestion, val choice: LongFormChoice?)

/** The questions of a long form, one below the other, and the submit button. Only questions whose
 *  dependencies are satisfied by [answers] are shown.
 *
 *  Uses a plain [Column], not a LazyColumn: the quest bottom sheet already scrolls its content,
 *  and a workspace form has tens of questions, not thousands.
 *
 *  [hasErrors]: the submit button is drawn half transparent, but stays clickable (like the old
 *  app), so that [onClickSubmit] can tell the user why nothing happens.
 *  [canSubmit]: false if submitting would change nothing: then the submit button is disabled. */
@Composable
fun LongFormContent(
    questions: List<LongFormQuestion>,
    answers: LongFormAnswers,
    onAnswersChange: (LongFormAnswers) -> Unit,
    hasErrors: Boolean,
    canSubmit: Boolean,
    onClickSubmit: () -> Unit,
    photoAttachment: PhotoAttachment,
    onTakePhoto: () -> Unit,
    onRemovePhoto: () -> Unit,
    onUndoPhotoRemoval: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = longFormColors()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    // the (one) question whose selected choice asks for a photo shows the prompt / the photo card
    val photoQuestionId = questions.photoQuestion(answers)?.id
    val showImages = showQuestImages()
    var shownImage by remember { mutableStateOf<ShownImage?>(null) }

    val visible = questions.visibleQuestionIds(answers)
    // where the text fields are (in root coordinates, by question id), so that a tap on one of
    // them does not hide the keyboard. Plain holders, not state: only read by the tap handler.
    val textFieldBounds = remember { mutableMapOf<Int, Rect>() }
    val columnCoordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val textFieldModifier = { questionId: Int ->
        Modifier.onGloballyPositioned { textFieldBounds[questionId] = it.boundsInRoot() }
    }
    // a tap outside a text field hides the keyboard: Compose does not do that by itself, and the
    // iOS decimal pad has no return key. pointerInput, not clickable, so that the form does not
    // become one button for screen readers. The touch is only watched, never consumed, so
    // scrolling and taps on children still work. Whether another node consumed it is ignored on
    // purpose: on iOS the sheet's scrolling consumes the down of every touch, so a tap is told by
    // the finger lifting again without having moved more than the touch slop.
    Column(
        modifier = modifier
            .fillMaxWidth()
            .onGloballyPositioned { columnCoordinates[0] = it }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val downInRoot = columnCoordinates[0]?.takeIf { it.isAttached }?.localToRoot(down.position)
                    val onTextField = downInRoot != null &&
                        textFieldBounds.filterKeys { it in visible }.values.any { it.contains(downInRoot) }
                    if (onTextField) return@awaitEachGesture
                    var isTap = false
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Initial)
                            .changes.firstOrNull { it.id == down.id } ?: break
                        if (change.changedToUpIgnoreConsumed()) { isTap = true; break }
                        if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                    }
                    if (isTap) {
                        focusManager.clearFocus(force = true)
                        keyboardController?.hide()
                    }
                }
            },
    ) {
        for (question in questions) {
            if (question.id !in visible || question.kind == LongFormQuestionKind.Unknown) continue
            val values = answers[question.id].orEmpty()
            val onValuesChange: (List<String>) -> Unit = { onAnswersChange(answers + (question.id to it)) }
            val questionImageUrl = question.imageUrl?.takeIf { it.isNotBlank() && showImages }
            val onLongClickQuestionImage = { url: String -> shownImage = ShownImage(url, question, null) }
            when (question.kind) {
                LongFormQuestionKind.ExclusiveChoice, LongFormQuestionKind.MultipleChoice -> {
                    ChoiceQuestion(
                        question = question,
                        values = values,
                        onValuesChange = onValuesChange,
                        questionImageUrl = questionImageUrl,
                        showChoiceImages = showImages,
                        colors = colors,
                        onLongClickQuestionImage = onLongClickQuestionImage,
                        onLongClickChoice = { choice, url -> shownImage = ShownImage(url, question, choice) },
                        photo = if (question.id == photoQuestionId) {
                            {
                                if (photoAttachment == PhotoAttachment.None) {
                                    val followUp = question.activeChoiceFollowUp(values).orEmpty()
                                    ChoiceFollowUp(text = followUp, colors = colors, onClick = onTakePhoto)
                                } else {
                                    LongFormPhotoCard(
                                        attachment = photoAttachment,
                                        onClickThumbnail = { shownImage = ShownImage(it, question, null) },
                                        onClickRetake = onTakePhoto,
                                        onClickRemove = onRemovePhoto,
                                        onClickUndo = onUndoPhotoRemoval,
                                    )
                                }
                            }
                        } else {
                            null
                        },
                    )
                }
                LongFormQuestionKind.Numeric -> {
                    NumericQuestion(
                        question = question,
                        value = values.firstOrNull().orEmpty(),
                        onValueChange = { onValuesChange(listOf(it)) },
                        questionImageUrl = questionImageUrl,
                        colors = colors,
                        onLongClickQuestionImage = onLongClickQuestionImage,
                        textFieldModifier = textFieldModifier(question.id),
                    )
                }
                LongFormQuestionKind.TextEntry -> {
                    TextEntryQuestion(
                        question = question,
                        value = values.firstOrNull().orEmpty(),
                        onValueChange = { onValuesChange(listOf(it)) },
                        questionImageUrl = questionImageUrl,
                        colors = colors,
                        onLongClickQuestionImage = onLongClickQuestionImage,
                        textFieldModifier = textFieldModifier(question.id),
                    )
                }
                LongFormQuestionKind.AutoCapture -> {
                    // only on devices that can capture (iOS with LiDAR), like the iOS app
                    val launcher = autoCaptureLauncher?.takeIf { it.isSupported }
                    if (launcher != null) {
                        AutoCaptureQuestion(
                            question = question,
                            captures = values,
                            onCapturesChange = onValuesChange,
                            launcher = launcher,
                            primaryColor = colors.primary,
                            accentColor = colors.accent,
                        )
                    }
                }
                LongFormQuestionKind.Unknown -> {}
            }
        }

        // old quest_long_form_list: MaterialButton, 16dp margins, 16dp corners
        Button(
            onClick = onClickSubmit,
            enabled = canSubmit,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                backgroundColor = colors.primary,
                contentColor = colors.onPrimary,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .alpha(if (hasErrors) 0.5f else 1f),
        ) {
            // old theme: MaterialComponents button text style, but not all caps
            Text(stringResource(Res.string.aviv_submit), letterSpacing = 1.25.sp)
        }
    }

    shownImage?.let { image ->
        LongFormImageDialog(
            imageUrl = image.url,
            title = image.question.title,
            description = image.question.description,
            choiceName = image.choice?.text,
            onDismissRequest = { shownImage = null },
        )
    }
}

/* ------------------------------------- question parts ------------------------------------- */

/** old: TextView with TextAppearance.AppCompat.Title, 16dp top margin.
 *  For screen readers (only, nothing changes on screen) the question's one heading item, read as
 *  [spoken], e.g. "Surface. What is it made of? Choose one", see [spokenQuestion]. */
@Composable
private fun QuestionTitle(text: String?, spoken: String) {
    Text(
        text = text.orEmpty(),
        style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Medium),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp)
            .clearAndSetSemantics {
                if (spoken.isNotEmpty()) {
                    heading()
                    contentDescription = spoken
                }
            },
    )
}

/** old: plain TextView (secondary text color), 8dp top margin. Keeps its place when empty.
 *  Not read by screen readers on its own: the title reads it with the rest of the question. */
@Composable
private fun QuestionDescription(text: String?) {
    CompositionLocalProvider(LocalContentAlpha provides ContentAlpha.medium) {
        // a plain style: the sheet provides body1, whose letter spacing and line height made the
        // text wrap earlier and take more space than the old app's plain TextView
        Text(
            text = text.orEmpty(),
            style = TextStyle(fontSize = 14.sp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
                .clearAndSetSemantics {},
        )
    }
}

/** What a screen reader says for a question, as one item: "Surface" + "What is it made of?" +
 *  "Choose one" → "Surface. What is it made of? Choose one". Empty parts are left out. */
private fun spokenQuestion(vararg parts: String?): String =
    parts.mapNotNull { it?.trim()?.takeIf { it.isNotEmpty() } }
        .reduceOrNull { acc, part -> if (acc.last() in ".?!:") "$acc $part" else "$acc. $part" }
        .orEmpty()

/** An image with the old app's black_image_border (1dp, 8dp corners), long press shows it big.
 *  Hidden from screen readers, as in the old app: it has no description, and with only a long
 *  press it was an unlabelled "button" that did nothing on a double tap. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuestionImage(
    url: String,
    colors: LongFormColors,
    onLongClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // old: the border is the ImageView's background, i.e. drawn behind the image
    Box(modifier.clearAndSetSemantics {}.combinedClickable(onClick = {}, onLongClick = { onLongClick(url) })) {
        Box(Modifier.matchParentSize().border(1.dp, colors.invertedBackground, RoundedCornerShape(8.dp)))
        RemoteImage(
            url = url,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.matchParentSize(),
        )
    }
}

/* ---------------------------------------- choices ----------------------------------------- */

/** old cell_long_form_item_image_grid: title, question image (35% wide, 150dp high), description,
 *  a grid of 3 image tiles, and the follow-up prompt of a selected choice (e.g. "Please take a
 *  picture of …") */
@Composable
private fun ChoiceQuestion(
    question: LongFormQuestion,
    values: List<String>,
    onValuesChange: (List<String>) -> Unit,
    questionImageUrl: String?,
    showChoiceImages: Boolean,
    colors: LongFormColors,
    onLongClickQuestionImage: (String) -> Unit,
    onLongClickChoice: (LongFormChoice, String) -> Unit,
    /** the follow-up prompt or the photo card, if this question asks for the photo */
    photo: (@Composable () -> Unit)?,
) {
    val isMultiple = question.kind == LongFormQuestionKind.MultipleChoice
    Column(Modifier.fillMaxWidth()) {
        QuestionTitle(
            text = question.title,
            spoken = spokenQuestion(
                question.title,
                question.description,
                stringResource(
                    if (isMultiple) Res.string.aviv_long_form_choose_one_or_more else Res.string.aviv_long_form_choose_one
                ),
            ),
        )
        if (questionImageUrl != null) {
            QuestionImage(
                url = questionImageUrl,
                colors = colors,
                onLongClick = onLongClickQuestionImage,
                modifier = Modifier
                    .padding(vertical = 8.dp)
                    .fillMaxWidth(0.35f)
                    .height(150.dp),
            )
        }
        QuestionDescription(question.description)

        for (row in question.choices.chunked(3)) {
            Row(Modifier.fillMaxWidth()) {
                for (choice in row) {
                    val isSelected = choice.value != null && choice.value in values
                    ChoiceTile(
                        choice = choice,
                        isSelected = isSelected,
                        isMultiple = isMultiple,
                        showImage = showChoiceImages,
                        colors = colors,
                        onClick = {
                            val value = choice.value ?: return@ChoiceTile
                            onValuesChange(
                                when {
                                    isSelected -> values - value
                                    isMultiple -> question.choices.mapNotNull { it.value }.filter { it in values || it == value }
                                    else -> listOf(value)
                                }
                            )
                        },
                        onLongClick = { url -> onLongClickChoice(choice, url) },
                        modifier = Modifier.weight(1f),
                    )
                }
                // keep the tiles of an incomplete last row as wide as the others
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }

        photo?.invoke()
    }
}

/** old cell_labeled_image_select: 150dp high image with border, the label in white with a black
 *  outline at its bottom, a 4dp accent frame when selected. Without an image (none, failed, low
 *  bandwidth mode) the label is shown in the middle instead, in the normal text color. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChoiceTile(
    choice: LongFormChoice,
    isSelected: Boolean,
    isMultiple: Boolean,
    showImage: Boolean,
    colors: LongFormColors,
    onClick: () -> Unit,
    onLongClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = choice.text ?: choice.value.orEmpty()
    val url = choice.imageUrl?.takeIf { it.isNotBlank() && showImage }
    var imageFailed by remember(url) { mutableStateOf(false) }
    val hasImage = url != null && !imageFailed
    val showImageLarger = stringResource(Res.string.aviv_show_image_larger)

    Box(
        modifier
            .padding(2.dp)
            .combinedClickable(
                onClick = onClick,
                onLongClickLabel = if (url != null) showImageLarger else null,
                onLongClick = if (url != null) ({ onLongClick(url) }) else null,
            )
            // the label once: the visible text below is drawn twice (outline + fill) and would be
            // read again after it. After the clickable, so that its click actions are kept.
            .clearAndSetSemantics {
                selected = isSelected
                role = if (isMultiple) Role.Checkbox else Role.RadioButton
                contentDescription = label
            }
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(150.dp)
        ) {
            // old: the border is the ImageView's background, i.e. drawn behind the image
            Box(Modifier.matchParentSize().border(1.dp, colors.invertedBackground, RoundedCornerShape(8.dp)))
            if (url != null && !imageFailed) {
                RemoteImage(
                    url = url,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    onFailure = { imageFailed = true },
                    modifier = Modifier.matchParentSize().padding(horizontal = 2.dp),
                )
            }
            if (hasImage) {
                OutlinedLabel(
                    text = label,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp),
                )
            } else {
                Text(
                    text = label,
                    style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                    textAlign = TextAlign.Center,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.Center).padding(8.dp),
                )
            }
            if (isSelected) {
                // old selection_frame: 4dp accent stroke, no rounded corners
                Box(Modifier.matchParentSize().border(4.dp, colors.accent))
            }
        }
    }
}

/** old OutlinedTextView with style ImageSelectLabel: white bold 14sp, a black outline (4px)
 *  and a black shadow (radius 10) */
@Composable
private fun OutlinedLabel(text: String, modifier: Modifier = Modifier) {
    val style = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
    )
    Box(modifier) {
        Text(
            text = text,
            style = style.copy(
                color = Color.Black,
                drawStyle = Stroke(width = 4f),
                shadow = Shadow(color = Color.Black, blurRadius = 10f),
            ),
            maxLines = 5,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = text,
            style = style.copy(color = Color.White),
            maxLines = 5,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** old choice_follow_up: gradient (primary → accent, 45°) with a white 2dp border and 8dp
 *  corners, camera icon above a white 16sp text, 16dp margins */
@Composable
private fun ChoiceFollowUp(text: String, colors: LongFormColors, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .padding(16.dp)
            .fillMaxWidth()
            .background(
                brush = Brush.linearGradient(
                    colors = listOf(colors.primary, colors.accent),
                    start = Offset(0f, Float.POSITIVE_INFINITY),
                    end = Offset(Float.POSITIVE_INFINITY, 0f),
                ),
                shape = shape,
            )
            .border(2.dp, Color.White, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(8.dp),
    ) {
        Icon(
            painter = painterResource(Res.drawable.ic_aviv_camera_outlined),
            contentDescription = null,
            tint = Color.White,
        )
        Text(
            text = text,
            color = Color.White,
            style = TextStyle(fontSize = 16.sp),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/* -------------------------------------- text fields --------------------------------------- */

/** old TextInputLayout (filled box): inverted_background box, text and hint in the background color */
@Composable
private fun longFormTextFieldColors(colors: LongFormColors) = TextFieldDefaults.textFieldColors(
    textColor = colors.background,
    backgroundColor = colors.invertedBackground,
    cursorColor = colors.background,
    focusedLabelColor = colors.background,
    unfocusedLabelColor = colors.background.copy(alpha = 0.8f),
    focusedIndicatorColor = colors.primary,
    unfocusedIndicatorColor = colors.background.copy(alpha = 0.6f),
)

/** old cell_long_form_item_input: title, description, number field with the question image
 *  (35% wide, 150dp high, 16dp gap) to its right */
@Composable
private fun NumericQuestion(
    question: LongFormQuestion,
    value: String,
    onValueChange: (String) -> Unit,
    questionImageUrl: String?,
    colors: LongFormColors,
    onLongClickQuestionImage: (String) -> Unit,
    textFieldModifier: Modifier = Modifier,
) {
    val error = question.numericError(value)
    val errorText = when (error) {
        null -> null
        NumericError.NotANumber ->
            stringResource(Res.string.aviv_long_form_invalid_number)
        NumericError.TooSmall ->
            stringResource(Res.string.aviv_long_form_value_at_least, "${question.validation?.min ?: 0}")
        NumericError.TooLarge ->
            stringResource(Res.string.aviv_long_form_value_at_most, "${question.validation?.max}")
    }
    Column(Modifier.fillMaxWidth()) {
        QuestionTitle(question.title, spokenQuestion(question.title, question.description))
        QuestionDescription(question.description)
        // old: the field is constrained between description and bottom, so it is vertically
        // centered next to the (taller) image
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                TextField(
                    value = value,
                    onValueChange = onValueChange,
                    label = { Text(stringResource(Res.string.aviv_enter_value), fontWeight = FontWeight.Normal) },
                    isError = error != null,
                    singleLine = true,
                    colors = longFormTextFieldColors(colors),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        // the field itself tells screen readers what is wrong (as the old app's
                        // TextInputLayout error), not just a generic "invalid input"
                        .semantics { if (errorText != null) error(errorText) }
                        .then(textFieldModifier),
                )
                if (errorText != null) {
                    Text(
                        text = errorText,
                        color = MaterialTheme.colors.error,
                        style = MaterialTheme.typography.caption,
                        modifier = Modifier.padding(start = 16.dp, top = 4.dp),
                    )
                }
            }
            if (questionImageUrl != null) {
                Spacer(Modifier.width(16.dp))
                QuestionImage(
                    url = questionImageUrl,
                    colors = colors,
                    onLongClick = onLongClickQuestionImage,
                    modifier = Modifier
                        .padding(vertical = 8.dp)
                        .fillMaxWidth(0.35f) // unweighted children are measured first, against the whole row
                        .height(150.dp),
                )
            }
        }
    }
}

/** old cell_long_form_text_entry_item: title, description, multi-line text field (at least 140dp
 *  high, at most 255 characters, with a counter) with a 100dp question image to its right */
@Composable
private fun TextEntryQuestion(
    question: LongFormQuestion,
    value: String,
    onValueChange: (String) -> Unit,
    questionImageUrl: String?,
    colors: LongFormColors,
    onLongClickQuestionImage: (String) -> Unit,
    textFieldModifier: Modifier = Modifier,
) {
    Column(Modifier.fillMaxWidth()) {
        QuestionTitle(question.title, spokenQuestion(question.title, question.description))
        QuestionDescription(question.description)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
        ) {
            Column(Modifier.weight(1f)) {
                TextField(
                    value = value,
                    onValueChange = { onValueChange(it.take(TEXT_ENTRY_MAX_LENGTH)) },
                    label = { Text(stringResource(Res.string.aviv_enter_text), fontWeight = FontWeight.Normal) },
                    textStyle = MaterialTheme.typography.body1.copy(fontSize = 14.sp),
                    colors = longFormTextFieldColors(colors),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp).then(textFieldModifier),
                )
                CompositionLocalProvider(LocalContentAlpha provides ContentAlpha.medium) {
                    Text(
                        text = "${value.length}/$TEXT_ENTRY_MAX_LENGTH",
                        style = MaterialTheme.typography.caption,
                        textAlign = TextAlign.End,
                        modifier = Modifier.fillMaxWidth().padding(end = 16.dp, top = 4.dp),
                    )
                }
            }
            if (questionImageUrl != null) {
                Spacer(Modifier.width(8.dp))
                QuestionImage(
                    url = questionImageUrl,
                    colors = colors,
                    onLongClick = onLongClickQuestionImage,
                    modifier = Modifier.size(100.dp),
                )
            }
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
            hasErrors = false,
            canSubmit = true,
            onClickSubmit = {},
            photoAttachment = PhotoAttachment.None,
            onTakePhoto = {},
            onRemovePhoto = {},
            onUndoPhotoRemoval = {},
        )
    }
}

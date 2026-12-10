package de.westnordost.streetcomplete.aviv.longform

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.westnordost.streetcomplete.resources.Res
import de.westnordost.streetcomplete.resources.aviv_auto_capture_ac_cross_slope
import de.westnordost.streetcomplete.resources.aviv_auto_capture_ac_height_from_ground
import de.westnordost.streetcomplete.resources.aviv_auto_capture_ac_incline
import de.westnordost.streetcomplete.resources.aviv_auto_capture_ac_lidar_depth
import de.westnordost.streetcomplete.resources.aviv_auto_capture_ac_surface_disruption
import de.westnordost.streetcomplete.resources.aviv_auto_capture_ac_surface_integrity
import de.westnordost.streetcomplete.resources.aviv_auto_capture_ac_width
import de.westnordost.streetcomplete.resources.aviv_auto_capture_analyzing
import de.westnordost.streetcomplete.resources.aviv_auto_capture_captured
import de.westnordost.streetcomplete.resources.aviv_auto_capture_delete
import de.westnordost.streetcomplete.resources.aviv_auto_capture_hint
import de.westnordost.streetcomplete.resources.aviv_auto_capture_open_camera
import de.westnordost.streetcomplete.resources.ic_aviv_camera_outlined
import de.westnordost.streetcomplete.resources.ic_clear_24
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** Display names of the PointNMap attributes (iOS app: `accessibilityFeatureAttribute(forPointMapperKey:)`) */
private val attributeNames: Map<String, StringResource> = mapOf(
    "ac_width" to Res.string.aviv_auto_capture_ac_width,
    "ac_incline" to Res.string.aviv_auto_capture_ac_incline,
    "ac_cross_slope" to Res.string.aviv_auto_capture_ac_cross_slope,
    "ac_surface_integrity" to Res.string.aviv_auto_capture_ac_surface_integrity,
    "ac_surface_disruption" to Res.string.aviv_auto_capture_ac_surface_disruption,
    "ac_height_from_ground" to Res.string.aviv_auto_capture_ac_height_from_ground,
    "ac_lidar_depth" to Res.string.aviv_auto_capture_ac_lidar_depth,
)

/** An AutoCapture question (iOS app: `QuestOptions.AutoCaptureView`): "Open Camera" opens the
 *  PointNMap camera through [launcher]; each capture is shown as a card with its measured values
 *  and can be deleted. Like the iOS app, only one capture at a time for now.
 *
 *  [captures]: the question's answer, one [encodeCapture] string per capture. */
@Composable
internal fun AutoCaptureQuestion(
    question: LongFormQuestion,
    captures: List<String>,
    onCapturesChange: (List<String>) -> Unit,
    launcher: AutoCaptureLauncher,
    primaryColor: Color,
    accentColor: Color,
) {
    // the callbacks arrive after the camera closed, the answers may have changed in between
    val currentCaptures by rememberUpdatedState(captures)
    val currentOnCapturesChange by rememberUpdatedState(onCapturesChange)
    var isCapturing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    // OSM tag → display name
    val tagNames = question.autoCaptureAttributes.mapNotNull { (key, tag) ->
        attributeNames[key]?.let { tag to stringResource(it) }
    }.toMap()

    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        question.title?.let {
            Text(it, style = MaterialTheme.typography.h6, modifier = Modifier.padding(top = 16.dp))
        }
        question.description?.let {
            Text(it, style = MaterialTheme.typography.body2, modifier = Modifier.padding(top = 4.dp))
        }

        if (captures.isNotEmpty()) {
            Text(
                stringResource(Res.string.aviv_auto_capture_captured),
                style = MaterialTheme.typography.subtitle1,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
            )
            for ((index, capture) in captures.withIndex()) {
                CaptureCard(
                    tags = decodeCapture(capture),
                    tagNames = tagNames,
                    onDelete = { currentOnCapturesChange(currentCaptures.filterIndexed { i, _ -> i != index }) },
                )
            }
        }

        if (isCapturing) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(vertical = 12.dp),
            ) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp, color = primaryColor)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(Res.string.aviv_auto_capture_analyzing), style = MaterialTheme.typography.caption)
            }
        } else if (captures.isEmpty()) {
            Text(
                stringResource(Res.string.aviv_auto_capture_hint),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            )
            Button(
                onClick = {
                    error = null
                    isCapturing = true
                    launcher.capture(
                        attributes = question.autoCaptureAttributes,
                        onResult = { tags ->
                            isCapturing = false
                            if (tags != null) currentOnCapturesChange(currentCaptures + encodeCapture(tags))
                        },
                        onError = { message ->
                            isCapturing = false
                            error = message
                        },
                    )
                },
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(backgroundColor = accentColor, contentColor = Color.White),
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Icon(painterResource(Res.drawable.ic_aviv_camera_outlined), null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(Res.string.aviv_auto_capture_open_camera))
            }
        }

        error?.let { message ->
            Text(
                message,
                color = MaterialTheme.colors.error,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
            )
            // the iOS app also hides the error after 3 seconds
            LaunchedEffect(message) {
                delay(3000)
                error = null
            }
        }
    }
}

@Composable
private fun CaptureCard(
    tags: Map<String, String>,
    tagNames: Map<String, String>,
    onDelete: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colors.onSurface.copy(alpha = 0.06f),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for ((tag, value) in tags.entries.sortedBy { it.key }) {
                    Text("${tagNames[tag] ?: tag}: $value", fontWeight = FontWeight.SemiBold)
                }
            }
            IconButton(onClick = onDelete) {
                Icon(
                    painterResource(Res.drawable.ic_clear_24),
                    contentDescription = stringResource(Res.string.aviv_auto_capture_delete),
                    tint = Color.Red,
                )
            }
        }
    }
}

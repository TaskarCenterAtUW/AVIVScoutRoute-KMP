package de.westnordost.streetcomplete.aviv.longform

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.ContentAlpha
import androidx.compose.material.Icon
import androidx.compose.material.LocalContentColor
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.westnordost.streetcomplete.aviv.images.RemoteImage
import de.westnordost.streetcomplete.aviv.images.showQuestImages
import de.westnordost.streetcomplete.aviv.photos.getPhotoPreviewUrl
import de.westnordost.streetcomplete.aviv.photos.parsePendingPhotoTagValue
import de.westnordost.streetcomplete.resources.*
import kotlinx.io.files.Path
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.core.qualifier.named

private val TrafficRed = Color(0xFFC1121C)
private val TrafficGrayB = Color(0xFF4F5250)
private val RemovedCardBackground = Color(0xFFFCEEEE)
private val PrimaryOnWhite = Color(0xFF32006E)

/** Where the image of a photo attachment is: a local file or a URL. [preview] is what to show in
 *  the small thumbnail (a Panoramax thumbnail instead of the HD image), [full] for full screen.
 *  [isRemote]: an uploaded photo, which has to be downloaded to be shown. */
data class PhotoImage(val preview: String, val full: String, val isRemote: Boolean = false)

@Composable
fun rememberPhotoImage(attachment: PhotoAttachment): PhotoImage? {
    val photosDir: Path = koinInject(named("avivPhotosDir"))
    return remember(attachment) {
        fun local(fileName: String) = Path(photosDir, fileName).toString().let { PhotoImage(it, it) }
        fun fromTag(tagValue: String) =
            parsePendingPhotoTagValue(tagValue)?.let { local(it.photo.fileName) }
                ?: PhotoImage(getPhotoPreviewUrl(tagValue), tagValue, isRemote = true)
        when (attachment) {
            is PhotoAttachment.Pending -> local(attachment.photo.fileName)
            is PhotoAttachment.Attached -> fromTag(attachment.tagValue)
            is PhotoAttachment.PendingRemoval -> fromTag(attachment.tagValue)
            PhotoAttachment.None -> null
        }
    }
}

/** The old app's photo_card: shown in the follow-up prompt's place once a photo is attached.
 *  Thumbnail (tap: full screen), title and subtitle, retake button, and remove button or (marked for
 *  removal) an UNDO button. */
@Composable
fun LongFormPhotoCard(
    attachment: PhotoAttachment,
    onClickThumbnail: (String) -> Unit,
    onClickRetake: () -> Unit,
    onClickRemove: () -> Unit,
    onClickUndo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val image = rememberPhotoImage(attachment) ?: return
    // low bandwidth mode: an uploaded photo is not downloaded just for the thumbnail (like the old
    // app); tapping it still shows it, the user asks for it then
    val showThumbnail = !image.isRemote || showQuestImages()
    val isRemoval = attachment is PhotoAttachment.PendingRemoval
    val (title, subtitle) = when (attachment) {
        is PhotoAttachment.Pending -> Res.string.aviv_photo_attached to
            if (attachment.replaces != null) Res.string.aviv_photo_replaces_previous else Res.string.aviv_photo_uploads_on_submit
        is PhotoAttachment.Attached -> Res.string.aviv_photo_from_last_visit to Res.string.aviv_photo_retake_or_remove
        is PhotoAttachment.PendingRemoval -> Res.string.aviv_photo_will_be_removed to Res.string.aviv_photo_removed_on_submit
        PhotoAttachment.None -> return
    }
    val shape = RoundedCornerShape(8.dp)
    val borderColor = if (isRemoval) TrafficRed else if (MaterialTheme.colors.isLight) Color(0xFF666666) else Color(0xFFAAAAAA)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .padding(16.dp)
            .fillMaxWidth()
            .then(if (isRemoval) Modifier.background(RemovedCardBackground, shape) else Modifier)
            .border(1.dp, borderColor, shape)
            .padding(8.dp),
    ) {
        // a failed thumbnail of an uploaded photo is retried with the full image, like the old app
        var thumbnailUrl by remember(image) { mutableStateOf(image.preview) }
        Box(
            Modifier
                .size(56.dp)
                .clip(shape)
                .border(1.dp, borderColor, shape)
                .alpha(if (isRemoval) 0.5f else 1f)
                .clickable(
                    onClickLabel = stringResource(Res.string.aviv_photo_view_full_screen),
                    role = Role.Image,
                    onClick = { onClickThumbnail(image.full) },
                )
        ) {
            if (showThumbnail) {
                RemoteImage(
                    url = thumbnailUrl,
                    contentDescription = stringResource(Res.string.aviv_photo_view_full_screen),
                    contentScale = ContentScale.Crop,
                    onFailure = { if (thumbnailUrl != image.full) thumbnailUrl = image.full },
                    modifier = Modifier.matchParentSize(),
                )
            } else {
                Icon(
                    painter = painterResource(Res.drawable.ic_aviv_camera_outlined),
                    contentDescription = stringResource(Res.string.aviv_photo_view_full_screen),
                    tint = borderColor,
                    modifier = Modifier.align(Alignment.Center).size(24.dp),
                )
            }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                text = stringResource(title),
                style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                color = if (isRemoval) TrafficRed else LocalContentColor.current,
            )
            Text(
                text = stringResource(subtitle),
                style = TextStyle(fontSize = 11.sp),
                // the removed card's background is light in dark mode too
                color = if (isRemoval) TrafficGrayB else LocalContentColor.current.copy(alpha = ContentAlpha.medium),
            )
        }
        // capturing a new photo always supersedes whatever is there, so retake is always shown
        CircleIconButton(Res.drawable.ic_aviv_camera_outlined, stringResource(Res.string.aviv_photo_retake), onClickRetake)
        if (isRemoval) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .padding(8.dp)
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colors.primary)
                    .clickable(role = Role.Button, onClick = onClickUndo)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text(
                    text = stringResource(Res.string.aviv_photo_undo),
                    color = Color.White,
                    style = TextStyle(fontSize = 11.5.sp, fontWeight = FontWeight.Bold),
                )
            }
        } else {
            CircleIconButton(Res.drawable.ic_delete_24, stringResource(Res.string.aviv_photo_remove), onClickRemove)
        }
    }
}

/** old: 48dp touch target, drawn as a 32dp white circle with the icon tinted primary_on_white */
@Composable
private fun CircleIconButton(
    icon: org.jetbrains.compose.resources.DrawableResource,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClickLabel = contentDescription, onClick = onClick),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(32.dp).background(Color.White, CircleShape).border(1.dp, Color(0x1F000000), CircleShape),
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = contentDescription,
                tint = PrimaryOnWhite,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

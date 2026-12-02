package de.westnordost.streetcomplete.aviv.longform

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.westnordost.streetcomplete.aviv.images.RemoteImage
import de.westnordost.streetcomplete.resources.Res
import de.westnordost.streetcomplete.resources.aviv_close_image
import de.westnordost.streetcomplete.resources.ic_aviv_close_24
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** The old app's dialog_full_image: a long press on a question or choice image shows it bigger,
 *  with the question title and description above and (for a choice) the choice's name below.
 *  Tapping the image, outside the box or the close button closes it. */
@Composable
fun LongFormImageDialog(
    imageUrl: String,
    title: String?,
    description: String?,
    choiceName: String?,
    onDismissRequest: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val isLight = MaterialTheme.colors.isLight
        val popupBackground = if (isLight) Color.White else Color.Black
        val textColor = if (isLight) Color.Black else Color.White
        Box(
            Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismissRequest,
                )
        ) {
            Column(
                Modifier
                    .align(Alignment.Center)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .background(popupBackground, RoundedCornerShape(16.dp))
                    .border(2.dp, textColor, RoundedCornerShape(16.dp))
                    .padding(horizontal = 8.dp, vertical = 44.dp)
                    .width(300.dp)
            ) {
                Text(
                    text = title.orEmpty(),
                    color = textColor,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(8.dp),
                )
                Text(
                    text = description.orEmpty(),
                    color = textColor,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(8.dp),
                )
                RemoteImage(
                    url = imageUrl,
                    contentDescription = choiceName ?: title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(width = 300.dp, height = 400.dp)
                        .clickable(onClickLabel = stringResource(Res.string.aviv_close_image), role = Role.Button, onClick = onDismissRequest),
                )
                Text(
                    text = choiceName.orEmpty(),
                    color = textColor,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(8.dp).width(300.dp),
                )
            }
            IconButton(
                onClick = onDismissRequest,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 8.dp),
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_aviv_close_24),
                    contentDescription = stringResource(Res.string.aviv_close_image),
                    tint = textColor,
                )
            }
        }
    }
}

package de.westnordost.streetcomplete.screens.main.edithistory

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import de.westnordost.streetcomplete.data.edithistory.Edit
import org.jetbrains.compose.resources.painterResource

/** Icon representing an edit (main icon + overlay icon) */
@Composable
fun EditImage(
    edit: Edit,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier) {
        // AVIV: a new feature shows its preset's icon (F11)
        de.westnordost.streetcomplete.aviv.createfeature.FeatureEditIcon(edit, Modifier.size(maxWidth)) {
            edit.icon?.let {
                // AVIV: the custom icon of the quest type the answer was made with (F8)
                val custom = de.westnordost.streetcomplete.aviv.icons.customPinIconUrlOf(edit)
                    ?.let { url -> de.westnordost.streetcomplete.aviv.icons.rememberCustomIconPainter(url) }
                if (custom != null) {
                    Image(custom, null, Modifier.size(maxWidth))
                } else {
                    Image(painterResource(it), null)
                }
            }
        }
        edit.overlayIcon?.let {
            Image(
                painter = painterResource(it),
                contentDescription = null,
                modifier = Modifier
                    .size(maxWidth * 0.75f)
                    .align(Alignment.BottomEnd)
            )
        }
    }
}

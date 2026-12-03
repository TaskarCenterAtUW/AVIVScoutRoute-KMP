package de.westnordost.streetcomplete.aviv.createfeature

import de.westnordost.streetcomplete.aviv.longform.CustomIcon
import de.westnordost.streetcomplete.aviv.longform.FeaturePreset
import de.westnordost.streetcomplete.aviv.photos.CapturedPhoto
import de.westnordost.streetcomplete.aviv.photos.PendingPhoto
import de.westnordost.streetcomplete.aviv.photos.toTagValue
import de.westnordost.streetcomplete.resources.Res
import de.westnordost.streetcomplete.resources.allDrawableResources
import org.jetbrains.compose.resources.DrawableResource

/** Tag with the user's note on a new feature (as the old app) */
const val FEATURE_NOTES_TAG = "ext:notes"

/** Tags with the photos of a new feature: ext:image_url1, ext:image_url2, ... (as the old app) */
fun featureImageTag(index: Int): String = "ext:image_url${index + 1}"

/** The tags of a node added from this preset with the user's [notes] and [photos]. The photo tags
 *  get pending-photo markers, which PendingPhotoUploader replaces with the Panoramax URLs right
 *  before the edit is uploaded. */
fun FeaturePreset.toNewNodeTags(notes: String, photos: List<CapturedPhoto>): Map<String, String> = buildMap {
    putAll(tags)
    notes.trim().takeIf { it.isNotEmpty() }?.let { put(FEATURE_NOTES_TAG, it) }
    photos.forEachIndexed { index, photo ->
        put(featureImageTag(index), PendingPhoto(photo, featureType = name).toTagValue())
    }
}

/** The built-in drawable of a preset's [icon] name, if any. The schema uses drawable names
 *  ("preset_temaki_bench"); iD-style names ("temaki-bench") are accepted too, as in the old app. */
fun presetIconDrawable(icon: String?): DrawableResource? {
    if (icon.isNullOrBlank()) return null
    return Res.allDrawableResources[icon]
        ?: Res.allDrawableResources["preset_" + icon.removePrefix("preset_").replace('-', '_')]
}

/** The URL of the workspace's custom icon for a preset's [icon] name, if any */
fun List<CustomIcon>.presetIconUrl(icon: String?): String? =
    if (icon.isNullOrBlank()) null
    else firstOrNull { it.name == icon && it.type == "feature-preset" }?.url

/** The preset a node with [tags] was added from: the one whose tags are all in [tags] (the node
 *  has more, e.g. ext:notes), the most specific one if several match (as the old app) */
fun List<FeaturePreset>.findPresetFor(tags: Map<String, String>): FeaturePreset? =
    filter { it.tags.isNotEmpty() && tags.entries.containsAll(it.tags.entries) }
        .maxByOrNull { it.tags.size }

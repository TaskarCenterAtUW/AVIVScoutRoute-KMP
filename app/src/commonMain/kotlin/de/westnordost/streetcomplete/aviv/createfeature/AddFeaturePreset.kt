package de.westnordost.streetcomplete.aviv.createfeature

import de.westnordost.streetcomplete.aviv.longform.CustomIcon
import de.westnordost.streetcomplete.aviv.longform.FeaturePreset
import de.westnordost.streetcomplete.aviv.workspace.CurrentWorkspaceStore
import de.westnordost.streetcomplete.aviv.workspace.WorkspaceDetailsStore
import de.westnordost.streetcomplete.aviv.workspace.parseLongForm
import de.westnordost.streetcomplete.data.ObjectTypeRegistry
import de.westnordost.streetcomplete.data.osm.edits.ElementEditType
import de.westnordost.streetcomplete.data.user.achievements.EditTypeAchievement
import de.westnordost.streetcomplete.resources.Res
import de.westnordost.streetcomplete.resources.aviv_add_new_feature
import de.westnordost.streetcomplete.resources.ic_aviv_pin_new
import de.westnordost.streetcomplete.util.logs.Log

/** The edit type of every node added with "Add new feature" (as in the old app): one type for all
 *  presets, so that an edit not uploaded yet can always be read back, however the workspace's
 *  presets change meanwhile. */
object AddFeaturePreset : ElementEditType {
    override val icon = Res.drawable.ic_aviv_pin_new
    override val title = Res.string.aviv_add_new_feature
    override val wikiLink: String? = null
    override val achievements = emptyList<EditTypeAchievement>()
    override val changesetComment = "Add new feature"
    override val visibilityEditable = false
}

/** Edit types of AVIV that aren't quests (registered in upstream's AllEditTypes, so that their
 *  edits can be read back from the database) */
class AvivEditTypeRegistry : ObjectTypeRegistry<ElementEditType>(listOf(0 to AddFeaturePreset))

/** The feature presets and custom icons of the current workspace's long form. Read once: opening
 *  another workspace restarts the app (and with it this). */
class FeaturePresetsSource(
    private val currentWorkspaceStore: CurrentWorkspaceStore,
    private val workspaceDetailsStore: WorkspaceDetailsStore,
) {
    private val longForm by lazy {
        try {
            currentWorkspaceStore.current?.let { workspaceDetailsStore.get(it) }?.parseLongForm()
        } catch (e: Exception) {
            Log.w(TAG, "Could not read the feature presets", e)
            null
        }
    }

    val presets: List<FeaturePreset> get() = longForm?.featurePresets.orEmpty().filter { it.tags.isNotEmpty() }

    val customIcons: List<CustomIcon> get() = longForm?.customIcons.orEmpty()

    private companion object {
        const val TAG = "FeaturePresetsSource"
    }
}

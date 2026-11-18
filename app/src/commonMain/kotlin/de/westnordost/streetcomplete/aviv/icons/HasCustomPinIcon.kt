package de.westnordost.streetcomplete.aviv.icons

/** A quest type whose map pin shows an icon downloaded at runtime instead of its built-in
 *  [icon][de.westnordost.streetcomplete.data.quest.QuestType.icon]. The built-in icon is shown
 *  until the download finishes, and stays if it fails. */
interface HasCustomPinIcon {
    val customPinIconUrl: String?
}

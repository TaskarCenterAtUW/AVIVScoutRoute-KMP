package de.westnordost.streetcomplete.aviv

/** Switches for the upstream StreetComplete features that AVIV ScoutRoute doesn't use.
 *
 *  We hide upstream features instead of deleting them (plan §3): deleted upstream code is what
 *  made the old fork impossible to merge. Every place that checks this is listed in
 *  `.claude/UPSTREAM_TOUCHPOINTS.md`. */
object AvivFeatures {
    /** Hides: upstream quests and overlays, the intro tutorial, the OSM login prompt and the
     *  profile / about / team mode menu entries, the stars counter and the messages button. */
    val hideUpstreamFeatures: Boolean = true
}

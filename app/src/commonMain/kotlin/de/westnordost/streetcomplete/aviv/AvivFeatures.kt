package de.westnordost.streetcomplete.aviv

/** Switches for the upstream StreetComplete features that AVIV ScoutRoute doesn't use.
 *
 *  We hide upstream features instead of deleting them (plan §3): deleted upstream code is what
 *  made the old fork impossible to merge. Every place that checks this is listed in
 *  `.claude/UPSTREAM_TOUCHPOINTS.md`. */
object AvivFeatures {
    /** Hides upstream's quests (incl. note quests), overlays, tutorial, OSM login and its
     *  statistics, profile / about / team mode, stars counter, messages, some settings.
     *  Always true in the app; upstream tests of the hidden behaviour switch it off while they run. */
    var hideUpstreamFeatures: Boolean = true
}

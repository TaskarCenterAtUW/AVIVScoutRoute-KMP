package de.westnordost.streetcomplete.aviv.data

import de.westnordost.streetcomplete.aviv.conflicts.DiscardedEditNoticesTable
import de.westnordost.streetcomplete.aviv.conflicts.PendingTagConflictsTable
import de.westnordost.streetcomplete.aviv.photos.PhotoUploadFailuresTable
import de.westnordost.streetcomplete.data.Database
import de.westnordost.streetcomplete.data.DatabaseConfigurator
import de.westnordost.streetcomplete.data.StreetCompleteDatabaseConfigurator

/** Upstream's database plus AVIV's own tables, each with its own schema version, so that neither
 *  has to touch the other's version numbers: the stored version is
 *  `upstream version * 100 + AVIV version` (e.g. 2201 = upstream 22, AVIV 1). A database from
 *  before AVIV had tables (version < 100) is upstream's version with AVIV version 0. */
object AvivDatabaseConfigurator : DatabaseConfigurator {
    private val upstream: DatabaseConfigurator = StreetCompleteDatabaseConfigurator

    /** bump this (and add a step to [upgradeAviv]) when an AVIV table changes */
    const val AVIV_VERSION = 2

    override val version: Int get() = combinedVersion(upstream.version, AVIV_VERSION)

    override fun onCreate(db: Database) {
        upstream.onCreate(db)
        upgradeAviv(db, 0)
    }

    override fun onUpgrade(db: Database, oldVersion: Int) {
        val (oldUpstream, oldAviv) = splitVersion(oldVersion)
        if (oldUpstream < upstream.version) upstream.onUpgrade(db, oldUpstream)
        if (oldAviv < AVIV_VERSION) upgradeAviv(db, oldAviv)
    }

    private fun upgradeAviv(db: Database, oldVersion: Int) {
        if (oldVersion < 1) {
            // F6: tag conflicts held for the user, notices about discarded edits
            db.exec(PendingTagConflictsTable.CREATE)
            db.exec(DiscardedEditNoticesTable.CREATE)
        }
        if (oldVersion < 2) {
            // photos that failed to upload, counted per edit
            db.exec(PhotoUploadFailuresTable.CREATE)
        }
    }
}

internal fun combinedVersion(upstream: Int, aviv: Int): Int = upstream * 100 + aviv

/** (upstream version, AVIV version) of a stored database version, see [AvivDatabaseConfigurator] */
internal fun splitVersion(version: Int): Pair<Int, Int> =
    if (version < 100) version to 0 else version / 100 to version % 100

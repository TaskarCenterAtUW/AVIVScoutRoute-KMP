package de.westnordost.streetcomplete.data.osm.edits.upload

import de.westnordost.streetcomplete.ApplicationConstants
import de.westnordost.streetcomplete.ApplicationConstants.EDIT_ACTIONS_NOT_ALLOWED_TO_USE_LOCAL_CHANGES
import de.westnordost.streetcomplete.data.ConflictException
import de.westnordost.streetcomplete.data.osm.edits.ElementEdit
import de.westnordost.streetcomplete.data.osm.edits.ElementIdProvider
import de.westnordost.streetcomplete.aviv.conflicts.HeldForConflictResolutionException
import de.westnordost.streetcomplete.aviv.conflicts.TagConflictHandler
import de.westnordost.streetcomplete.aviv.conflicts.rebuiltAgainst
import de.westnordost.streetcomplete.data.osm.edits.update_tags.StringMapChanges
import de.westnordost.streetcomplete.data.osm.edits.update_tags.UpdateElementTagsAction
import de.westnordost.streetcomplete.data.osm.edits.update_tags.changesApplied
import de.westnordost.streetcomplete.data.osm.edits.update_tags.isGeometrySubstantiallyDifferent
import de.westnordost.streetcomplete.data.osm.edits.upload.changesets.OpenChangesetsManager
import de.westnordost.streetcomplete.data.osm.mapdata.ElementType
import de.westnordost.streetcomplete.data.osm.mapdata.ChangesetTooLargeException
import de.westnordost.streetcomplete.data.osm.mapdata.MapDataApiClient
import de.westnordost.streetcomplete.data.osm.mapdata.MapDataChanges
import de.westnordost.streetcomplete.data.osm.mapdata.MapDataSource
import de.westnordost.streetcomplete.data.osm.mapdata.MapDataUpdates
import de.westnordost.streetcomplete.data.osm.mapdata.Node
import de.westnordost.streetcomplete.data.osm.mapdata.RemoteMapDataRepository
import de.westnordost.streetcomplete.data.osm.mapdata.Way
import de.westnordost.streetcomplete.util.Mockable

@Mockable
class ElementEditUploader(
    private val changesetManager: OpenChangesetsManager,
    private val mapDataApi: MapDataApiClient,
    private val mapDataSource: MapDataSource,
    // AVIV (F6): instead of dropping a whole tag edit when some of its tags collide with a
    // concurrent edit, the app's values win or the edit is held for the user, see
    // aviv/conflicts/TagConflictHandler.kt. null = upstream's behaviour (and its tests).
    private val tagConflictHandler: TagConflictHandler? = null,
) {

    /** Apply the given change to the given element and upload it
     *
     *  @throws ConflictException if element has been changed server-side in an incompatible way
     *  @throws IllegalArgumentException if element edit produces invalid data (e.g. if
     *          key or value of any OSM tag is too long)
     *  @throws HeldForConflictResolutionException (AVIV) if the edit was held for the user to
     *          resolve its tag conflicts; nothing was uploaded
     */
    suspend fun upload(edit: ElementEdit, getIdProvider: () -> ElementIdProvider): MapDataUpdates {
        // certain edit types don't allow building changes on top of cached map data
        val mustUseRemoteData = edit.action::class in EDIT_ACTIONS_NOT_ALLOWED_TO_USE_LOCAL_CHANGES

        return if (mustUseRemoteData) {
            uploadUsingRemoteRepo(edit, getIdProvider)
        } else {
            // we first try to apply the changes onto the element cached locally, then upload...
            try {
                val localChanges = edit.action.createUpdates(mapDataSource, getIdProvider())
                try {
                    uploadChanges(edit, localChanges, false)
                }
                // changeset already too large -> try again with new changeset
                catch (e: ChangesetTooLargeException) {
                    uploadChanges(edit, localChanges, true)
                }
            }
            // ...but this can fail for various reasons:
            // - the changeset is already closed on remote
            // - the element was modified on remote in the meantime
            // - there's a conflict when applying the change to the locally cached element
            // - the element does not exist in the local database (cache was deleted)
            //
            // In any case -> try again with remote data
            catch (e: ConflictException) {
                uploadUsingRemoteRepo(edit, getIdProvider)
            }
        }
    }

    /**
     *  Apply the given edit to data downloaded ad-hoc from remote, then upload it.
     *
     *  @throws ConflictException if element has been changed on remote in an incompatible way
     * */
    private suspend fun uploadUsingRemoteRepo(edit: ElementEdit, getIdProvider: () -> ElementIdProvider): MapDataUpdates {
        // AVIV (F6)
        val action = edit.action
        if (tagConflictHandler != null && action is UpdateElementTagsAction) {
            return backfillMapDataUpdates(uploadTagChangesUsingRemoteRepo(edit, action, tagConflictHandler))
        }

        // If a conflict is thrown here, it definitely means that the element has been changed on
        // remote in an incompatible way. So, we don't catch the exception but exit
        val remoteChanges = edit.action.createUpdates(RemoteMapDataRepository(mapDataApi), getIdProvider())

        val updates = try {
            uploadChanges(edit, remoteChanges, false)
        }
        // probably changeset was closed -> try again once with new changeset
        catch (e: ConflictException) {
            uploadChanges(edit, remoteChanges, true)
        }
        // changeset too large -> also try again once with new changeset
        catch (e: ChangesetTooLargeException) {
            uploadChanges(edit, remoteChanges, true)
        }

        // We need to backfill any updates of ways which include nodes that we don't have in the
        // local database already with these nodes from remote. Otherwise, when new nodes have been
        // added to the updated way, we'd end up with incomplete ways.
        // We only need to do that in this method because when just uploading local changes without
        // conflict, there can't be any new elements referenced by the updated way except those we
        // added ourselves and thus already know.
        return backfillMapDataUpdates(updates)
    }

    /** AVIV (F6): like upstream's remote path for a tag edit, but tags that collide with a
     *  concurrent edit don't drop the whole edit: the app's values win, or the edit is held for
     *  the user (see [TagConflictHandler]). An element that was deleted or whose shape changed a
     *  lot is still a conflict that drops the edit, as upstream. */
    private suspend fun uploadTagChangesUsingRemoteRepo(
        edit: ElementEdit,
        action: UpdateElementTagsAction,
        handler: TagConflictHandler,
    ): MapDataUpdates {
        val original = action.originalElement
        val currentElement = when (original.type) {
            ElementType.NODE -> mapDataApi.getNode(original.id)
            ElementType.WAY -> mapDataApi.getWay(original.id)
            ElementType.RELATION -> mapDataApi.getRelation(original.id)
        } ?: throw ConflictException("Element deleted")

        if (isGeometrySubstantiallyDifferent(original, currentElement)) {
            throw ConflictException("Element geometry changed substantially")
        }

        val conflicts = action.changes.getConflictsTo(currentElement.tags).toList()
        val changes = when {
            conflicts.isEmpty() -> action.changes
            handler.isOverriding -> {
                // the app's values win: each as a change from the value on the server now
                val conflictingKeys = conflicts.mapTo(HashSet()) { it.key }
                StringMapChanges(action.changes.changes.map {
                    if (it.key in conflictingKeys) it.rebuiltAgainst(currentElement.tags[it.key]) else it
                })
            }
            else -> {
                handler.hold(edit, currentElement, conflicts)
                throw HeldForConflictResolutionException(currentElement)
            }
        }
        val mapDataChanges = MapDataChanges(modifications = listOf(currentElement.changesApplied(changes)))
        return try {
            uploadChanges(edit, mapDataChanges, false)
        }
        // probably changeset was closed -> try again once with new changeset
        catch (e: ConflictException) {
            uploadChanges(edit, mapDataChanges, true)
        }
        // changeset too large -> also try again once with new changeset
        catch (e: ChangesetTooLargeException) {
            uploadChanges(edit, mapDataChanges, true)
        }
    }

    private suspend fun uploadChanges(
        edit: ElementEdit,
        changes: MapDataChanges,
        newChangeset: Boolean
    ): MapDataUpdates {
        val changesetId = if (newChangeset) {
            changesetManager.createChangeset(edit.type, edit.source, edit.position)
        } else {
            changesetManager.getOrCreateChangeset(edit.type, edit.source, edit.position, edit.isNearUserLocation)
        }
        return mapDataApi.uploadChanges(changesetId, changes, ApplicationConstants::ignoreRelation)
    }

    /** Ensures that all nodes of all updated ways in [updates] are either already present in the
     *  local database or otherwise then also included in the result. */
    private suspend fun backfillMapDataUpdates(updates: MapDataUpdates): MapDataUpdates {
        val nodeIdsOfUpdatedWays = updates.updated
            .filterIsInstance<Way>()
            .flatMapTo(HashSet()) { it.nodeIds }

        val idsOfUpdatedNodes =
            updates.updated.filterIsInstance<Node>().mapTo(HashSet()) { it.id } +
            updates.idUpdates.map { it.newElementId }

        val nodeIdsThatMustBePresentInLocalData = nodeIdsOfUpdatedWays - idsOfUpdatedNodes

        val presentNodeIds = mapDataSource
            .getNodes(nodeIdsThatMustBePresentInLocalData)
            .mapTo(HashSet()) { it.id }

        val nodesThatMustBeFetchedFromRemote = nodeIdsThatMustBePresentInLocalData - presentNodeIds

        return if (nodesThatMustBeFetchedFromRemote.isNotEmpty()) {
            val nodes = nodesThatMustBeFetchedFromRemote.mapNotNull { mapDataApi.getNode(it) }
            updates.copy(updated = updates.updated + nodes)
        } else {
            updates
        }
    }
}

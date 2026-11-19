package de.westnordost.streetcomplete.aviv.workspace

import org.koin.core.scope.Scope

/** Base URL of the OSM API for upstream's OSM API clients: the OSM workspaces proxy of the
 *  current workspace's environment (the workspace itself is chosen by the X-Workspace header,
 *  see installTdeiAuth). Without a workspace, upstream's [fallback] (only until the app shell
 *  requires a workspace before the map is shown, Phase 2). */
fun Scope.workspaceOsmApiUrl(fallback: String): String =
    get<CurrentWorkspaceStore>().current?.environment?.osmUrl ?: fallback

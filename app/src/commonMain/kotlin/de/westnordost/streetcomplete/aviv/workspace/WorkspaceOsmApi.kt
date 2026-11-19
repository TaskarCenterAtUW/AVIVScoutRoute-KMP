package de.westnordost.streetcomplete.aviv.workspace

import org.koin.core.scope.Scope

/** Base URL of the OSM API for upstream's OSM API clients: the OSM workspaces proxy of the
 *  current workspace's environment (the workspace itself is chosen by the X-Workspace header,
 *  see installTdeiAuth). Without a workspace (login / workspace list shown), a host that can't
 *  exist, so that upstream's background sync never reaches the real OpenStreetMap. */
fun Scope.workspaceOsmApiUrl(fallback: String): String =
    if (!de.westnordost.streetcomplete.aviv.AvivFeatures.hideUpstreamFeatures) {
        fallback
    } else {
        get<CurrentWorkspaceStore>().current?.environment?.osmUrl ?: NO_WORKSPACE_OSM_API_URL
    }

/** ".invalid" is reserved, it never resolves (RFC 2606) */
const val NO_WORKSPACE_OSM_API_URL = "https://no-workspace.invalid/api/0.6/"

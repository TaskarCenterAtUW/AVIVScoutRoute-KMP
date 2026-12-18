package de.westnordost.streetcomplete.aviv.workspace

import de.westnordost.streetcomplete.BuildConfig

/** The TDEI environments. Ported unchanged from the old app's `WorkspaceConstants.kt`
 *  (`EnvironmentManager` comes with the login in Phase 2). */
enum class Environment(
    val workspaceBaseUrl: String,
    val tdeiBaseUrl: String,
    val osmUrl: String,
    val tdeiWebUrl: String,
    /** The Workspaces website: its login links open the app, see aviv/auth/LoginLink.kt */
    val workspacesWebUrl: String,
    /** Panoramax instance photos are uploaded to, with trailing slash */
    val panoramaxBaseUrl: String,
    val appUpdateVersionCheckUrl: String = APP_UPDATE_VERSION_CHECKER_URL,
    val firebaseUpdateUrl: String = FIREBASE_UPDATE_URL,
) {
    STAGE(
        "https://api.workspaces-stage.sidewalks.washington.edu/api/v1/workspaces",
        "https://portal-api-stage.tdei.us/api/v1",
        "https://osm-workspaces-proxy.azurewebsites.net/stage/api/0.6/",
        "https://portal-stage.tdei.us",
        "https://workspaces-stage.sidewalks.washington.edu",
        panoramaxBaseUrl = PANORAMAX_STAGE_BASE_URL,
    ),
    DEV(
        "https://api.workspaces-dev.sidewalks.washington.edu/api/v1/workspaces",
        "https://portal-api-dev.tdei.us/api/v1",
        "https://osm-workspaces-proxy.azurewebsites.net/dev/api/0.6/",
        "https://portal-dev.tdei.us",
        "https://workspaces-dev.sidewalks.washington.edu",
        panoramaxBaseUrl = PANORAMAX_DEV_BASE_URL,
    ),
    PROD(
        "https://api.workspaces.sidewalks.washington.edu/api/v1/workspaces",
        "https://portal-api.tdei.us/api/v1",
        "https://osm-workspaces-proxy.azurewebsites.net/prod/api/0.6/",
        "https://portal.tdei.us",
        "https://workspaces.sidewalks.washington.edu",
        panoramaxBaseUrl = PANORAMAX_PROD_BASE_URL,
    );

    /** Bearer token for [panoramaxBaseUrl]: each instance has its own (build secrets, see
     *  secrets.properties.example) */
    val panoramaxAccessToken: String get() = when (this) {
        DEV -> BuildConfig.PANORAMAX_DEV_ACCESS_TOKEN
        STAGE -> BuildConfig.PANORAMAX_STAGE_ACCESS_TOKEN
        PROD -> BuildConfig.PANORAMAX_PROD_ACCESS_TOKEN
    }
}

/** The force update config (the same for all environments, see aviv/update/AppUpdate.kt) */
internal const val APP_UPDATE_VERSION_CHECKER_URL =
    "https://raw.githubusercontent.com/TaskarCenterAtUW/asr-config/refs/heads/main/force-update/app-force-update.json"
private const val FIREBASE_UPDATE_URL =
    "https://appdistribution.firebase.google.com/testerapps"

private const val PANORAMAX_DEV_BASE_URL =
    "https://panoramax-dev-faaadghgcfgwcchk.westus2-01.azurewebsites.net/"
private const val PANORAMAX_STAGE_BASE_URL =
    "https://panoramax-stage-eubgh6hxgmf8ase5.westus2-01.azurewebsites.net/"
private const val PANORAMAX_PROD_BASE_URL =
    "https://panoramax-h8a0fha2ebcpgkdn.westus2-01.azurewebsites.net/"

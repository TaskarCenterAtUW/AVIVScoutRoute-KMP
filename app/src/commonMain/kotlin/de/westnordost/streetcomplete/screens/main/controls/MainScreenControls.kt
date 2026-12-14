package de.westnordost.streetcomplete.screens.main.controls

import de.westnordost.streetcomplete.aviv.AvivFeatures.hideUpstreamFeatures
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.Icon
import androidx.compose.material.LocalContentColor
import androidx.compose.material.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.dp
import de.westnordost.streetcomplete.data.overlays.Overlay
import de.westnordost.streetcomplete.screens.main.overlays.OverlaySelectionDropdownMenu
import de.westnordost.streetcomplete.ui.common.LargeCreateIcon
import de.westnordost.streetcomplete.ui.common.StopRecordingIcon
import de.westnordost.streetcomplete.ui.common.UndoIcon
import de.westnordost.streetcomplete.resources.Res
import de.westnordost.streetcomplete.resources.aviv_undo_edits
import de.westnordost.streetcomplete.resources.ic_undo_24
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** Map controls shown on top of the map, a.k.a. the map HUD */
@Composable
fun MainScreenControls(
    // clockwise:
    // stars counter
    starsCount: Int,
    isShowingStarsCurrentWeek: Boolean,
    isUploadingOrDownloading: Boolean,
    onToggleShowStarsCurrentWeek: () -> Unit,

    // messages button
    messagesCount: Int,
    onClickMessages: () -> Unit,

    // overlays button
    overlays: List<Overlay>,
    selectedOverlay: Overlay?,
    onSelectOverlay: (Overlay?) -> Unit,
    // Null once the tutorial is completed; the button then opens the overlay dropdown.
    onShowOverlaysTutorial: (() -> Unit)?,

    // main menu button
    shownUnsyncedEdits: Int,
    shownIndexInTeam: Int?,
    onClickMainMenu: () -> Unit,

    // zoom buttons
    showZoomButtons: Boolean,
    onClickZoomIn: () -> Unit,
    onClickZoomOut: () -> Unit,
    onZoomDrag: (Float) -> Unit,

    // compass button
    mapRotation: () -> Float,
    mapTilt: () -> Float,
    onClickCompass: () -> Unit,

    // location button
    locationState: LocationState?,
    isNavigationMode: Boolean,
    isFollowingPosition: Boolean,
    onClickLocation: () -> Unit,

    // (stop) record track button
    isRecordingTracks: Boolean,
    onClickStopTrackRecording: () -> Unit,

    // create button
    isCreateNodeEnabled: Boolean,
    onClickCreate: () -> Unit,

    // undo button
    hasEdits: Boolean,
    isUndoEnabled: Boolean,
    onClickUndo: () -> Unit,

    // scale bar
    metersPerDp: () -> Double,

    modifier: Modifier = Modifier,
    // AVIV: replaces the top controls (stars, messages, overlays, main menu) if not null
    avivTopControls: (@Composable () -> Unit)? = null,
) {
    var showOverlaysDropdown by remember { mutableStateOf(false) }

    // color for HUD elements without a background (e.g. scalebar, attribution button)
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colors.onSurface) {
        Box(modifier
            .fillMaxSize()
        ) {
            if (isCreateNodeEnabled) {
                Crosshair()
            }

            // AVIV: our own top controls instead of upstream's (they handle the window insets
            // themselves: the bar's background goes behind the status bar, like in the old app)
            if (avivTopControls != null) Box(Modifier.align(Alignment.TopStart)) { avivTopControls() }

            Box(Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
            ) {

                // top-start controls
                if (avivTopControls == null && !hideUpstreamFeatures) Box(Modifier.align(Alignment.TopStart)) { // AVIV: no stars
                    // stars counter
                    StarsCounter(
                        count = starsCount,
                        modifier = Modifier
                            .defaultMinSize(minWidth = 96.dp)
                            .clickable(null, null, onClick = onToggleShowStarsCurrentWeek),
                        isCurrentWeek = isShowingStarsCurrentWeek,
                        showProgress = isUploadingOrDownloading
                    )
                }

                // top-end controls
                if (avivTopControls == null) Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AnimatedVisibility(messagesCount > 0 && !hideUpstreamFeatures) { // AVIV: no messages
                        MessagesButton(
                            onClick = onClickMessages,
                            messagesCount = messagesCount
                        )
                    }
                    if (overlays.isNotEmpty()) {
                        Box {
                            OverlaySelectionButton(
                                onClick = {
                                    if (onShowOverlaysTutorial != null) onShowOverlaysTutorial()
                                    else showOverlaysDropdown = true
                                },
                                overlay = selectedOverlay
                            )
                            OverlaySelectionDropdownMenu(
                                expanded = showOverlaysDropdown,
                                onDismissRequest = { showOverlaysDropdown = false },
                                overlays = overlays,
                                onSelect = onSelectOverlay
                            )
                        }
                    }

                    MainMenuButton(
                        onClick = onClickMainMenu,
                        unsyncedEditsCount = shownUnsyncedEdits,
                        indexInTeam = shownIndexInTeam
                    )
                }

                // bottom controls
                Column(Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomStart)
                ) {
                    // AVIV (as in the old app): one traversal group, so a screen reader reaches
                    // the undo button first, then the map buttons on the right
                    Box(Modifier.fillMaxWidth().semantics { isTraversalGroup = true }) {
                        // bottom-end controls
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            horizontalAlignment = Alignment.End,
                        ) {
                            CompassButton(
                                onClick = onClickCompass,
                                rotation = { -mapRotation() },
                                tilt = mapTilt,
                            )
                            if (showZoomButtons) {
                                ZoomButtons(
                                    onZoomIn = onClickZoomIn,
                                    onZoomOut = onClickZoomOut,
                                    onZoomDrag = onZoomDrag
                                )
                            }
                            if (locationState != null) {
                                LocationStateButton(
                                    onClick = onClickLocation,
                                    state = locationState,
                                    isNavigationMode = isNavigationMode,
                                    isFollowing = isFollowingPosition,
                                )
                            }
                        }

                        if (isCreateNodeEnabled) {
                            MapButton(
                                onClick = onClickCreate,
                                modifier = Modifier
                                    .align(BiasAlignment(0.333f, 1f))
                                    .padding(4.dp),
                                colors = ButtonDefaults.buttonColors(
                                    backgroundColor = MaterialTheme.colors.secondaryVariant,
                                ),
                            ) {
                                LargeCreateIcon()
                            }
                        }

                        // bottom-start controls
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (isRecordingTracks) {
                                MapButton(
                                    onClick = onClickStopTrackRecording,
                                    colors = ButtonDefaults.buttonColors(
                                        backgroundColor = MaterialTheme.colors.secondaryVariant,
                                    ),
                                ) {
                                    StopRecordingIcon()
                                }
                            }

                            if (hasEdits) {
                                MapButton(
                                    onClick = onClickUndo,
                                    enabled = isUndoEnabled,
                                    modifier = if (hideUpstreamFeatures) Modifier.semantics { traversalIndex = -1f } else Modifier,
                                ) {
                                    // AVIV: it opens the edit history, so "Undo edits" as in the old app
                                    if (hideUpstreamFeatures) {
                                        Icon(painterResource(Res.drawable.ic_undo_24), stringResource(Res.string.aviv_undo_edits))
                                    } else {
                                        UndoIcon()
                                    }
                                }
                            }
                        }
                    }

                    // Expanded attribution can cover the scale bar and grow upwards over the map.
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(4.dp).height(48.dp),
                    ) {
                        ScaleBar(
                            metersPerDp = metersPerDp,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                // AVIV (as in the old app): not read out by screen readers
                                .then(if (hideUpstreamFeatures) Modifier.clearAndSetSemantics {} else Modifier)
                                .padding(horizontal = 12.dp),
                            alignment = Alignment.End,
                        )
                        AttributionButton(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .wrapContentHeight(Alignment.Bottom, unbounded = true)
                        )
                    }
                }
            }
        }
    }
}

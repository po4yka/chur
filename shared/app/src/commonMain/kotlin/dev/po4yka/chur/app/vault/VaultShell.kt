package dev.po4yka.chur.app.vault

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import dev.po4yka.chur.app.onboarding.guideTarget
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.po4yka.chur.app.ActiveOperation
import dev.po4yka.chur.app.AutoLock
import dev.po4yka.chur.app.Notice
import dev.po4yka.chur.app.privateKeyboardOptions
import dev.po4yka.chur.app.publicshell.utilityText
import dev.po4yka.chur.app.secretKeyboardOptions
import dev.po4yka.chur.app.theme.AlbumsGlyph
import dev.po4yka.chur.app.theme.ChurPage
import dev.po4yka.chur.app.theme.ChurSize
import dev.po4yka.chur.app.theme.ChurSpacing
import dev.po4yka.chur.app.theme.DestructiveButton
import dev.po4yka.chur.app.theme.DeleteGlyph
import dev.po4yka.chur.app.theme.ExportGlyph
import dev.po4yka.chur.app.theme.IntegrityGlyph
import dev.po4yka.chur.app.theme.LibraryGlyph
import dev.po4yka.chur.app.theme.LocalChurColors
import dev.po4yka.chur.app.theme.LocalChurMotion
import dev.po4yka.chur.app.theme.LockGlyph
import dev.po4yka.chur.app.theme.PlusGlyph
import dev.po4yka.chur.app.theme.PrimaryAction
import dev.po4yka.chur.app.theme.SearchGlyph
import dev.po4yka.chur.app.theme.SettingsGlyph
import dev.po4yka.chur.app.theme.churOutlinedTextFieldColors
import dev.po4yka.chur.ffi.AlbumSummary
import dev.po4yka.chur.ffi.ObjectProjection
import dev.po4yka.chur.ffi.QuerySort
import dev.po4yka.chur.ffi.SlotSummary
import dev.po4yka.chur.ffi.SharingIdentity
import dev.po4yka.chur.ffi.SharingMember
import dev.po4yka.chur.ffi.SharingOverview
import dev.po4yka.chur.ffi.SharingPermission
import dev.po4yka.chur.ffi.SharingRecipient
import dev.po4yka.chur.sync.PeerSyncStatus

enum class VaultDestination(private val englishLabel: String, private val russianLabel: String) {
    LIBRARY("Library", "Библиотека"),

    ALBUMS("Albums", "Альбомы"),

    SEARCH("Search", "Поиск"),

    SETTINGS("Settings", "Настройки"),
    ;

    val label: String get() = utilityText(englishLabel, russianLabel)
}

data class VaultUiState(
    val destination: VaultDestination = VaultDestination.LIBRARY,
    val tiles: List<LibraryTile> = emptyList(),
    val albums: List<AlbumSummary> = emptyList(),
    val searchTerms: String = "",
    val searchContext: BrowseSearchScope? = null,
    val contentIndex: dev.po4yka.chur.app.ContentIndexState = dev.po4yka.chur.app.ContentIndexState(available = false),
    val slots: List<SlotSummary> = emptyList(),
    val reencryptionNotice: String? = null,
    val openAlbum: AlbumSummary? = null,
    val libraryScopeTitle: String? = null,
    val trashOpen: Boolean = false,
    val mediaView: ContentView = ContentView.GRID,
    val thumbnailsConcealed: Boolean = true,
    val albumView: ContentView = ContentView.LIST,
    val sort: QuerySort = QuerySort.CAPTURE_DESC,
    val kinds: Int = 0,
    val albumOrder: AlbumOrder = AlbumOrder.MANUAL,
    val albumFilter: String = "",
    val notice: Notice? = null,
    val operation: ActiveOperation? = null,
    val deviceSlotAvailable: Boolean = false,
    val deviceSlotStrict: Boolean? = null,
    val appLockEnabled: Boolean = false,
    val autoLock: AutoLock = AutoLock.DEFAULT,
    val deviceControlAvailable: Boolean = false,
    val quickSettingsLockAvailable: Boolean = false,
    val quickSettingsLockBusy: Boolean = false,
    val quickSettingsLockMessage: String? = null,
    val selectedCount: Int = 0,
    val selectionIds: Set<String> = emptySet(),
    val canLoadMore: Boolean = false,
    val sync: PeerSyncStatus? = null,
    val peerInvitation: dev.po4yka.chur.app.PeerInvitationInput = dev.po4yka.chur.app.PeerInvitationInput(),
    val devicePairing: DevicePairingUiState = DevicePairingUiState(),
    val systemSecurity: String? = null,
    val recentlyAdded: Boolean = false,
)

data class VaultActions(
    val publicSettingsContent: @Composable () -> Unit = {},
    val onDestination: (VaultDestination) -> Unit,
    val onOpen: (ObjectProjection) -> Unit,
    val onToggleSelection: (ObjectProjection) -> Unit,
    val onImport: () -> Unit,
    val onSearch: (String) -> Unit,
    val onIndexContent: () -> Unit = {},
    val onRebuildContentIndex: () -> Unit = {},
    val onCancelContentIndex: () -> Unit = {},
    val onClearContentIndex: () -> Unit = {},
    val onOpenAlbum: (AlbumSummary) -> Unit,
    val onCloseAlbum: () -> Unit,
    val onCreateAlbum: () -> Unit,
    val onShowAllMedia: () -> Unit = {},
    val onShowFavorites: () -> Unit = {},
    val onOpenPrivateNotes: (() -> Unit)? = null,
    val onShowTags: () -> Unit = {},
    val onShowTrash: () -> Unit = {},
    val onShowQuarantine: () -> Unit = {},
    val onEmptyTrash: () -> Unit = {},
    val onDeleteDamagedFiles: () -> Unit = {},
    val onRestoreTrash: () -> Unit = {},
    val onRenameAlbum: (AlbumSummary, String) -> Unit = { _, _ -> },
    val onDeleteAlbum: (AlbumSummary) -> Unit = {},
    val onExportAlbum: (AlbumSummary) -> Unit = {},
    val onEncryptedExportAlbum: (AlbumSummary) -> Unit = {},
    val onMoveAlbum: (AlbumSummary, AlbumSummary?, AlbumSummary?) -> Unit = { _, _, _ -> },
    val onMoveAlbumMember: (ObjectProjection, ObjectProjection?) -> Unit = { _, _ -> },
    val onDropMediaIntoAlbum: (List<ObjectProjection>, AlbumSummary?) -> Unit = { _, _ -> },
    val onLoadMore: () -> Unit = {},
    val onVisibleMediaChanged: (Set<String>) -> Unit = {},
    val onLock: () -> Unit,
    val onPanic: () -> Unit = onLock,
    val onVerifyAll: () -> Unit,
    val onCheckSystemSecurity: () -> Unit = {},
    val onAddRecoverySlot: () -> Unit,
    val onChangePassword: (String) -> Unit,
    val onCreateBackup: () -> Unit = {},
    val onEncryptExternalFiles: (() -> Unit)? = null,
    val onImportArchive: () -> Unit = {},
    val onRestoreArchive: () -> Unit = {},
    val onCreateSecondIdentity: () -> Unit = {},
    val onAddDeviceSlot: () -> Unit = {},
    val onToggleDeviceSlotPolicy: () -> Unit = {},
    val onToggleAppLock: () -> Unit = {},
    val onSetAutoLock: (AutoLock) -> Unit = {},
    val onDeviceControl: () -> Unit = {},
    val onAddQuickSettingsLock: () -> Unit = {},
    val onSelectLoadedItems: () -> Unit = {},
    val onClearSelection: () -> Unit = {},
    val onExportSelection: () -> Unit = {},
    val onEncryptedExportSelection: () -> Unit = {},
    val onAddSelectionToAlbum: () -> Unit = {},
    val onMoveSelectionToAlbum: () -> Unit = {},
    val onTagSelection: () -> Unit = {},
    val onSetSelectionFavorite: (Boolean) -> Unit = {},
    val onRemoveSelectionFromAlbum: () -> Unit = {},
    val onDeleteSelection: () -> Unit = {},
    val onRestoreSelection: () -> Unit = {},
    val onMediaViewChange: (ContentView) -> Unit = {},
    val onThumbnailsConcealedChange: (Boolean) -> Unit = {},
    val onAlbumViewChange: (ContentView) -> Unit = {},
    val onSortChange: (QuerySort) -> Unit = {},
    val onKindsChange: (Int) -> Unit = {},
    val onAlbumOrderChange: (AlbumOrder) -> Unit = {},
    val onAlbumFilterChange: (String) -> Unit = {},
    val onCancelOperation: () -> Unit = {},
    val onNoticeShown: (Long) -> Unit = {},
    val onListenPeer: (String) -> Unit = {},
    val onEditPeerInvitation: (String) -> Unit = {},
    val onConnectPeer: () -> Unit = {},
    val onStopPeer: () -> Unit = {},
    val onPrepareDevicePairing: () -> Unit = {},
    val onInspectDevicePairing: (String) -> Unit = {},
    val onApproveDevicePairing: (String, String) -> Unit = { _, _ -> },
    val onSavePairingApproval: () -> Unit = {},
    val onOpenPairingApproval: () -> Unit = {},
    val onLoadPairedDevices: () -> Unit = {},
    val onRevokePairedDevice: (dev.po4yka.chur.ffi.PairedDevice) -> Unit = {},
    val onAlbumRoot: () -> Unit = {},
    val onShowRecentlyAdded: () -> Unit = {},
)

internal fun VaultUiState.backStep(actions: VaultActions): (() -> Unit)? = when {
    selectedCount > 0 && operation != null -> ({})
    selectedCount > 0 -> actions.onClearSelection
    openAlbum != null -> actions.onCloseAlbum
    libraryScopeTitle != null -> actions.onShowAllMedia
    destination != VaultDestination.LIBRARY -> {
        { actions.onDestination(VaultDestination.LIBRARY) }
    }
    else -> null
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun VaultShell(
    state: VaultUiState,
    actions: VaultActions,
    systemBack: @Composable (enabled: Boolean, onBack: () -> Unit) -> Unit,
    searchFocusRequest: Long? = null,
    onNavigationBusyChange: (Boolean) -> Unit = {},
    browseSearchInPlatformChrome: Boolean = false,
) {
    var scopesExpanded by remember(state.destination, state.openAlbum?.id, state.selectedCount) { mutableStateOf(false) }
    var albumExportExpanded by remember(state.openAlbum?.id, state.selectedCount) { mutableStateOf(false) }
    val selectionIdentity = state.selectionIdentity()
    var selectionMenuExpanded by remember(selectionIdentity, state.operation != null) { mutableStateOf(false) }
    val selectionLease = remember(selectionIdentity, state.operation != null) { SelectionActionLease(selectionIdentity) }
    DisposableEffect(selectionLease) { onDispose { selectionLease.retire() } }
    val currentState by rememberUpdatedState(state)
    val currentActions by rememberUpdatedState(actions)
    fun selectionAction(command: (VaultActions) -> Unit) {
        if (!selectionMenuExpanded && selectionLease.canAct(currentState)) command(currentActions)
    }
    var settingsBusy by remember { mutableStateOf(false) }
    var albumsBusy by remember { mutableStateOf(false) }
    NavigationBusyEffect(scopesExpanded || albumExportExpanded || selectionMenuExpanded || settingsBusy || albumsBusy, onNavigationBusyChange)
    val colors = LocalChurColors.current
    val back = state.backStep(actions)
    systemBack(back != null) {
        when {
            selectionMenuExpanded -> selectionMenuExpanded = false
            state.selectedCount > 0 -> selectionAction { it.onClearSelection() }
            else -> back?.invoke()
        }
    }
    val notice = state.notice
    val settingsShown = state.openAlbum == null && state.destination == VaultDestination.SETTINGS
    LaunchedEffect(notice?.id, settingsShown) {
        if (settingsShown && notice?.pointsToSettings == true) actions.onNoticeShown(notice.id)
    }
    PlatformVaultScaffold(
        state = state,
        actions = actions,
        navigationBusy = settingsBusy || albumsBusy,
        topBar = {
            if (state.selectedCount > 0) {
                SelectionHeader(state, actions, enabled = state.operation == null && !selectionMenuExpanded,
                    onClearSelection = { selectionAction { it.onClearSelection() } })
            } else {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent),
                    title = {
                        IncomingContent(false, LocalChurMotion.current.stateDurationMillis) {
                            Text(state.openAlbum?.name ?: state.libraryScopeTitle ?: state.destination.label,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    },
                    navigationIcon = {
                        if (state.openAlbum != null || state.libraryScopeTitle != null) {
                            IconButton(onClick = {
                                if (state.openAlbum != null) actions.onCloseAlbum() else actions.onShowAllMedia()
                            }) {
                                Icon(
                                    dev.po4yka.chur.app.theme.BackGlyph,
                                    contentDescription = utilityText("Back", "Назад"),
                                )
                            }
                        }
                    },
                    actions = {
                        if (state.destination == VaultDestination.LIBRARY && state.openAlbum == null) {
                            Box {
                                TextButton(onClick = { scopesExpanded = true }) { Text(utilityText("Browse", "Обзор")) }
                                PrivateDropdownMenu(expanded = scopesExpanded,
                                    onDismissRequest = { scopesExpanded = false }) {
                                    DropdownMenuItem(text = { Text(utilityText("All media", "Все материалы")) }, onClick = {
                                        scopesExpanded = false; actions.onShowAllMedia()
                                    })
                                    DropdownMenuItem(text = { Text(utilityText("Recently added", "Недавно добавленные")) }, onClick = {
                                        scopesExpanded = false; actions.onShowRecentlyAdded()
                                    })
                                    actions.onOpenPrivateNotes?.let { openNotes ->
                                        DropdownMenuItem(text = { Text(utilityText("Private notes", "Приватные заметки")) }, onClick = {
                                            scopesExpanded = false; openNotes()
                                        })
                                    }
                                    DropdownMenuItem(text = { Text(utilityText("Favorites", "Избранное")) }, onClick = {
                                        scopesExpanded = false; actions.onShowFavorites()
                                    })
                                    DropdownMenuItem(text = { Text(utilityText("Tags…", "Метки…")) }, onClick = {
                                        scopesExpanded = false; actions.onShowTags()
                                    })
                                    DropdownMenuItem(text = { Text(utilityText("Trash", "Корзина")) }, onClick = {
                                        scopesExpanded = false; actions.onShowTrash()
                                    })
                                    DropdownMenuItem(text = { Text(utilityText("Quarantine", "Карантин")) }, onClick = {
                                        scopesExpanded = false; actions.onShowQuarantine()
                                    })
                                    if (state.trashOpen) DropdownMenuItem(
                                        text = { Text(utilityText("Restore all", "Восстановить всё")) },
                                        onClick = { scopesExpanded = false; actions.onRestoreTrash() },
                                    )
                                    if (state.trashOpen) DropdownMenuItem(
                                        text = { Text(utilityText("Empty trash", "Очистить корзину")) },
                                        onClick = { scopesExpanded = false; actions.onEmptyTrash() },
                                    )
                                }
                            }
                        }
                        state.openAlbum?.let { album ->
                            Box {
                                TextButton(enabled = state.operation == null, onClick = { albumExportExpanded = true }) {
                                    Text(utilityText("Export album", "Экспорт альбома"))
                                }
                                PrivateDropdownMenu(expanded = albumExportExpanded, onDismissRequest = { albumExportExpanded = false }) {
                                    DropdownMenuItem(text = { Text(utilityText("Unencrypted folder", "Папка без шифрования")) }, onClick = {
                                        albumExportExpanded = false; actions.onExportAlbum(album)
                                    })
                                    DropdownMenuItem(text = { Text(utilityText("Encrypted archive…", "Зашифрованный архив…")) }, onClick = {
                                        albumExportExpanded = false; actions.onEncryptedExportAlbum(album)
                                    })
                                }
                            }
                        }
                        LockControl(onLock = actions.onLock, onPanic = actions.onPanic)
                    },
                )
            }
        },
        bottomBar = {
            if (state.selectedCount > 0) {
                SelectionActions(state, selectionMenuExpanded,
                    onExpandedChange = { expanded ->
                        if (!expanded || selectionLease.canAct(currentState)) selectionMenuExpanded = expanded
                    },
                    onAction = { command -> selectionAction(command) },
                )
            } else NavigationBar(containerColor = Color.Transparent, tonalElevation = 0.dp) {
                VaultDestination.entries.forEach { destination ->
                    NavigationBarItem(
                        selected = state.destination == destination && state.openAlbum == null,
                        onClick = { actions.onDestination(destination) },
                        icon = { Icon(glyphFor(destination), contentDescription = null) },
                        label = { Text(destination.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = colors.accent,
                            selectedTextColor = colors.ink,
                            indicatorColor = colors.accentSoft,
                            unselectedIconColor = colors.inkMuted,
                            unselectedTextColor = colors.ink,
                        ),
                    )
                }
            }
        },
        snackbarHost = { NoticeHost(notice, actions.onNoticeShown) },
        floatingActionButton = {
            if (state.operation == null && state.selectedCount == 0 &&
                state.tiles.isNotEmpty() &&
                ((state.destination == VaultDestination.LIBRARY &&
                    (state.libraryScopeTitle == null || state.recentlyAdded)) ||
                    state.openAlbum != null)
            ) {
                FloatingActionButton(onClick = actions.onImport, modifier = Modifier.guideTarget("import")) {
                    Icon(PlusGlyph, contentDescription = utilityText("Import", "Импорт"))
                }
            } else if (
                state.selectedCount == 0 &&
                state.destination == VaultDestination.ALBUMS &&
                state.openAlbum == null
            ) {
                FloatingActionButton(onClick = actions.onCreateAlbum) {
                    Icon(PlusGlyph, contentDescription = utilityText("New album", "Новый альбом"))
                }
            }
        },
    ) { padding ->
        BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(padding)) {
            val motion = LocalChurMotion.current
            val location = Triple(state.destination, state.openAlbum?.id, state.libraryScopeTitle)
            val progressMaxHeight = maxHeight / 2
            Column(Modifier.fillMaxSize()) {
                IncomingContent(location, motion.navigationDurationMillis, Modifier.weight(1f).fillMaxWidth()) {
                    val bottomInset = if (state.operation == null) LocalVaultBottomInset.current else 0.dp
                    CompositionLocalProvider(LocalVaultBottomInset provides bottomInset) {
                        when {
                            state.openAlbum != null || state.destination == VaultDestination.LIBRARY ->
                                androidx.compose.runtime.key(state.recentlyAdded) {
                                    LibraryBody(state, actions, state.mediaView, actions.onMediaViewChange, browseSearchInPlatformChrome)
                                }
                            state.destination == VaultDestination.ALBUMS ->
                                AlbumOrganizer(state.albums, actions, state.albumView, actions.onAlbumViewChange,
                                    state.albumOrder, actions.onAlbumOrderChange,
                                    state.albumFilter, actions.onAlbumFilterChange,
                                    onNavigationBusyChange = { albumsBusy = it })
                            state.destination == VaultDestination.SEARCH ->
                                SearchBody(state, actions, state.mediaView, actions.onMediaViewChange, searchFocusRequest)
                            else -> SettingsBody(state, actions, onNavigationBusyChange = { settingsBusy = it })
                        }
                    }
                }
                state.operation?.let { operation ->
                    IncomingContent(operation.id, motion.stateDurationMillis,
                        Modifier.fillMaxWidth().wrapContentWidth().widthIn(max = ChurSize.body).padding(bottom = LocalVaultBottomInset.current)
                            .heightIn(max = progressMaxHeight)
                            .padding(horizontal = ChurSpacing.gutter, vertical = ChurSpacing.two)) {
                        OperationProgressCard(operation, actions.onCancelOperation)
                    }
                }
            }
        }
    }

}

@Composable
private fun IncomingContent(identity: Any?, durationMillis: Int, modifier: Modifier = Modifier,
    content: @Composable () -> Unit) {
    val opacity = remember(identity) { Animatable(0f) }
    LaunchedEffect(opacity, durationMillis) { opacity.animateTo(1f, tween(durationMillis)) }
    Box(modifier.graphicsLayer { alpha = opacity.value }) { content() }
}

@Composable
internal fun NoticeHost(notice: Notice?, onShown: (Long) -> Unit, modifier: Modifier = Modifier) {
    val host = remember { SnackbarHostState() }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(notice?.id) {
        val shown = notice ?: return@LaunchedEffect
        if (shown.consumeSecurityHaptic()) haptics.performHapticFeedback(HapticFeedbackType.Reject)
        var ended = false
        try {
            val result = host.showSnackbar(
                message = shown.text,
                actionLabel = shown.action?.first,
                withDismissAction = shown.security,
                duration = if (shown.security) SnackbarDuration.Indefinite else SnackbarDuration.Short,
            )
            ended = true
            if (result == SnackbarResult.ActionPerformed) shown.action?.second?.invoke()
        } finally {
            if (ended || !shown.security) onShown(shown.id)
        }
    }
    SnackbarHost(host, modifier) { Snackbar(it, shape = RoundedCornerShape(10.dp)) }
}

@Composable
internal fun OperationProgressCard(
    operation: ActiveOperation,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalChurColors.current
    Card(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(ChurSpacing.gutter),
            verticalArrangement = Arrangement.spacedBy(ChurSpacing.two),
        ) {
            IncomingContent(Triple(operation.stage, operation.item, operation.cancelling),
                LocalChurMotion.current.stateDurationMillis,
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                Text(
                    operation.description,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.clearAndSetSemantics {
                        contentDescription = operation.spoken
                        liveRegion = LiveRegionMode.Polite
                    },
                )
            }
            val fraction = operation.fraction
            if (fraction == null) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.accent,
                    trackColor = colors.surfaceSunken,
                )
            } else {
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.accent,
                    trackColor = colors.surfaceSunken,
                )
            }
            if (operation.cancellable) {
                TextButton(onClick = onCancel, enabled = !operation.cancelling) {
                    Text(if (operation.cancelling) utilityText("Cancelling…", "Отмена…") else utilityText("Cancel", "Отмена"))
                }
            }
        }
    }
}

@Composable
internal fun LockControl(
    onLock: () -> Unit,
    onPanic: () -> Unit,
    tint: Color = LocalContentColor.current,
) {
    Box(
        modifier = Modifier.guideTarget("lock")
            .combinedClickable(
                onClick = onLock,
                onLongClick = onPanic,
                onLongClickLabel = utilityText("Lock immediately", "Немедленно заблокировать"),
            )
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction(utilityText("Lock immediately", "Немедленно заблокировать")) {
                        onPanic()
                        true
                    },
                )
            }
            .padding(ChurSpacing.three),
    ) {
        Icon(LockGlyph, contentDescription = utilityText("Lock now", "Заблокировать"), tint = tint)
    }
}

internal data class SelectionIdentity(
    val ids: Set<String>,
    val destination: VaultDestination,
    val album: String?,
    val scope: String?,
    val trash: Boolean,
    val search: String,
)

internal fun VaultUiState.selectionIdentity() = SelectionIdentity(
    selectionIds, destination, openAlbum?.id, libraryScopeTitle, trashOpen, searchTerms,
)

internal class SelectionActionLease(private val identity: SelectionIdentity) {
    private var active = true
    fun retire() { active = false }
    fun canAct(state: VaultUiState): Boolean = active && state.selectedCount > 0 &&
        state.operation == null && state.selectionIdentity() == identity
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionHeader(
    state: VaultUiState,
    actions: VaultActions,
    enabled: Boolean,
    onClearSelection: () -> Unit,
) {
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent),
        title = { Text(utilityText("${state.selectedCount} selected", "Выбрано: ${state.selectedCount}"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = {
            IconButton(onClick = onClearSelection, enabled = enabled) {
                Icon(dev.po4yka.chur.app.theme.BackGlyph, contentDescription = utilityText("Clear selection", "Снять выделение"))
            }
        },
        actions = { LockControl(onLock = actions.onLock, onPanic = actions.onPanic) },
    )
}

@Composable
private fun SelectionActions(
    state: VaultUiState,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onAction: ((VaultActions) -> Unit) -> Unit,
) {
    val enabled = state.operation == null
    Row(
        Modifier.fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .padding(horizontal = ChurSpacing.two, vertical = ChurSpacing.one),
        horizontalArrangement = Arrangement.spacedBy(ChurSpacing.two),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        @Composable
        fun Action(label: String, icon: ImageVector? = null, command: (VaultActions) -> Unit) {
            TextButton(
                enabled = enabled && !expanded,
                onClick = { onAction(command) },
                modifier = Modifier.weight(1f).heightIn(min = ChurSize.field),
                contentPadding = PaddingValues(horizontal = ChurSpacing.one, vertical = ChurSpacing.two),
            ) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (icon != null) Icon(icon, contentDescription = null)
                    Text(label, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        if (!state.trashOpen) {
            Action(utilityText("Export", "Экспорт"), ExportGlyph) { it.onExportSelection() }
            Action(utilityText("Add to album", "Добавить в альбом"), AlbumsGlyph) { it.onAddSelectionToAlbum() }
        } else Action(utilityText("Restore", "Восстановить")) { it.onRestoreSelection() }
        Action(if (state.trashOpen) utilityText("Delete permanently", "Удалить навсегда") else utilityText("Move to Trash", "В корзину"), DeleteGlyph) { it.onDeleteSelection() }
        Box(Modifier.weight(1f)) {
            TextButton(
                enabled = enabled && !expanded,
                onClick = { onExpandedChange(true) },
                modifier = Modifier.fillMaxWidth().heightIn(min = ChurSize.field),
                contentPadding = PaddingValues(horizontal = ChurSpacing.one, vertical = ChurSpacing.two),
            ) { Text(utilityText("More", "Ещё"), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelMedium) }
            PrivateDropdownMenu(expanded = expanded && enabled, onDismissRequest = { onExpandedChange(false) }) {
                fun choose(command: (VaultActions) -> Unit) {
                    onExpandedChange(false)
                    onAction(command)
                }
                DropdownMenuItem(text = { Text(utilityText("Select loaded items", "Выбрать загруженные")) },
                    onClick = { choose { it.onSelectLoadedItems() } })
                if (!state.trashOpen) {
                    DropdownMenuItem(text = { Text(utilityText("Encrypted archive…", "Зашифрованный архив…")) },
                        onClick = { choose { it.onEncryptedExportSelection() } })
                    if (state.openAlbum != null) DropdownMenuItem(text = { Text(utilityText("Move to album", "Переместить в альбом")) },
                        onClick = { choose { it.onMoveSelectionToAlbum() } })
                    DropdownMenuItem(text = { Text(utilityText("Tags", "Метки")) }, onClick = { choose { it.onTagSelection() } })
                    DropdownMenuItem(text = { Text(utilityText("Add to favorites", "В избранное")) },
                        onClick = { choose { it.onSetSelectionFavorite(true) } })
                    DropdownMenuItem(text = { Text(utilityText("Remove from favorites", "Убрать из избранного")) },
                        onClick = { choose { it.onSetSelectionFavorite(false) } })
                    if (state.openAlbum != null) DropdownMenuItem(text = { Text(utilityText("Remove from album", "Убрать из альбома")) },
                        onClick = { choose { it.onRemoveSelectionFromAlbum() } })
                }
            }
        }
    }
}

internal fun glyphFor(destination: VaultDestination) = when (destination) {
    VaultDestination.LIBRARY -> LibraryGlyph
    VaultDestination.ALBUMS -> AlbumsGlyph
    VaultDestination.SEARCH -> SearchGlyph
    VaultDestination.SETTINGS -> SettingsGlyph
}

@Composable
private fun LibraryBody(state: VaultUiState, actions: VaultActions,
    view: ContentView, onViewChange: (ContentView) -> Unit, browseSearchInPlatformChrome: Boolean) {
    val keyboard = LocalSoftwareKeyboardController.current
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val album = state.openAlbum
        val headerScroll = remember(album?.id) { ScrollState(0) }
        val path = remember(state.albums, album?.id) { albumPath(state.albums, album?.id) }
        val children = remember(state.albums, album?.id, state.albumOrder) {
            if (album == null) emptyList() else albumChildren(state.albums, album.id, state.albumOrder)
        }
        val visibleHeight = (maxHeight - LocalVaultBottomInset.current).coerceAtLeast(0.dp)
        val header = Modifier.fillMaxWidth().heightIn(max = visibleHeight / 2).verticalScroll(headerScroll)
        Column(modifier = Modifier.fillMaxSize()) {
            ChurPage(header) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
                    if (!browseSearchInPlatformChrome && !state.trashOpen) {
                        OutlinedTextField(
                            value = state.searchTerms,
                            onValueChange = actions.onSearch,
                            enabled = state.operation == null && state.selectedCount == 0,
                            singleLine = true,
                            label = { Text(if (album != null) utilityText("Search album", "Поиск по альбому") else utilityText("Search library", "Поиск по библиотеке")) },
                            placeholder = { Text(utilityText("Names, tags, or indexed text", "Названия, метки или распознанный текст"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            keyboardOptions = privateKeyboardOptions().copy(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                            trailingIcon = if (state.searchTerms.isNotEmpty()) ({
                                IconButton(onClick = { actions.onSearch("") },
                                    enabled = state.operation == null && state.selectedCount == 0,
                                    modifier = Modifier.semantics { contentDescription = utilityText("Clear search", "Очистить поиск") },
                                ) { Text("×", style = MaterialTheme.typography.titleLarge) }
                            }) else null,
                            modifier = Modifier.fillMaxWidth().padding(top = ChurSpacing.gutter),
                            colors = churOutlinedTextFieldColors(),
                        )
                    }
                    if (album != null && state.selectedCount == 0) {
                        AlbumBreadcrumbs(path, album, actions.onAlbumRoot, actions.onOpenAlbum, Modifier.fillMaxWidth())
                        AlbumChildren(children, actions.onOpenAlbum, Modifier.fillMaxWidth())
                    }
                    MediaPresentationControls(view, onViewChange, state.thumbnailsConcealed,
                        actions.onThumbnailsConcealedChange,
                        sort = state.sort.takeIf { state.selectedCount == 0 },
                        album = state.openAlbum != null, trash = state.trashOpen,
                        recentlyAdded = state.recentlyAdded, onSort = actions.onSortChange)
                    if (state.selectedCount == 0) MediaKindFilters(state.kinds, actions.onKindsChange)
                }
            }
            if (state.tiles.isEmpty()) {
                if (state.operation?.name == "import") Spacer(Modifier.weight(1f))
                else if (state.searchTerms.isBlank() && state.libraryScopeTitle == null && state.kinds == 0) EmptyLibrary(
                    onImport = actions.onImport.takeIf { state.operation == null },
                    albumName = album?.name,
                    modifier = Modifier.weight(1f),
                )
                else EmptyBrowseResult(
                    message = when {
                        state.searchTerms.isNotBlank() -> utilityText("No matching items. Try another word or remove a filter.", "Совпадений нет. Введите другое слово или снимите фильтр.")
                        state.kinds != 0 -> utilityText("No media matches these filters", "Подходящих материалов нет")
                        state.recentlyAdded -> utilityText("No recently added media. Import files to see them here.", "Недавно добавленных материалов нет. Импортируйте файлы.")
                        else -> utilityText("No media in ${state.libraryScopeTitle}", "Нет материалов в разделе «${state.libraryScopeTitle}»")
                    },
                    actionLabel = when {
                        state.searchTerms.isNotBlank() -> utilityText("Clear search", "Очистить поиск")
                        state.kinds != 0 -> utilityText("Clear filters", "Сбросить фильтры")
                        state.recentlyAdded -> utilityText("Import", "Импорт")
                        else -> utilityText("Show all media", "Показать все материалы")
                    },
                    onAction = when {
                        state.searchTerms.isNotBlank() -> ({ actions.onSearch("") })
                        state.kinds != 0 -> ({ actions.onKindsChange(0) })
                        state.recentlyAdded -> actions.onImport.takeIf { state.operation == null }
                        else -> actions.onShowAllMedia
                    },
                    modifier = Modifier.weight(1f),
                )
            } else {
                MediaBrowser(
                    tiles = state.tiles,
                    view = view,
                    onOpen = actions.onOpen,
                    onToggleSelection = actions.onToggleSelection,
                    onMove = if (state.openAlbum != null && state.sort == QuerySort.ALBUM_MANUAL &&
                        state.kinds == 0 && state.selectedCount == 0 && state.searchTerms.isBlank()) actions.onMoveAlbumMember else null,
                    albumTargets = state.albums.filterNot { it.id == state.openAlbum?.id },
                    onDropIntoAlbum = if (state.trashOpen) null else actions.onDropMediaIntoAlbum,
                    onLoadMore = if (state.canLoadMore) actions.onLoadMore else null,
                    onVisibleMediaChanged = actions.onVisibleMediaChanged,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun SearchBody(state: VaultUiState, actions: VaultActions,
    view: ContentView, onViewChange: (ContentView) -> Unit, focusRequest: Long?) {
    val colors = LocalChurColors.current
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(focusRequest) {
        if (focusRequest != null) {
            focusRequester.requestFocus()
            keyboard?.show()
        }
    }
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val headerHeight = if (state.operation == null) maxHeight / 2 else maxHeight * 0.4f
        Column(modifier = Modifier.fillMaxSize()) {
            ChurPage(Modifier.heightIn(max = headerHeight).verticalScroll(rememberScrollState())) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ChurSpacing.two)) {
                    OutlinedTextField(
                        value = state.searchTerms,
                        onValueChange = actions.onSearch,
                        enabled = state.selectedCount == 0 && state.operation == null,
                        singleLine = true,
                        label = { Text(utilityText("Search", "Поиск")) },
                        placeholder = { Text(utilityText("Names, tags, or indexed text", "Названия, метки или распознанный текст"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        keyboardOptions = privateKeyboardOptions(),
                        modifier = Modifier.fillMaxWidth()
                            .padding(top = if (state.operation == null) ChurSpacing.gutter else ChurSpacing.one)
                            .focusRequester(focusRequester).guideTarget("search", state.selectedCount == 0 && state.operation == null),
                        colors = churOutlinedTextFieldColors(),
                    )
                    ContentIndexControls(state.contentIndex, actions)
                    MediaPresentationControls(view, onViewChange, state.thumbnailsConcealed,
                        actions.onThumbnailsConcealedChange,
                        sort = state.sort.takeIf { state.selectedCount == 0 }, onSort = actions.onSortChange)
                    if (state.selectedCount == 0) MediaKindFilters(state.kinds, actions.onKindsChange)
                }
            }
            when {
                state.searchTerms.isBlank() -> Box(
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(bottom = LocalVaultBottomInset.current)
                        .wrapContentWidth().widthIn(max = ChurSize.body).padding(horizontal = ChurSpacing.gutter),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        utilityText("Search names, captions, tags, and indexed text.", "Поиск по названиям, подписям, меткам и распознанному тексту."),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.inkMuted,
                    )
                }
                state.tiles.isEmpty() -> EmptyBrowseResult(
                    message = utilityText("No matching items. Try another word or remove a filter.", "Совпадений нет. Введите другое слово или снимите фильтр."),
                    actionLabel = if (state.kinds != 0) utilityText("Clear filters", "Сбросить фильтры") else utilityText("Clear search", "Очистить поиск"),
                    onAction = if (state.kinds != 0) ({ actions.onKindsChange(0) }) else ({ actions.onSearch("") }),
                    modifier = Modifier.weight(1f),
                )
                else -> MediaBrowser(
                    tiles = state.tiles,
                    view = view,
                    onOpen = actions.onOpen,
                    onToggleSelection = actions.onToggleSelection,
                    albumTargets = state.albums,
                    onDropIntoAlbum = actions.onDropMediaIntoAlbum,
                    onLoadMore = if (state.canLoadMore) actions.onLoadMore else null,
                    onVisibleMediaChanged = actions.onVisibleMediaChanged,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun EmptyBrowseResult(message: String, actionLabel: String, onAction: (() -> Unit)?, modifier: Modifier) {
    Column(modifier.fillMaxWidth().wrapContentWidth().widthIn(max = ChurSize.form).padding(bottom = LocalVaultBottomInset.current).verticalScroll(rememberScrollState()).padding(ChurSpacing.gutter),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(ChurSpacing.two, Alignment.CenterVertically)) {
        Text(message, style = MaterialTheme.typography.bodyMedium, color = LocalChurColors.current.inkMuted, textAlign = TextAlign.Center)
        if (onAction != null) PrimaryAction(onClick = onAction) { Text(actionLabel) }
    }
}

@Composable
private fun SettingsBody(state: VaultUiState, actions: VaultActions, onNavigationBusyChange: (Boolean) -> Unit) {
    val colors = LocalChurColors.current
    var changingPassword by remember { mutableStateOf(false) }
    var confirmingDamagedDeletion by remember { mutableStateOf(false) }
    var askingRecovery by remember { mutableStateOf(false) }
    val hasRecovery = state.slots.any { it.slotType == 4 }
    var choosingAutoLock by remember { mutableStateOf(false) }
    var pairingBusy by remember { mutableStateOf(false) }
    NavigationBusyEffect(changingPassword || confirmingDamagedDeletion ||
        askingRecovery || choosingAutoLock || pairingBusy, onNavigationBusyChange)
    val accessSettings: LazyListScope.() -> Unit = {
        state.reencryptionNotice?.let { line ->
            item(key = "reencryption") {
                Text(line, style = MaterialTheme.typography.bodyMedium, color = colors.inkMuted)
            }
        }
        item { actions.publicSettingsContent() }
        item {
            Text(utilityText("Access", "Доступ"), style = MaterialTheme.typography.titleMedium, modifier = Modifier.guideTarget("unlock-method"))
        }
        items(state.slots, key = { it.id }) { slot ->
            Box(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(horizontal = ChurSpacing.gutter)) {
                    val family = when (slot.slotType) {
                        1 -> utilityText("Password", "Пароль")
                        4 -> utilityText("Recovery", "Восстановление")
                        5 -> utilityText("Peer device", "Сопряжённое устройство")
                        2, 3 -> slot.familyName
                        else -> utilityText("Unknown", "Неизвестный способ")
                    }
                    Text(family, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (slot.portable) {
                            utilityText("Portable: survives losing this device", "Подходит и при потере устройства")
                        } else {
                            utilityText("This device only", "Только на этом устройстве")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkMuted,
                    )
                }
            }
        }
        item {
            SettingsAction(
                utilityText("Change password or PIN", "Сменить пароль или ПИН-код"),
                { changingPassword = true },
                enabled = state.operation == null,
            )
        }
        item {
            SettingsAction(
                if (hasRecovery) utilityText("Replace recovery phrase", "Заменить фразу восстановления") else utilityText("Set up a recovery phrase", "Настроить фразу восстановления"),
                { askingRecovery = true },
                enabled = state.operation == null,
            )
        }
        if (state.deviceSlotAvailable) {
            item {
                SettingsAction(
                    if (state.deviceSlotStrict == true) {
                        utilityText("Unlock with this device's biometrics", "Разблокировка по биометрии устройства")
                    } else {
                        utilityText("Unlock with this device's screen lock", "Разблокировка средствами защиты экрана")
                    },
                    actions.onAddDeviceSlot,
                )
            }
            state.deviceSlotStrict?.let { strict ->
                item {
                    SettingsSwitch(
                        utilityText("Biometrics only", "Только биометрия"),
                        if (strict) {
                            utilityText(
                                "Unlocking with this device needs your biometrics. " +
                                    "Your screen lock can't open the vault.",
                                "Для разблокировки на этом устройстве нужна биометрия. " +
                                    "Код блокировки экрана не откроет хранилище.",
                            )
                        } else {
                            utilityText(
                                "Unlocking with this device also accepts your screen lock, " +
                                    "so anyone who knows it can open the vault.",
                                "Для разблокировки подходит и код блокировки экрана. " +
                                    "Любой, кто знает этот код, сможет открыть хранилище.",
                            )
                        },
                        checked = strict,
                        onToggle = actions.onToggleDeviceSlotPolicy,
                        enabled = state.operation == null,
                    )
                }
            }
        }
        item {
            ListItem(
                headlineContent = { Text(utilityText("Auto-lock", "Автоблокировка")) },
                supportingContent = { Text(state.autoLock.label) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.guideTarget("auto-lock").clickable(role = Role.Button) { choosingAutoLock = true },
            )
        }
        if (state.quickSettingsLockAvailable) item {
            SettingsAction(
                utilityText("Add Quick Settings lock", "Добавить блокировку в быстрые настройки"),
                actions.onAddQuickSettingsLock,
                enabled = !state.quickSettingsLockBusy,
            )
            Text(
                state.quickSettingsLockMessage ?: if (state.quickSettingsLockBusy) {
                    utilityText("Complete the request in Android.", "Подтвердите запрос Android.")
                } else {
                    utilityText(
                        "Lock Chur closes the open session without opening the app. " +
                            "The tile does not show whether a session is open.",
                        "Кнопка «Заблокировать Чур» завершает текущий сеанс без запуска приложения. " +
                            "Кнопка не показывает, открыт ли сеанс.",
                    )
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkMuted,
                modifier = Modifier.padding(horizontal = ChurSpacing.gutter),
            )
        }
        item {
            SettingsSwitch(
                utilityText("Lock whole app", "Блокировать всё приложение"),
                utilityText(
                    "Also hides public Notes until you unlock. " +
                        "Public Notes remain unencrypted on this device.",
                    "Публичные заметки также будут скрыты до разблокировки. " +
                        "На устройстве они остаются незашифрованными.",
                ),
                checked = state.appLockEnabled,
                onToggle = actions.onToggleAppLock,
            )
        }
    }
    val dataSettings: LazyListScope.() -> Unit = {
        item {
            Text(utilityText("Backup", "Резервное копирование"), style = MaterialTheme.typography.titleMedium)
        }
        item {
            SettingsAction(utilityText("Write a backup file", "Создать резервную копию"), actions.onCreateBackup, enabled = state.operation == null, modifier = Modifier.guideTarget("backup", state.operation == null))
        }
        actions.onEncryptExternalFiles?.let { encrypt ->
            item {
                SettingsAction(utilityText("Encrypt external files", "Зашифровать внешние файлы"), encrypt, enabled = state.operation == null)
            }
        }
        item {
            SettingsAction(utilityText("Import encrypted archive", "Импортировать зашифрованный архив"), actions.onImportArchive, enabled = state.operation == null)
        }
        item {
            SettingsAction(utilityText("Restore archive as a separate vault", "Восстановить архив как отдельное хранилище"), actions.onRestoreArchive, enabled = state.operation == null)
        }
        item {
            Text(
                utilityText(
                    "A backup file is opened by the password or recovery phrase it " +
                        "was written with. Changing either does not close an old file.",
                    "Резервную копию открывают пароль или фраза восстановления, действовавшие при её создании. " +
                        "Их замена не изменит доступ к старой копии.",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkMuted,
                modifier = Modifier.padding(horizontal = ChurSpacing.gutter),
            )
        }
        item {
            Text(utilityText("Integrity", "Целостность"), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = ChurSpacing.gutterMedium))
        }
        item {
            SettingsAction(utilityText("Verify every object", "Проверить все объекты"), actions.onVerifyAll, enabled = state.operation == null)
        }
        item {
            SettingsAction(utilityText("Delete damaged files", "Удалить повреждённые файлы"), { confirmingDamagedDeletion = true }, enabled = state.operation == null)
        }
        state.systemSecurity?.let { line ->
            item {
                ListItem(
                    headlineContent = { Text(utilityText("System security update", "Обновление безопасности системы")) },
                    supportingContent = { Text(line) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable(role = Role.Button, onClick = actions.onCheckSystemSecurity),
                )
            }
        }
        state.sync?.let { sync ->
            item { Text(utilityText("Devices and P2P sync", "Устройства и прямая синхронизация"), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = ChurSpacing.gutterMedium)) }
            item {
                DevicePairingCard(state.devicePairing, sync.canApprove, sync.busy || state.devicePairing.busy,
                    actions.onPrepareDevicePairing, actions.onInspectDevicePairing, actions.onApproveDevicePairing,
                    actions.onSavePairingApproval, actions.onOpenPairingApproval,
                    actions.onLoadPairedDevices, actions.onRevokePairedDevice,
                    onNavigationBusyChange = { pairingBusy = it })
            }
            item { PeerConnectionCard(sync, state.peerInvitation.text, actions.onEditPeerInvitation,
                actions.onListenPeer, actions.onConnectPeer, actions.onStopPeer) }
        }
        item {
            Text(utilityText("Another vault", "Другое хранилище"), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = ChurSpacing.gutterMedium))
        }
        item {
            SettingsAction(
                utilityText("Set up a second vault", "Создать второе хранилище"),
                actions.onCreateSecondIdentity,
                enabled = state.operation == null,
            )
        }
        item {
            Text(
                utilityText(
                    "A second vault has its own password, its own recovery, and " +
                        "nothing in common with this one. This feature is described " +
                        "in the store listing, so someone demanding your password may " +
                        "already know a second vault can exist.",
                    "У второго хранилища свои пароль и фраза восстановления. " +
                        "Оно независимо от этого хранилища. " +
                        "Возможность описана в магазине приложений. Человек, требующий ваш пароль, " +
                        "может знать о существовании второго хранилища.",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = colors.inkMuted,
                modifier = Modifier.padding(horizontal = ChurSpacing.gutter),
            )
        }
        if (state.deviceControlAvailable) {
            item {
                Text(utilityText("Advanced", "Дополнительно"), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = ChurSpacing.gutterMedium))
            }
            item {
                SettingsAction(utilityText("Control from computer", "Управление с компьютера"), actions.onDeviceControl, enabled = state.operation == null)
            }
        }
    }
    ChurPage(Modifier.fillMaxSize(), limit = ChurSize.page) { grid ->
        val contentPadding = PaddingValues(top = ChurSpacing.gutter, bottom = ChurSpacing.gutter + LocalVaultBottomInset.current)
        val spacing = Arrangement.spacedBy(ChurSpacing.two)
        if (grid.splitSettings) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(grid.gap)) {
                LazyColumn(Modifier.weight(1f), contentPadding = contentPadding, verticalArrangement = spacing, content = accessSettings)
                LazyColumn(Modifier.weight(1f), contentPadding = contentPadding, verticalArrangement = spacing, content = dataSettings)
            }
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(Modifier.widthIn(max = ChurSize.body).fillMaxSize(), contentPadding = contentPadding, verticalArrangement = spacing) {
                    accessSettings()
                    item { Spacer(Modifier.height(grid.groupSpacing - ChurSpacing.gutter)) }
                    dataSettings()
                }
            }
        }
    }
    if (confirmingDamagedDeletion) {
        PrivateAlertDialog(
            onDismissRequest = { confirmingDamagedDeletion = false },
            title = { Text(utilityText("Remove damaged copies from this device?", "Удалить повреждённые копии с этого устройства?")) },
            text = { Text(utilityText(
                "This removes all damaged copies from this device without using Trash. Other devices keep their copies. Sync with a device that has a healthy copy to recover the file.",
                "Все повреждённые копии на этом устройстве будут удалены без корзины. На других устройствах копии сохранятся. Для восстановления синхронизируйтесь с устройством, где есть исправная копия.",
            )) },
            confirmButton = {
                DestructiveButton(onClick = {
                    confirmingDamagedDeletion = false
                    actions.onDeleteDamagedFiles()
                }) { Text(utilityText("Remove local copies", "Удалить локальные копии")) }
            },
            dismissButton = { TextButton(onClick = { confirmingDamagedDeletion = false }) { Text(utilityText("Cancel", "Отмена")) } },
        )
    }
    if (askingRecovery) {
        PrivateAlertDialog(
            onDismissRequest = { askingRecovery = false },
            title = { Text(if (hasRecovery) utilityText("Replace recovery phrase?", "Заменить фразу восстановления?") else utilityText("Set up a recovery phrase?", "Настроить фразу восстановления?")) },
            text = {
                Text(
                    utilityText(
                        "A recovery phrase is 24 words that open this vault if you forget your password or " +
                            "PIN. It can't bring back items: if this device is lost and you have no backup " +
                            "file, they are gone. ",
                        "Фраза из 24 слов открывает хранилище, если вы забыли пароль или ПИН-код. " +
                            "Она не восстанавливает файлы: если вы потеряете устройство без резервной копии, " +
                            "файлы будут утрачены. ",
                    ) +
                        (
                            if (hasRecovery) {
                                utilityText(
                                    "After you confirm the new words, the current phrase stops opening this " +
                                        "vault. Backup files you wrote earlier still open with the current phrase. ",
                                    "После подтверждения новых слов старая фраза больше не откроет это хранилище. " +
                                        "Ранее созданные резервные копии по-прежнему открываются старой фразой. ",
                                )
                            } else {
                                ""
                            }
                        ) +
                        utilityText("Next, this device asks you to confirm it's you.", "Устройство попросит вас подтвердить личность."),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        askingRecovery = false
                        actions.onAddRecoverySlot()
                    },
                    enabled = state.operation == null,
                ) { Text(if (hasRecovery) utilityText("Replace", "Заменить") else utilityText("Continue", "Продолжить")) }
            },
            dismissButton = { TextButton(onClick = { askingRecovery = false }) { Text(utilityText("Cancel", "Отмена")) } },
        )
    }
    if (choosingAutoLock) {
        AutoLockDialog(
            current = state.autoLock,
            onChoose = {
                choosingAutoLock = false
                actions.onSetAutoLock(it)
            },
            onDismiss = { choosingAutoLock = false },
        )
    }
    if (changingPassword) {
        ChangePasswordDialog(
            enabled = state.operation == null,
            onChange = {
                actions.onChangePassword(it)
                changingPassword = false
            },
            onDismiss = { changingPassword = false },
        )
    }
}

@Composable
private fun AutoLockDialog(current: AutoLock, onChoose: (AutoLock) -> Unit, onDismiss: () -> Unit) {
    val colors = LocalChurColors.current
    PrivateAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(utilityText("Auto-lock", "Автоблокировка")) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(ChurSpacing.two),
            ) {
                Text(
                    utilityText(
                        "The vault locks after this long without activity while Chur is open. " +
                            "Looking at one photo or playing a video is not activity, so the vault " +
                            "can lock during either. An import or export keeps it open until it ends. " +
                            "Leaving Chur always locks the vault at once and stops playback.",
                        "Хранилище блокируется через выбранное время бездействия, пока Чур открыт. " +
                            "Просмотр фото и воспроизведение видео не считаются действиями. " +
                            "Во время импорта или экспорта хранилище остаётся открытым до завершения операции. " +
                            "При выходе из Чура хранилище сразу блокируется и воспроизведение останавливается.",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
                Column(modifier = Modifier.selectableGroup()) {
                    AutoLock.entries.forEach { choice ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(ChurSpacing.two),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = ChurSize.target)
                                .selectable(selected = choice == current, role = Role.RadioButton) {
                                    onChoose(choice)
                                },
                        ) {
                            RadioButton(
                                selected = choice == current,
                                onClick = null,
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = colors.accent,
                                    unselectedColor = colors.inkMuted,
                                ),
                            )
                            Text(choice.label)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(utilityText("Cancel", "Отмена")) } },
    )
}

@Composable
private fun ChangePasswordDialog(
    enabled: Boolean,
    onChange: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var usePin by remember { mutableStateOf(false) }
    val matching = password.isNotEmpty() && password == confirmation &&
        (if (usePin) isValidVaultPin(password) else isAcceptableNewPassword(password))
    PrivateAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(utilityText("Change password or PIN", "Сменить пароль или ПИН-код")) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(ChurSpacing.two),
            ) {
                Text(
                    utilityText(
                        "Old backup files still accept the password or PIN used when they were written. " +
                            "Write a new backup and delete old copies if you need to retire it.",
                        "Старые копии открываются паролем или ПИН-кодом, с которым они были созданы. " +
                            "Если старый пароль больше не должен действовать, создайте новую копию и удалите старые.",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(
                    onClick = {
                        usePin = !usePin
                        password = ""
                        confirmation = ""
                    },
                    enabled = enabled,
                ) {
                    Text(if (usePin) utilityText("Use a password instead", "Использовать пароль") else utilityText("Use a PIN instead", "Использовать ПИН-код"))
                }
                if (usePin) {
                    Text(utilityText("Choose 12–20 digits.", "Введите от 12 до 20 цифр."), style = MaterialTheme.typography.bodySmall)
                }
                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        if (!usePin || (it.length <= 20 && it.all { digit -> digit in '0'..'9' })) {
                            password = it
                        }
                    },
                    singleLine = true,
                    enabled = enabled,
                    label = { Text(if (usePin) utilityText("New PIN", "Новый ПИН-код") else utilityText("New password", "Новый пароль")) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = secretKeyboardOptions(pin = usePin, imeAction = ImeAction.Next),
                    colors = churOutlinedTextFieldColors(),
                )
                OutlinedTextField(
                    value = confirmation,
                    onValueChange = {
                        if (!usePin || (it.length <= 20 && it.all { digit -> digit in '0'..'9' })) {
                            confirmation = it
                        }
                    },
                    singleLine = true,
                    enabled = enabled,
                    label = { Text(if (usePin) utilityText("Repeat PIN", "Повторите ПИН-код") else utilityText("Repeat password", "Повторите пароль")) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = secretKeyboardOptions(pin = usePin),
                    isError = confirmation.isNotEmpty() && !matching,
                    colors = churOutlinedTextFieldColors(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onChange(password) }, enabled = enabled && matching) {
                Text(utilityText("Change", "Изменить"))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(utilityText("Cancel", "Отмена")) } },
    )
}

@Composable
private fun SettingsAction(label: String, onClick: () -> Unit, enabled: Boolean = true, modifier: Modifier = Modifier) {
    ListItem(
        headlineContent = { Text(label, color = if (enabled) LocalChurColors.current.ink else LocalChurColors.current.inkMuted) },
        trailingContent = { Text("›", modifier = Modifier.clearAndSetSemantics { }) },
        modifier = modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    )
}

@Composable
private fun SettingsSwitch(
    title: String,
    detail: String,
    checked: Boolean,
    onToggle: () -> Unit,
    enabled: Boolean = true,
) {
    val colors = LocalChurColors.current
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(detail) },
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = null,
                enabled = enabled,
                colors = SwitchDefaults.colors(
                    checkedTrackColor = colors.accent,
                    checkedThumbColor = colors.onInk,
                    uncheckedThumbColor = colors.inkMuted,
                    uncheckedBorderColor = colors.inkMuted,
                ),
            )
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.toggleable(value = checked, enabled = enabled, role = Role.Switch) { onToggle() },
    )
}

@Composable
internal fun NavigationBusyEffect(busy: Boolean, onChanged: (Boolean) -> Unit) {
    val report by rememberUpdatedState(onChanged)
    DisposableEffect(busy) {
        report(busy)
        onDispose { report(false) }
    }
}

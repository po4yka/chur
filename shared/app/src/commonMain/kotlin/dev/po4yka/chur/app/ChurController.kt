package dev.po4yka.chur.app

import dev.po4yka.chur.ffi.OperationHandle
import dev.po4yka.chur.app.publicshell.utilityText
import dev.po4yka.chur.app.vault.PresentedState
import dev.po4yka.chur.app.vault.ThumbnailCache
import dev.po4yka.chur.app.vault.isAcceptableNewPassword
import dev.po4yka.chur.core.model.ChurStatus
import dev.po4yka.chur.ffi.AlbumSummary
import dev.po4yka.chur.ffi.ChurFailure
import dev.po4yka.chur.ffi.LockReason
import dev.po4yka.chur.ffi.ObjectDetail
import dev.po4yka.chur.ffi.ObjectPage
import dev.po4yka.chur.ffi.ObjectQuery
import dev.po4yka.chur.ffi.OperationProgress
import dev.po4yka.chur.ffi.SharingIdentity
import dev.po4yka.chur.ffi.SharingMember
import dev.po4yka.chur.ffi.SharingOverview
import dev.po4yka.chur.ffi.SharingPermission
import dev.po4yka.chur.ffi.SharingRecipient
import dev.po4yka.chur.ffi.fromHex
import dev.po4yka.chur.ffi.toHex
import dev.po4yka.chur.ffi.QueryScope
import dev.po4yka.chur.ffi.QuerySort
import dev.po4yka.chur.sync.PeerSyncCoordinator
import dev.po4yka.chur.sync.PeerSyncStatus
import dev.po4yka.chur.ffi.SlotSummary
import dev.po4yka.chur.ffi.StreamKind
import dev.po4yka.chur.ffi.TagSummary
import dev.po4yka.chur.notes.InMemoryNoteStore
import dev.po4yka.chur.notes.Note
import dev.po4yka.chur.notes.NoteStore
import dev.po4yka.chur.notes.NoteAttachment
import dev.po4yka.chur.vault.LockPolicy
import dev.po4yka.chur.vault.VaultRepository
import dev.po4yka.chur.vault.VaultState
import dev.po4yka.chur.imports.PickedMedia
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

class ChurController(
    storageRoot: String,
    private val privacy: PrivacyCover,
    private val exports: ExportSink,
    private val deviceUnlock: DeviceUnlock = NoDeviceUnlock,
    private val appleDeviceUnlock: AppleDeviceUnlock = NoAppleDeviceUnlock,
    private val deviceSlotPolicy: DeviceSlotPolicySetting = DeviceSlotPolicySetting.unset(),
    private val appLockSetting: AppLockSetting = AppLockSetting.unset(),
    private val publicShellSetting: PublicShellSetting = PublicShellSetting.unset(),
    val guide: dev.po4yka.chur.app.onboarding.GuideCoordinator = dev.po4yka.chur.app.onboarding.GuideCoordinator(),
    val publicUtilities: dev.po4yka.chur.app.publicshell.PublicUtilityStore = dev.po4yka.chur.app.publicshell.PublicUtilityStore(),
    private val autoLockSetting: AutoLockSetting = AutoLockSetting.unset(),
    private val clock: () -> Long,
    private val notes: NoteStore = InMemoryNoteStore(),
    private val policy: LockPolicy = LockPolicy(),
    private val sync: PeerSyncCoordinator? = null,
    private val localNetworkAlert: Boolean = false,
    private val contentExtractor: dev.po4yka.chur.app.vault.ContentTextExtractor? = null,
) {
    private val uncaught = CoroutineExceptionHandler { context, _ ->
        post(userCopy(ChurStatus.INTERNAL_FAILURE), context[RouteVisit]?.number ?: routeVisit)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main + uncaught)

    private val sessionSync = SupervisorJob(scope.coroutineContext[Job])
    private val peerTransport = SupervisorJob(scope.coroutineContext[Job])
    private val peerDraft = PeerInvitationDraft(scope)
    val peerInvitation = peerDraft.value
    private var peerPermissionVisit: PeerPermissionVisit? = null
    private var peerInBackground = false
    private val _autoLock = MutableStateFlow(
        runCatching { autoLockSetting.read() }.getOrDefault(AutoLock.DEFAULT),
    )
    private val repository =
        VaultRepository(storageRoot, clock, policy.copy(idleTimeoutMs = _autoLock.value.idleTimeoutMs))

    private val contentIndexer = ContentIndexController(repository.state,
        VaultContentIndexAccess(repository), contentExtractor, scope, changed = { reload() })
    val contentIndex: StateFlow<ContentIndexState> = contentIndexer.state

    fun indexContent(rebuild: Boolean = false) { contentIndexer.start(rebuild) }
    fun cancelContentIndex() { contentIndexer.cancel() }
    fun clearContentIndex() { contentIndexer.clear() }

    private val initiallyLockWholeApp = runCatching { appLockSetting.read() }.getOrDefault(false)
    private val _route = MutableStateFlow<AppRoute>(
        if (initiallyLockWholeApp) AppRoute.AppUnlock else AppRoute.PublicShell,
    )
    private var pendingLauncherAction: LauncherAction? = null
    private var launcherToken = 0L
    private var launcherNavigationBusy = false
    private var guideNavigationBusy = false
    private val lifecycle = SessionCoordinator()
    private val lockEpoch get() = lifecycle.epoch
    private val launcherLocking get() = lifecycle.closing
    private var pendingLock: Job? = null
    private val appleEntryMutex = Mutex()
    private val _launcherRequest = MutableStateFlow<LauncherRequest?>(null)
    val launcherRequest: StateFlow<LauncherRequest?> = _launcherRequest.asStateFlow()
    private val _notes = MutableStateFlow<List<Note>>(emptyList())
    private val _trashedNotes = MutableStateFlow<List<Note>>(emptyList())
    private val _publicNoteWriteFailureId = MutableStateFlow<String?>(null)
    private val publicNoteWrites = kotlinx.coroutines.sync.Mutex()
    private val retiredPublicNoteIds = mutableSetOf<String>()
    private val _disclosureDue = MutableStateFlow(false)
    private val _publicDisclosureRequired = MutableStateFlow(true)
    val publicDisclosureRequired: StateFlow<Boolean> = _publicDisclosureRequired.asStateFlow()
    private val library = LibraryController { query -> withContext(Dispatchers.Default) { repository.page(query) } }
    private val _albums = MutableStateFlow<List<AlbumSummary>>(emptyList())
    private val _tags = MutableStateFlow<List<TagSummary>>(emptyList())
    private val _slots = MutableStateFlow<List<SlotSummary>>(emptyList())
    private val _reencryptionNotice = MutableStateFlow<String?>(null)

    val reencryptionNotice: StateFlow<String?> = _reencryptionNotice.asStateFlow()
    private var reencryption: Job? = null
    private val _devicePairing = MutableStateFlow(dev.po4yka.chur.app.vault.DevicePairingUiState())
    private val _pairingApproval = MutableStateFlow<ByteArray?>(null)
    private val _notice = MutableStateFlow<Notice?>(null)
    private val _formError = MutableStateFlow<String?>(null)
    private var noticeCount = 0L

    private var routeVisit = 0L
    private val _activeOperation = MutableStateFlow<ActiveOperation?>(null)
    private var operationToken = 0L
    private val _recoveryPhrase = MutableStateFlow<String?>(null)
    private val _deviceUnlockOffered = MutableStateFlow(false)

    private val thumbnails = ThumbnailCache()

    val thumbnailCache: ThumbnailCache get() = thumbnails

    private val _deviceSlotStrict = MutableStateFlow(false)
    private val _appLockEnabled = MutableStateFlow(initiallyLockWholeApp)

    val appLockEnabled: StateFlow<Boolean> = _appLockEnabled.asStateFlow()

    private val _publicShell = MutableStateFlow(runCatching { publicShellSetting.read() }.getOrDefault(PublicShell.NOTES))
    private val _publicShellError = MutableStateFlow<String?>(null)
    val publicShell: StateFlow<PublicShell> = _publicShell.asStateFlow()
    private val _preferredPublicShell = MutableStateFlow(_publicShell.value)
    val preferredPublicShell = _preferredPublicShell.asStateFlow()
    val publicShellError: StateFlow<String?> = _publicShellError.asStateFlow()
    private val _publicNoteRequest = MutableStateFlow(0L)
    val publicNoteRequest = _publicNoteRequest.asStateFlow()
    fun takePublicNoteRequest(): Note? {
        if (_route.value != AppRoute.PublicShell || _publicShell.value != PublicShell.NOTES || _publicNoteRequest.value == 0L) return null
        _publicNoteRequest.value = 0L
        return Note("note-${clock()}-${kotlin.random.Random.nextLong()}", "", "", clock())
    }

    private var hostBackground = false
    private val _guideObscured = MutableStateFlow(false)
    val guideObscured = _guideObscured.asStateFlow()
    fun foreground() {
        peerInBackground = false
        hostBackground = false
        _guideObscured.value = guideNavigationBusy
        peerPermissionVisit?.let { if (it.inactive.isCompleted) it.active.complete(Unit) }
    }
    private val _publicInputEpoch = MutableStateFlow(0L)
    val publicInputEpoch = _publicInputEpoch.asStateFlow()

    fun chooseInitialShell(shell: PublicShell) {
        if (!guide.bootstrapAllowed || guide.session.value?.step != dev.po4yka.chur.app.onboarding.GuideStep.CHOOSE ||
            _route.value != AppRoute.PublicShell || publicUtilities.discreet.value) return
        try {
            publicShellSetting.write(shell)
            selectPublicShell(shell)
            _preferredPublicShell.value = shell
            guide.offerPetLesson = shell == PublicShell.PET
            guide.event(dev.po4yka.chur.app.onboarding.GuideStep.CHOOSE)
            _publicShellError.value = null
        } catch (_: Exception) { _publicShellError.value = utilityText("The public screen could not be changed. Try again.", "Не удалось сменить публичный экран. Попробуйте ещё раз.") }
    }
    fun startPrivateGuide() {
        if (_route.value == AppRoute.Vault && repository.state.value is VaultState.Unlocked) {
            guide.offerPetLesson = _preferredPublicShell.value == PublicShell.PET
            guide.startPrivate()
        }
    }
    fun startPublicGuide() {
        if (_route.value != AppRoute.PublicSettings) return
        goTo(AppRoute.PublicShell)
        guide.startPublic(_publicShell.value)
    }

    fun setPublicShell(shell: PublicShell) {
        if (_route.value != AppRoute.Vault || repository.state.value !is VaultState.Unlocked) return
        try {
            publicShellSetting.write(shell)
            selectPublicShell(shell)
            _preferredPublicShell.value = shell
            refreshPublicPresentation()
            _publicShellError.value = null
        } catch (_: Exception) {
            _publicShellError.value = utilityText("The public screen could not be changed. Try again.", "Не удалось сменить публичный экран. Попробуйте ещё раз.")
        }
    }

    private fun selectPublicShell(shell: PublicShell) {
        _publicDisclosureRequired.value = publicUtilities.requiresDisclosure(shell)
        _publicShell.value = shell
    }

    fun refreshPublicPresentation() {
        dev.po4yka.chur.app.publicshell.PublicPresentation.apply?.invoke(publicUtilities.discreet.value, _preferredPublicShell.value.storedValue)
    }
    private var trialDigest: String? = null
    private var trialSubmitted = false
    fun beginDiscreetSetup(code: String) {
        check(_route.value == AppRoute.Vault && repository.state.value is VaultState.Unlocked)
        require(dev.po4yka.chur.app.publicshell.PublicUtilityStore.validCode(code))
        lock()
        trialDigest = dev.po4yka.chur.app.publicshell.publicCodeDigest(code)
        trialSubmitted = false
    }
    fun disableDiscreetMode() {
        check(_route.value == AppRoute.Vault && repository.state.value is VaultState.Unlocked)
        trialDigest = null
        trialSubmitted = false
        publicUtilities.disable()
        refreshPublicPresentation()
    }
    fun matchesPublicCode(code: String): Boolean =
        dev.po4yka.chur.app.publicshell.PublicUtilityStore.validCode(code) &&
            (trialDigest?.let { it == dev.po4yka.chur.app.publicshell.publicCodeDigest(code) } ?: publicUtilities.matches(code))

    fun submitPublicCode(code: String): Boolean {
        if (_route.value != AppRoute.PublicShell || !matchesPublicCode(code)) return false
        trialSubmitted = trialDigest != null
        showVaultEntry()
        return true
    }

    fun beginPublicCameraActivity(): () -> Unit {
        if (_route.value != AppRoute.PublicShell || _publicShell.value != PublicShell.CAMERA) return {}
        val epoch = promptEpoch
        var open = true
        beginHostActivity()
        return {
            if (open) {
                open = false
                if (epoch == promptEpoch) endHostActivity()
            }
        }
    }

    val autoLock: StateFlow<AutoLock> = _autoLock.asStateFlow()

    val deviceSlotStrict: StateFlow<Boolean> = _deviceSlotStrict.asStateFlow()

    val deviceUnlockAvailable: Boolean get() = deviceUnlock.available || appleDeviceUnlock.available

    private var hostActivities = 0

    private var prompts = 0
    private var promptEpoch = 0L

    private var promptHeldLock = false

    private var started = false

    val route: StateFlow<AppRoute> = _route.asStateFlow()

    val vaultState: StateFlow<VaultState> = repository.state

    val privacyCoverNeeded: Boolean
        get() = needsPrivacyCover(vaultState.value, route.value, recoveryPhrase.value != null)

    val notesState: StateFlow<List<Note>> = _notes.asStateFlow()
    val trashedNotesState: StateFlow<List<Note>> = _trashedNotes.asStateFlow()
    val publicNoteWriteFailureId: StateFlow<String?> = _publicNoteWriteFailureId.asStateFlow()

    val page: StateFlow<ObjectPage> = library.page

    val albums: StateFlow<List<AlbumSummary>> = _albums.asStateFlow()
    val tags: StateFlow<List<TagSummary>> = _tags.asStateFlow()

    val slots: StateFlow<List<SlotSummary>> = _slots.asStateFlow()

    val devicePairing: StateFlow<dev.po4yka.chur.app.vault.DevicePairingUiState> = _devicePairing.asStateFlow()
    val pairingApproval: StateFlow<ByteArray?> = _pairingApproval.asStateFlow()

    val notice: StateFlow<Notice?> = _notice.asStateFlow()

    val formError: StateFlow<String?> = _formError.asStateFlow()

    fun consume(id: Long) {
        _notice.update { current -> current?.takeUnless { it.id == id } }
    }

    val activeOperation: StateFlow<ActiveOperation?> = _activeOperation.asStateFlow()

    val recoveryPhrase: StateFlow<String?> = _recoveryPhrase.asStateFlow()

    val syncStatus: StateFlow<PeerSyncStatus?> = sync?.status ?: MutableStateFlow(null)

    val deviceUnlockOffered: StateFlow<Boolean> = _deviceUnlockOffered.asStateFlow()

    val unlocking: StateFlow<Boolean> = lifecycle.unlocking

    val vault: VaultRepository get() = repository

    internal val lockDrafts = LockDrafts()

    suspend fun start() {
        if (started) return
        val initialState = withContext(Dispatchers.Default) { repository.start() }
        if (initialState is VaultState.NoVault && _appLockEnabled.value) {
            withContext(Dispatchers.Default) { appLockSetting.write(false) }
            _appLockEnabled.value = false
            if (pendingLauncherAction == null) setRoute(AppRoute.PublicShell)
        }
        _notes.value = notes.all()
        _publicDisclosureRequired.value = publicUtilities.requiresDisclosure(_publicShell.value)
        _deviceSlotStrict.value =
            withContext(Dispatchers.Default) { deviceSlotPolicy.read() }
        refreshDeviceUnlockOffer()
        scope.launch { runIdleTimer() }
        started = true
        dispatchLauncherAction()
    }

    fun begin() = guarded {
        try {
            start()
        } finally {
            if (!started) clearLauncherAction()
        }
    }

    fun requestLauncherAction(action: LauncherAction): Boolean {
        if (action == LauncherAction.LOCK_AND_HIDE) {
            panic()
            return true
        }
        val gate = _route.value == AppRoute.Unlock || _route.value == AppRoute.AppUnlock
        if (launcherLocking || launcherNavigationBusy || _activeOperation.value != null || _recoveryPhrase.value != null ||
            (hostActivities > 0 && !gate) ||
            _route.value !in setOf(AppRoute.PublicShell, AppRoute.PublicSettings, AppRoute.Vault, AppRoute.Unlock, AppRoute.AppUnlock)
        ) {
            post(utilityText("Finish or cancel the current action first.", "Сначала завершите или отмените текущее действие."))
            return false
        }
        action.publicShell?.let { shell ->
            clearLauncherAction()
            if (_route.value in setOf(AppRoute.Vault, AppRoute.Unlock, AppRoute.AppUnlock)) lock()
            selectPublicShell(shell)
            if (action == LauncherAction.PUBLIC_NOTES) _publicNoteRequest.value += 1L
            if (_route.value == AppRoute.PublicSettings || _route.value == AppRoute.Unlock) setRoute(AppRoute.PublicShell)
            return true
        }
        pendingLauncherAction = action
        launcherToken += 1
        _launcherRequest.value = null
        if (started) dispatchLauncherAction()
        return true
    }

    fun setLauncherNavigationBusy(busy: Boolean) = setVaultNavigationBusy(busy, busy)

    fun setVaultNavigationBusy(busy: Boolean, obscureGuide: Boolean) {
        launcherNavigationBusy = busy
        guideNavigationBusy = obscureGuide
        _guideObscured.value = hostBackground || obscureGuide
    }

    fun acknowledgeLauncherAction(token: Long, generation: Long): Boolean {
        val request = _launcherRequest.value ?: return false
        if (request.token != token || request.generation != generation ||
            (repository.state.value as? VaultState.Unlocked)?.generation != generation || _route.value != AppRoute.Vault
        ) return false
        if (launcherLocking || launcherNavigationBusy || _activeOperation.value != null ||
            hostActivities > 0 || _recoveryPhrase.value != null
        ) {
            rejectLauncherAction(token)
            return false
        }
        clearLauncherAction()
        return true
    }

    fun rejectLauncherAction(token: Long) {
        if (_launcherRequest.value?.token != token) return
        clearLauncherAction()
        post(utilityText("Finish or cancel the current action first.", "Сначала завершите или отмените текущее действие."))
    }

    fun cancelLauncherAction() = clearLauncherAction()

    private fun clearLauncherAction() {
        pendingLauncherAction = null
        _launcherRequest.value = null
    }

    private fun dispatchLauncherAction() {
        val action = pendingLauncherAction ?: return
        when (val state = repository.state.value) {
            is VaultState.Unlocked -> {
                if (unlocking.value && _route.value != AppRoute.Vault) return
                privacy.setEnabled(true)
                if (_route.value != AppRoute.Vault) setRoute(AppRoute.Vault)
                _launcherRequest.value = LauncherRequest(launcherToken, action, state.generation)
            }
            is VaultState.NoVault -> {
                clearLauncherAction()
                setRoute(AppRoute.PublicSettings)
                post(utilityText("Set up Chur before using this action.", "Сначала настройте Чур."))
            }
            is VaultState.Locked -> {
                val next = if (_route.value == AppRoute.AppUnlock) AppRoute.AppUnlock else AppRoute.Unlock
                if (_route.value != next) setRoute(next)
            }
            else -> Unit
        }
    }

    private suspend fun runIdleTimer() {
        repository.state.collectLatest { current ->
            if (current !is VaultState.Unlocked && current !is VaultState.Creating) return@collectLatest
            while (true) {
                delay(IDLE_TICK_MS)
                try {
                    checkIdle()
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (failure: ChurFailure) {
                    post(userCopy(failure.status), security = failure.status in SECURITY_STATUSES)
                } catch (_: Exception) {
                    post(userCopy(ChurStatus.INTERNAL_FAILURE))
                }
            }
        }
    }

    private val nativeEntries = MutableStateFlow<Set<CompletableDeferred<Unit>>>(emptySet())

    private fun requestPhrase(body: suspend () -> Unit) {
        if (_recoveryPhrase.value != null) return
        val token = lifecycle.begin(SessionCoordinator.Entry.PHRASE) ?: return
        val epoch = lockEpoch
        guarded {
            try {
                if (!lifecycle.current(token) || !awaitLockCleanup(epoch)) return@guarded
                body()
            } finally {
                lifecycle.finish(token)
            }
        }
    }

    fun create(password: String, offerRecovery: Boolean) = requestPhrase {
        if (!isAcceptableNewPassword(password)) {
            say(newPasswordRule)
            return@requestPhrase
        }
        val epoch = endOpenSession()
        if (epoch != lockEpoch) return@requestPhrase
        val target = _route.value
        val bytes = password.encodeToByteArray()
        val phrase = try {
            nativeEntry(epoch) { repository.create(bytes, offerRecovery) }
        } catch (failure: ChurFailure) {
            say(utilityText("This vault could not be created. Try a different credential.", "Не удалось создать хранилище. Попробуйте другой пароль или ПИН-код."))
            return@requestPhrase
        } finally {
            bytes.fill(0)
        }
        if (epoch != lockEpoch || _route.value != target) {
            closeStaleSession()
            return@requestPhrase
        }
        guide.event(dev.po4yka.chur.app.onboarding.GuideStep.CREATE)
        if (phrase != null) _recoveryPhrase.value = phrase else enterVault()
    }

    fun acknowledgeRecoveryPhrase() {
        if (_recoveryPhrase.value == null) return
        val token = lifecycle.begin(SessionCoordinator.Entry.PHRASE) ?: return
        _recoveryPhrase.value = null
        val creating = vaultState.value is VaultState.Creating
        val epoch = lockEpoch
        guarded {
            try {
                if (!lifecycle.current(token) || epoch != lockEpoch) return@guarded
                val confirmed = nativeEntry(epoch) { repository.confirmRecoveryPhrase() }
                if (epoch != lockEpoch) {
                    closeStaleSession()
                    return@guarded
                }
                if (confirmed) {
                    guide.event(dev.po4yka.chur.app.onboarding.GuideStep.RECOVERY)
                    if (creating) enterVault(notice = phraseSaved) else say(phraseSaved)
                } else {
                    say(utilityText("This recovery phrase was not saved.", "Не удалось сохранить фразу восстановления."))
                }
            } finally {
                lifecycle.finish(token)
            }
        }
    }

    fun unlock(password: String) = attempt {
        val epoch = endOpenSession()
        if (epoch != lockEpoch) return@attempt
        val target = _route.value
        val bytes = password.encodeToByteArray()
        try {
            nativeEntry(epoch) { repository.unlock(bytes) }
        } finally {
            bytes.fill(0)
        }
        completeUnlock(target, epoch)
    }

    fun recover(phrase: String) = attempt(::recoveryCopy) {
        val epoch = endOpenSession()
        if (epoch != lockEpoch) return@attempt
        val target = _route.value
        val bytes = phrase.trim().encodeToByteArray()
        try {
            nativeEntry(epoch) { repository.unlockWithRecovery(bytes) }
        } finally {
            bytes.fill(0)
        }
        completeUnlock(target, epoch)
    }

    fun unlockWithDevice() = attempt {
        val epoch = endOpenSession()
        if (epoch != lockEpoch) return@attempt
        val target = _route.value
        val material = withContext(Dispatchers.Default) { repository.keystoreMaterial() }
        var root: ByteArray? = null
        var worst: ChurFailure? = null
        val hostEpoch = promptEpoch
        beginHostActivity()
        try {
            withContext(Dispatchers.Default) {
                for (entry in material) {
                    root = try {
                        deviceUnlock.unwrap(
                            entry.alias,
                            entry.aad,
                            entry.gcmNonce,
                            entry.wrappedRootSecret,
                        )
                    } catch (failure: ChurFailure) {
                        if (failure.status == ChurStatus.CANCELLED) throw failure
                        worst = moreSevere(worst, failure)
                        null
                    }
                    if (root != null) break
                }
            }
        } finally {
            if (hostEpoch == promptEpoch) endHostActivity()
        }
        val opened = root
            ?: throw worst ?: ChurFailure(ChurStatus.AUTHENTICATION_FAILED, "no device slot opened")
        try {
            if (epoch != lockEpoch || _route.value != target) return@attempt
            nativeEntry(epoch) { repository.unlockWithKeystoreRoot(opened) }
        } finally {
            opened.fill(0)
        }
        completeUnlock(target, epoch)
    }

    fun unlockWithAppleDevice() = attempt {
        val epoch = endOpenSession()
        if (epoch != lockEpoch) return@attempt
        val target = _route.value
        appleEntryMutex.withLock {
            if (epoch != lockEpoch || _route.value != target) return@attempt
            val hostEpoch = promptEpoch
            var hostActivityHeld = true
            beginHostActivity()
            try {
                withContext(Dispatchers.Default) { appleDeviceUnlock.beginUnlock() }
                try {
                    var opened = false
                    for (itemId in withContext(Dispatchers.Default) { appleDeviceUnlock.itemIds() }) {
                        val secret = withContext(Dispatchers.Default) { appleDeviceUnlock.releaseSecret(itemId) }
                        try {
                            if (epoch != lockEpoch || _route.value != target) return@attempt
                            try {
                                nativeEntry(epoch) { repository.unlockWithDeviceSecret(secret) }
                                opened = true
                                break
                            } catch (failure: ChurFailure) {
                                if (failure.status != ChurStatus.AUTHENTICATION_FAILED) throw failure
                            }
                        } finally {
                            secret.fill(0)
                        }
                    }
                    if (!opened) throw ChurFailure(ChurStatus.AUTHENTICATION_FAILED, "no device slot opened")
                    if (hostEpoch == promptEpoch) endHostActivity()
                    hostActivityHeld = false
                    completeUnlock(target, epoch)
                } finally {
                    withContext(NonCancellable + Dispatchers.Default) { appleDeviceUnlock.endUnlock() }
                }
            } finally {
                if (hostActivityHeld && hostEpoch == promptEpoch) endHostActivity()
            }
        }
    }

    fun enrollDeviceSlot() = guarded(copy = ::deviceSlotCopy) {
        beginHostActivity()
        try {
            withContext(Dispatchers.Default) { addKeystoreSlot() }
        } finally {
            endHostActivity()
        }
        say(utilityText("This device can now open the vault.", "Теперь это устройство может открывать хранилище."))
        loadSlots()
        refreshDeviceUnlockOffer()
    }

    fun enrollAppleDeviceSlot() = guarded(copy = ::deviceSlotCopy) {
        beginHostActivity()
        try {
            withContext(Dispatchers.Default) { addAppleSlot() }
        } finally {
            endHostActivity()
        }
        say(utilityText("This device can now open the vault.", "Теперь это устройство может открывать хранилище."))
        loadSlots()
        refreshDeviceUnlockOffer()
    }

    private suspend fun addKeystoreSlot() {
        repository.enrollKeystoreSlot { alias, aad, root ->
            deviceUnlock.wrap(alias, aad, root)
        }
    }

    private suspend fun addAppleSlot() {
        val itemId = appleDeviceUnlock.newItemId()
        repository.enrollAppleSlot(itemId) { secret ->
            appleDeviceUnlock.storeSecret(itemId, secret, deviceSlotPolicy.read())
        }
    }

    private fun refreshDeviceUnlockOffer() {
        if (!deviceUnlockAvailable) {
            _deviceUnlockOffered.value = false
            return
        }
        scope.launch {
            _deviceUnlockOffered.value = runCatching {
                withContext(Dispatchers.Default) {
                    if (appleDeviceUnlock.available) {
                        appleDeviceUnlock.itemIds().isNotEmpty()
                    } else {
                        repository.keystoreMaterial().isNotEmpty()
                    }
                }
            }.getOrDefault(false)
        }
    }

    fun toggleDeviceSlotPolicy() = guarded(copy = ::deviceSlotCopy) {
        val previous = _deviceSlotStrict.value
        val next = !previous
        val family = if (appleDeviceUnlock.available) 3 else 2
        beginHostActivity()
        try {
            withContext(Dispatchers.Default) {
                val before = repository.slots().filter { it.slotType == family }
                deviceSlotPolicy.write(false)
                try {
                    if (before.isNotEmpty()) {
                        deviceSlotPolicy.enrollingUnder(next) {
                            if (family == 3) addAppleSlot() else addKeystoreSlot()
                        }
                        before.mapNotNull { slot ->
                            runCatching { repository.removeSlot(slot.slotId) }.exceptionOrNull()
                        }.firstOrNull()?.let { throw it }
                    }
                } finally {
                    val after = runCatching {
                        repository.slots().filter { it.slotType == family }
                    }.getOrNull()
                    val inForce = when {
                        after == null -> false
                        after.none { it in before } -> next
                        else -> previous && after.all { it in before }
                    }
                    deviceSlotPolicy.write(inForce)
                    _deviceSlotStrict.value = inForce
                }
            }
        } finally {
            endHostActivity()
            loadSlots()
            refreshDeviceUnlockOffer()
        }
    }

    fun toggleAppLock() = guarded {
        if (repository.state.value !is VaultState.Unlocked) {
            throw ChurFailure(ChurStatus.VAULT_LOCKED, "the vault is locked")
        }
        val next = !_appLockEnabled.value
        withContext(Dispatchers.Default) { appLockSetting.write(next) }
        _appLockEnabled.value = next
    }

    fun setAutoLock(choice: AutoLock) = guarded {
        if (repository.state.value !is VaultState.Unlocked) {
            throw ChurFailure(ChurStatus.VAULT_LOCKED, "the vault is locked")
        }
        withContext(Dispatchers.Default) {
            autoLockSetting.write(choice)
            repository.setIdleTimeout(choice.idleTimeoutMs)
        }
        _autoLock.value = choice
    }

    val disclosureDue: StateFlow<Boolean> = _disclosureDue.asStateFlow()

    suspend fun derivativeOf(objectId: ByteArray, kind: StreamKind): ByteArray? = try {
        withContext(Dispatchers.Default) { repository.readDerived(objectId, kind) }
    } catch (_: ChurFailure) {
        null
    }

    fun lock(reason: LockReason = LockReason.USER) {
        val cancellingEntry = _route.value == AppRoute.Unlock || _route.value == AppRoute.Recover
        if ((_route.value == AppRoute.Vault || (reason == LockReason.PANIC && !cancellingEntry)) && _publicShell.value != _preferredPublicShell.value) {
            selectPublicShell(_preferredPublicShell.value)
        }
        if (trialSubmitted || reason == LockReason.PANIC) trialDigest = null
        trialSubmitted = false
        val drafts = if (reason == LockReason.PANIC) {
            repository.requestPanicLock()
            lockDrafts.abort()
            emptyList()
        } else {
            lockDrafts.capture()
        }
        concealPrivateSession()
        enablePrivacyCover()
        queueNativeLock(reason, drafts)
    }

    fun panic() = lock(LockReason.PANIC)

    private fun enablePrivacyCover() {
        try {
            privacy.setEnabled(true)
        } catch (_: Exception) {
            post(userCopy(ChurStatus.INTERNAL_FAILURE))
        }
    }

    private fun concealPrivateSession() {
        guide.conceal()
        _publicInputEpoch.value += 1
        reencryption?.cancel()
        reencryption = null
        _reencryptionNotice.value = null
        lifecycle.conceal()
        clearPrivateProjections()
        setRoute(if (_appLockEnabled.value) AppRoute.AppUnlock else AppRoute.PublicShell)
    }

    private fun queueNativeLock(reason: LockReason, drafts: List<LockDrafts.Save> = emptyList()) {
        val previous = pendingLock
        val epoch = lockEpoch
        val token = lifecycle.beginCleanup()
        val entriesBeforeLock = nativeEntries.value
        pendingLock = scope.launch {
            previous?.join()
            entriesBeforeLock.forEach { it.await() }
            val interrupted = try {
                lockDrafts.save(drafts)
                null
            } catch (failure: Throwable) {
                failure
            }
            if (interrupted == null) {
                closeAfterLockSaves(reason)
            } else {
                withContext(NonCancellable) { closeAfterLockSaves(reason) }
                throw interrupted
            }
            if (lifecycle.finishCleanup(epoch, token)) {
                privacy.setEnabled(needsPrivacyCover(repository.state.value, _route.value, _recoveryPhrase.value != null))
            }
        }
    }

    private suspend fun closeAfterLockSaves(reason: LockReason) {
        try {
            check(exports.cancelPending()) { "export cleanup failed" }
        } finally {
            closeNativeSession(reason)
        }
    }

    private suspend fun <T> nativeEntry(expectedEpoch: Long, body: suspend () -> T): T {
        val completed = CompletableDeferred<Unit>()
        nativeEntries.update { it + completed }
        try {
            if (expectedEpoch != lockEpoch) throw CancellationException("entry authorization expired")
            val result = withContext(Dispatchers.Default) { body() }
            if (expectedEpoch != lockEpoch) {
                queueNativeLock(LockReason.BACKGROUND)
                throw CancellationException("entry authorization expired")
            }
            return result
        } finally {
            completed.complete(Unit)
            nativeEntries.update { it - completed }
        }
    }

    private suspend fun awaitLockCleanup(expectedEpoch: Long): Boolean {
        val previous = awaitPendingLockTail(expectedEpoch)
        if (expectedEpoch != lockEpoch) return false
        if (previous?.isCancelled == true) {
            queueNativeLock(LockReason.USER)
            val retry = awaitPendingLockTail(expectedEpoch)
            if (expectedEpoch != lockEpoch) return false
            if (retry?.isCancelled == true || launcherLocking) {
                throw ChurFailure(ChurStatus.INTERNAL_FAILURE, "the previous lock could not finish")
            }
        }
        if (launcherLocking) throw ChurFailure(ChurStatus.INTERNAL_FAILURE, "the lock is still completing")
        return true
    }

    private suspend fun awaitPendingLockTail(expectedEpoch: Long): Job? {
        var joined: Job?
        do {
            joined = pendingLock
            joined?.join()
            if (expectedEpoch != lockEpoch) return null
        } while (joined !== pendingLock)
        return joined
    }

    private suspend fun closeTrackedSession(reason: LockReason) {
        queueNativeLock(reason)
        val cleanup = pendingLock ?: return
        cleanup.join()
        if (cleanup.isCancelled) {
            throw ChurFailure(ChurStatus.INTERNAL_FAILURE, "the session cleanup did not finish")
        }
    }

    private suspend fun closeStaleSession() = closeTrackedSession(LockReason.BACKGROUND)

    private suspend fun closeNativeSession(reason: LockReason) {
        try {
            withContext(Dispatchers.Default) { repository.lock(reason) }
            reportLockFailure()
        } finally {
            withContext(NonCancellable) { thumbnails.clear() }
        }
    }

    private fun reportLockFailure() {
        val failure = (repository.state.value as? VaultState.Locked)?.lastFailure ?: return
        post(userCopy(failure), security = true)
    }

    fun beginHostActivity() {
        hostActivities += 1
    }

    fun endHostActivity() {
        if (hostActivities > 0) hostActivities -= 1
    }

    fun beginPrompt(): Long {
        prompts += 1
        hostActivities += 1
        return promptEpoch
    }

    fun endPrompt(bracket: Long): Boolean {
        if (bracket != promptEpoch || prompts == 0) return false
        prompts -= 1
        endHostActivity()
        return true
    }

    fun enteredBackground() {
        peerInBackground = true
        stopPeerSync()
        if (prompts == 0 && !promptHeldLock) return
        repeat(prompts) { endHostActivity() }
        prompts = 0
        promptEpoch += 1
        background()
    }

    suspend fun onBackground() {
        if (prepareBackgroundLock()) pendingLock?.join()
    }

    private fun prepareBackgroundLock(): Boolean {
        hostBackground = true
        peerPermissionVisit?.inactive?.complete(Unit)
        _guideObscured.value = true
        _publicInputEpoch.value += 1
        contentIndexer.cancel()
        enablePrivacyCover()
        promptHeldLock = prompts > 0
        if (hostActivities > 0) return false
        guide.conceal()
        if (_appLockEnabled.value || policy.lockOnBackground) {
            lock(LockReason.BACKGROUND)
            return true
        }
        clearLauncherAction()
        lifecycle.invalidate()
        return false
    }

    fun background() { prepareBackgroundLock() }

    suspend fun checkIdle() {
        withContext(NonCancellable) {
            var concealedEpoch: Long? = null
            var concealedRoute: AppRoute? = null
            var drafts = emptyList<LockDrafts.Save>()
            val beforeClose: (suspend () -> Unit)? = if (!lockDrafts.active) null else {
                { withContext(NonCancellable + Dispatchers.Main) { lockDrafts.save(drafts) } }
            }
            if (withContext(Dispatchers.Default) {
                if (_activeOperation.value?.let { !it.cancelling && it.name != "external-archive" } == true) repository.noteActivity()
                repository.lockIfIdle(beforeClose) {
                    withContext(NonCancellable + Dispatchers.Main) {
                        drafts = lockDrafts.capture()
                        concealPrivateSession()
                        concealedEpoch = lockEpoch
                        concealedRoute = _route.value
                        thumbnails.clear()
                    }
                }
            }) {
                val after = repository.state.value
                if (concealedEpoch != lockEpoch || after is VaultState.Unlocked || after is VaultState.Creating) {
                    return@withContext
                }
                reportLockFailure()
                check(exports.cancelPending()) { "export cleanup failed" }
                if (concealedEpoch != lockEpoch || _route.value != concealedRoute) return@withContext
                privacy.setEnabled(needsPrivacyCover(repository.state.value, _route.value, _recoveryPhrase.value != null))
                lifecycle.finishCleanup(lockEpoch)
            }
        }
    }

    fun goTo(next: AppRoute) {
        if (next == AppRoute.PublicShell || next == AppRoute.PublicSettings) {
            if (trialSubmitted) trialDigest = null
            trialSubmitted = false
        }
        if (next !in setOf(AppRoute.Unlock, AppRoute.AppUnlock, AppRoute.Recover, AppRoute.AppRecover)) clearLauncherAction()
        setRoute(next)
    }

    fun openVaultEntry() {
        trialDigest = null
        trialSubmitted = false
        showVaultEntry()
    }

    private fun showVaultEntry() {
        setRoute(if (repository.state.value is VaultState.NoVault) {
            AppRoute.CreateVault
        } else {
            AppRoute.Unlock
        })
    }

    fun load(query: ObjectQuery) {
        val revision = library.reset(query)
        val guideToken = guide.session.value?.token
        if (query.scope == QueryScope.SEARCH && query.terms.isNullOrBlank()) return
        guarded(clearMessage = false) {
            val result = withContext(Dispatchers.Default) { repository.page(query) }
            if (revision == library.revision) {
                library.replace(result)
                if (!query.terms.isNullOrBlank()) guide.event(dev.po4yka.chur.app.onboarding.GuideStep.SEARCH, guideToken)
            }
        }
    }

    fun loadNextPage() = guarded(clearMessage = false) { library.next() }

    fun loadAlbums() = guarded(clearMessage = false) {
        publishPrivate(_albums) { repository.albums() }
    }

    fun loadTags() = guarded {
        publishPrivate(_tags) { repository.tags() }
    }

    suspend fun refreshExternalChanges(albums: Boolean = false, tags: Boolean = false) {
        val session = privateSession() ?: return
        reload(session.generation)
        if (!session.isCurrent()) return
        if (albums) refreshAlbums(session.generation)
        if (!session.isCurrent()) return
        if (tags) publishPrivate(_tags) { repository.tags() }
    }

    fun loadSlots() = guarded(clearMessage = false) {
        publishPrivate(_slots) { repository.slots() }
    }

    private fun libraryAction(
        copy: (ChurStatus) -> String = ::userCopy,
        action: suspend LibraryMutation.() -> Unit,
    ) = guarded(copy = copy) {
        val session = privateSession() ?: return@guarded
        repository.noteActivity()
        val mutation = LibraryMutation()
        val before = _notice.value
        mutation.action()
        if (mutation.stale && session.isCurrent()) {
            val warning = utilityText("Refresh the library to see the changes.", "Обновите библиотеку, чтобы увидеть изменения.")
            val notice = _notice.value
            if (notice != null && notice !== before) {
                _notice.value = notice.copy(text = notice.text + " " + warning)
            } else say(warning)
        }
    }

    fun setFavorite(objectId: ByteArray, favorite: Boolean, onSuccess: () -> Unit = {}) = libraryAction {
        withContext(Dispatchers.Default) { repository.setFavorite(objectId, favorite) }
        refresh { privateSession()?.let { library.favoritesChanged(listOf(objectId), favorite, it::isCurrent) } }
        onSuccess()
    }

    fun setFavoritesForAll(objectIds: List<ByteArray>, favorite: Boolean,
                           onSuccess: () -> Unit = {}) = libraryAction {
        withContext(Dispatchers.Default) { repository.setFavorites(objectIds, favorite) }
        refresh { privateSession()?.let { library.favoritesChanged(objectIds, favorite, it::isCurrent) } }
        say(utilityText("Updated ${items(objectIds.size)}.", "Обновлено объектов: ${objectIds.size}."))
        onSuccess()
    }

    fun delete(objectId: ByteArray, onSuccess: () -> Unit = {}) = libraryAction {
        withContext(Dispatchers.Default) { repository.delete(objectId) }
        refresh { reload() }
        refresh { refreshAlbums() }
        sayTrashed(listOf(objectId))
        onSuccess()
    }

    fun deleteAll(objectIds: List<ByteArray>, onSuccess: () -> Unit = {}) = libraryAction {
        withContext(Dispatchers.Default) { repository.deleteAll(objectIds) }
        refresh { reload() }
        refresh { refreshAlbums() }
        sayTrashed(objectIds)
        onSuccess()
    }

    fun restoreAll(objectIds: List<ByteArray>, onSuccess: () -> Unit = {}) = libraryAction {
        withContext(Dispatchers.Default) { repository.restoreAll(objectIds) }
        refresh { reload() }
        refresh { refreshAlbums() }
        say(utilityText("Restored ${items(objectIds.size)}.", "Восстановлено объектов: ${objectIds.size}."))
        onSuccess()
    }

    fun permanentlyDeleteAll(objectIds: List<ByteArray>, onSuccess: () -> Unit = {}) = libraryAction(::deletionCopy) {
        val result = try {
            withContext(Dispatchers.Default) { deleteBatch(objectIds, repository::permanentlyDelete) }
        } finally {
            refresh { thumbnails.clear() }
            refresh { reload() }
            refresh { refreshAlbums() }
        }
        if (result.failed != null) {
            say(utilityText(
                "Confirmed deletions: ${result.confirmed}. One deletion is unconfirmed. Not attempted: ${result.unattempted}. ",
                "Удалено: ${result.confirmed}. Удаление одного объекта не подтверждено. Осталось без обработки: ${result.unattempted}. ",
            ) + deletionCopy(result.failed), security = result.failed in SECURITY_STATUSES)
            return@libraryAction
        }
        say(utilityText("Deleted permanently.", "Объекты удалены безвозвратно."))
        onSuccess()
    }

    fun deleteDamagedFiles() = libraryAction {
        try {
            withContext(Dispatchers.Default) { repository.deleteDamagedFiles() }
        } finally {
            refresh { thumbnails.clear() }
            refresh { reload() }
            refresh { refreshAlbums() }
        }
        say(utilityText("Damaged copies removed from this device.", "Повреждённые копии удалены с этого устройства."))
    }

    fun emptyTrash(onSuccess: () -> Unit = {}) = libraryAction(::deletionCopy) {
        try {
            withContext(Dispatchers.Default) { repository.emptyTrash() }
        } finally {
            refresh { thumbnails.clear() }
            refresh { reload() }
            refresh { refreshAlbums() }
        }
        say(utilityText("Deleted permanently.", "Объекты удалены безвозвратно."))
        onSuccess()
    }

    fun restoreTrash(onSuccess: () -> Unit = {}) = libraryAction {
        withContext(Dispatchers.Default) { repository.restoreTrash() }
        refresh { reload() }
        refresh { refreshAlbums() }
        say(utilityText("Restored everything in Trash.", "Все объекты восстановлены из корзины."))
        onSuccess()
    }

    fun removeAllFromAlbum(
        albumId: ByteArray,
        objectIds: List<ByteArray>,
        onSuccess: () -> Unit = {},
    ) = libraryAction {
        withContext(Dispatchers.Default) {
            repository.removeAlbumObjects(albumId, objectIds)
        }
        refresh { reload() }
        refresh { refreshAlbums() }
        say(utilityText("Removed ${items(objectIds.size)} from the album.", "Убрано из альбома: ${objectIds.size}."))
        onSuccess()
    }

    fun placeObjectsInAlbum(
        albumId: ByteArray,
        objectIds: List<ByteArray>,
        fromAlbumId: ByteArray? = null,
        move: Boolean = false,
        expectedGeneration: Long? = null,
        onSuccess: () -> Unit = {},
    ) = libraryAction {
        withContext(Dispatchers.Default) {
            repository.placeAlbumObjects(albumId, "", null, fromAlbumId.takeIf { move }, objectIds, move, expectedGeneration)
        }
        if (expectedGeneration != null && (repository.state.value as? VaultState.Unlocked)?.generation != expectedGeneration) return@libraryAction
        refresh { reload() }
        refresh { refreshAlbums() }
        sayPlaced(objectIds.size, move)
        onSuccess()
    }

    fun createAlbumWithObjects(
        name: String,
        parentId: ByteArray?,
        objectIds: List<ByteArray>,
        fromAlbumId: ByteArray? = null,
        move: Boolean = false,
        onSuccess: () -> Unit = {},
    ) = libraryAction {
        withContext(Dispatchers.Default) {
            repository.placeAlbumObjects(null, name, parentId, fromAlbumId.takeIf { move }, objectIds, move)
        }
        refresh { reload() }
        refresh { refreshAlbums() }
        sayPlaced(objectIds.size, move)
        onSuccess()
    }

    fun createAlbum(name: String) = libraryAction {
        withContext(Dispatchers.Default) { repository.createAlbum(name) }
        refresh { refreshAlbums() }
    }

    fun renameAlbum(albumId: ByteArray, name: String) = libraryAction {
        withContext(Dispatchers.Default) { repository.renameAlbum(albumId, name) }
        refresh { refreshAlbums() }
    }

    fun deleteAlbum(albumId: ByteArray, onSuccess: () -> Unit = {}) = libraryAction {
        withContext(Dispatchers.Default) { repository.deleteAlbum(albumId) }
        refresh { reload() }
        refresh { refreshAlbums() }
        say(utilityText("Album deleted.", "Альбом удалён."))
        onSuccess()
    }

    fun moveAlbum(
        albumId: ByteArray,
        parentId: ByteArray?,
        beforeId: ByteArray?,
        onSuccess: () -> Unit = {},
    ) = libraryAction {
        withContext(Dispatchers.Default) { repository.moveAlbum(albumId, parentId, beforeId) }
        refresh { refreshAlbums() }
        onSuccess()
    }

    fun moveAlbumMember(
        albumId: ByteArray,
        objectId: ByteArray,
        beforeId: ByteArray?,
        onSuccess: () -> Unit = {},
    ) = libraryAction {
        withContext(Dispatchers.Default) { repository.moveAlbumMember(albumId, objectId, beforeId) }
        refresh { reload() }
        onSuccess()
    }

    fun setTagForAll(
        tagId: ByteArray,
        objectIds: List<ByteArray>,
        tagged: Boolean,
        onSuccess: () -> Unit = {},
    ) = libraryAction {
        withContext(Dispatchers.Default) {
            repository.applyTagSelection(tagId, "", objectIds, tagged)
        }
        refresh { reload() }
        say(utilityText("Updated ${items(objectIds.size)}.", "Обновлено объектов: ${objectIds.size}."))
        onSuccess()
    }

    fun createTagWithObjects(name: String, objectIds: List<ByteArray>, onSuccess: () -> Unit = {}) = libraryAction {
        withContext(Dispatchers.Default) {
            repository.applyTagSelection(null, name, objectIds, true)
        }
        refresh { reload() }
        refresh { publishPrivate(_tags) { repository.tags() } }
        say(utilityText("Updated ${items(objectIds.size)}.", "Обновлено объектов: ${objectIds.size}."))
        onSuccess()
    }

    fun createTag(name: String) = libraryAction {
        withContext(Dispatchers.Default) { repository.createTag(name) }
        refresh { publishPrivate(_tags) { repository.tags() } }
    }

    fun renameTag(tagId: ByteArray, name: String) = libraryAction {
        withContext(Dispatchers.Default) { repository.renameTag(tagId, name) }
        refresh { reload() }
        refresh { publishPrivate(_tags) { repository.tags() } }
    }

    fun deleteTag(tagId: ByteArray, onSuccess: () -> Unit = {}) = libraryAction {
        withContext(Dispatchers.Default) { repository.deleteTag(tagId) }
        refresh { reload() }
        refresh { publishPrivate(_tags) { repository.tags() } }
        say(utilityText("Tag deleted.", "Метка удалена."))
        onSuccess()
    }

    private suspend fun sayTrashed(objectIds: List<ByteArray>) {
        say(utilityText("Moved ${items(objectIds.size)} to Trash.", "Перемещено в корзину: ${objectIds.size}."), action = utilityText("Undo", "Отменить") to { restoreAll(objectIds) })
    }

    private suspend fun sayPlaced(count: Int, move: Boolean) {
        say(if (move) utilityText("Moved ${items(count)} to the album.", "Перемещено в альбом: $count.")
            else utilityText("Added ${items(count)} to the album.", "Добавлено в альбом: $count."))
    }

    fun listenForPeer(address: String) = peerAction { it.listen(address) }

    fun editPeerInvitation(input: String) {
        if (!peerInBackground && repository.state.value is VaultState.Unlocked) peerDraft.edit(input)
    }

    fun connectToPeer() {
        val invitation = peerDraft.current() ?: return
        peerAction { engine ->
            engine.connect(invitation) { open ->
                val current = withContext(Dispatchers.Main) { peerDraft.current() == invitation }
                if (!current) throw CancellationException("peer invitation expired")
                if (localNetworkAlert) openIosPeerConnection(invitation, open) else open()
            }
            withContext(Dispatchers.Main) { if (peerInvitation.value.text == invitation) peerDraft.clear() }
        }
    }

    fun stopPeerSync() {
        peerDraft.clear()
        peerTransport.cancelChildren()
    }

    private class PeerPermissionVisit {
        val inactive = CompletableDeferred<Unit>()
        val active = CompletableDeferred<Unit>()
    }

    private suspend fun openIosPeerConnection(invitation: String, open: suspend () -> Unit) = withContext(Dispatchers.Main) {
        val visit = PeerPermissionVisit()
        val prompt = beginPrompt()
        peerPermissionVisit = visit
        try {
            try {
                withContext(Dispatchers.Default) { open() }
            } catch (failure: ChurFailure) {
                if (failure.status != ChurStatus.NETWORK_FAILURE) throw failure
                if (withTimeoutOrNull(1_000L) { visit.inactive.await() } == null) throw failure
                val remaining = peerDraft.remainingMillis()
                if (remaining <= 0L || withTimeoutOrNull(remaining) { visit.active.await() } == null ||
                    peerDraft.current() != invitation) throw failure
                withContext(Dispatchers.Default) { open() }
            }
        } finally {
            if (peerPermissionVisit === visit) peerPermissionVisit = null
            endPrompt(prompt)
        }
    }

    private fun peerAction(action: suspend (PeerSyncCoordinator) -> Unit) = guarded(copy = ::peerCopy, context = peerTransport) {
        if (peerInBackground) return@guarded
        val engine = sync ?: return@guarded
        val generation = (repository.state.value as? VaultState.Unlocked)?.generation ?: return@guarded
        withSyncCatalogRefresh(generation) { withContext(Dispatchers.Default) { action(engine) } }
    }

    internal suspend fun <T> withSyncCatalogRefresh(generation: Long, operation: suspend () -> T): T =
        try { operation() } finally {
            val mutation = LibraryMutation()
            mutation.refresh { refreshAlbums(generation) }
            mutation.refresh { reload(generation) }
            if (mutation.stale) say(utilityText("Refresh the library to see the changes.", "Обновите библиотеку, чтобы увидеть изменения."))
        }

    fun prepareDevicePairing() = pairingAction {
        val request = (sync ?: return@pairingAction).prepareDevicePairing()
        _devicePairing.value = _devicePairing.value.copy(
            requestCode = request.request.toHex().chunked(32).joinToString("\n"),
            requestFingerprint = request.fingerprint,
        )
    }
    fun inspectDevicePairing(requestHex: String) = pairingAction {
        val preview = (sync ?: return@pairingAction).inspectDevicePairing(pairingRequestBytes(requestHex))
        _pairingApproval.value?.fill(0)
        _pairingApproval.value = null
        _devicePairing.value = _devicePairing.value.copy(
            inspectedRequestCode = requestHex, inspectedFingerprint = preview.fingerprint, approvalReady = false,
        )
    }
    fun approveDevicePairing(requestHex: String, expectedFingerprint: String) = pairingAction {
        val engine = sync ?: return@pairingAction
        val preview = _devicePairing.value
        if (preview.inspectedRequestCode != requestHex || preview.inspectedFingerprint != expectedFingerprint)
            throw ChurFailure(ChurStatus.AUTHENTICATION_FAILED, "compare the device fingerprint again")
        val approval = withContext(Dispatchers.Default) { engine.approveDevicePairing(pairingRequestBytes(requestHex), expectedFingerprint) }
        _pairingApproval.value?.fill(0)
        _pairingApproval.value = approval
        _devicePairing.value = _devicePairing.value.copy(approvalReady = true)
        say(utilityText("Device approved. Save the encrypted approval file and connect directly to finish pairing.", "Устройство одобрено. Сохраните зашифрованный файл подтверждения и подключитесь напрямую, чтобы завершить сопряжение."))
    }
    fun acceptPairingApproval(approval: ByteArray) {
        if (_devicePairing.value.busy) return
        val captured = approval.copyOf()
        pairingAction {
            try {
                withContext(Dispatchers.Default) { sync?.acceptPairingApproval(captured) }
                say(utilityText("Approval verified. Connect directly to the approving device to finish pairing.", "Подтверждение проверено. Чтобы завершить сопряжение, подключитесь напрямую к устройству, которое одобрило запрос."))
            } finally { captured.fill(0) }
        }
    }
    fun loadPairedDevices() = pairingAction {
        _devicePairing.value = _devicePairing.value.copy(devices = sync?.pairedDevices())
    }
    fun revokePairedDevice(peer: dev.po4yka.chur.ffi.PairedDevice) = pairingAction {
        val engine = sync ?: return@pairingAction
        withContext(Dispatchers.Default) { engine.revokePairedDevice(peer.deviceId, peer.fingerprint) }
        _devicePairing.value = _devicePairing.value.copy(devices = engine.pairedDevices())
        say(utilityText("Device revoked locally. Sync with your other devices to propagate the revocation.", "Доступ устройства отозван локально. Синхронизируйте остальные устройства, чтобы они применили отзыв."))
    }
    private fun pairingAction(body: suspend () -> Unit) {
        if (_devicePairing.value.busy) return
        val epoch = lockEpoch
        _devicePairing.value = _devicePairing.value.copy(busy = true)
        guarded(context = sessionSync) {
            try { body() } finally {
                if (lockEpoch == epoch) _devicePairing.value = _devicePairing.value.copy(busy = false)
            }
        }
    }
    private fun pairingRequestBytes(requestHex: String): ByteArray {
        val compact = requestHex.filterNot(Char::isWhitespace)
        if (compact.length != 420) throw ChurFailure(ChurStatus.INVALID_INPUT, "invalid device request length")
        return try { compact.fromHex() } catch (_: IllegalArgumentException) {
            throw ChurFailure(ChurStatus.INVALID_INPUT, "invalid hexadecimal device request")
        }
    }

    fun addRecoverySlot() = requestPhrase {
        val session = privateSession() ?: return@requestPhrase
        val strict = _deviceSlotStrict.value
        val android = deviceUnlock.available
        val prompt = if (deviceUnlock.ownerCheckTakesScreen(strict)) {
            beginHostActivity()
            null
        } else {
            beginPrompt()
        }
        var current = true
        val check = try {
            if (android) {
                deviceUnlock.confirmOwner(strict)
            } else {
                appleDeviceUnlock.confirmOwner(strict)
            }
        } catch (_: ChurFailure) {
            say(utilityText("This device could not confirm it's you. Try again.", "Не удалось подтвердить вашу личность. Попробуйте ещё раз."))
            return@requestPhrase
        } finally {
            if (prompt == null) endHostActivity() else current = endPrompt(prompt)
        }
        if (!current || !session.isCurrent()) return@requestPhrase
        when (check) {
            OwnerCheck.CONFIRMED -> Unit
            OwnerCheck.CANCELLED -> return@requestPhrase
            OwnerCheck.NOT_SET_UP -> {
                say(
                    if (strict) {
                        utilityText(
                            "Set up a fingerprint or face unlock first. With Biometrics only on, " +
                                "Chur asks for it before it shows a recovery phrase.",
                            "Сначала настройте разблокировку по лицу или отпечатку пальца. В режиме «Только биометрия» " +
                                "Чур запрашивает её перед показом фразы восстановления.",
                        )
                    } else {
                        utilityText(
                            "Set a screen lock on this device first. Chur asks for it before it shows a recovery phrase.",
                            "Сначала настройте блокировку экрана. Перед показом фразы восстановления Чур попросит " +
                                "подтвердить личность с помощью блокировки экрана.",
                        )
                    },
                )
                return@requestPhrase
            }
        }
        val phrase = nativeEntry(session.epoch) { repository.beginRecoverySlot() }
        if (session.isCurrent()) _recoveryPhrase.value = phrase
    }

    fun changePassword(password: String) = guarded {
        if (!isAcceptableNewPassword(password)) {
            say(newPasswordRule)
            return@guarded
        }
        val bytes = password.encodeToByteArray()
        try {
            withContext(Dispatchers.Default) { repository.changePassword(bytes) }
        } finally {
            bytes.fill(0)
        }
        say(utilityText("Vault credential changed. Existing backups still use the old credential.", "Данные для входа изменены. Для существующих резервных копий по-прежнему нужен прежний пароль или ПИН-код."))
        publishPrivate(_slots) { repository.slots() }
    }

    suspend fun detailOf(objectId: ByteArray): ObjectDetail? {
        val guideToken = guide.session.value?.token
        return try {
            withContext(Dispatchers.Default) { repository.detail(objectId) }.also {
                guide.event(dev.po4yka.chur.app.onboarding.GuideStep.OPEN, guideToken)
            }
        } catch (failure: ChurFailure) {
            say(userCopy(failure.status))
            null
        }
    }

    fun export(objectId: ByteArray, target: ExportTarget = ExportTarget.DEFAULT, uri: String? = null) =
        guarded { tracked("export") { token -> exportOne(objectId, token, target, uri) } }

    fun recordPrivateNoteActivity(generation: Long) {
        scope.launch(Dispatchers.Default) {
            try { repository.privateNoteActivity(generation) } catch (_: ChurFailure) {
            }
        }
    }

    fun exportPrivateNote(request: PrivateNoteExportRequest, target: ExportTarget, uri: String? = null) = guarded {
        var destination = if (target == ExportTarget.FILES && uri != null) {
            withContext(Dispatchers.Default) { exports.create("", "", target, uri) }
                ?: throw ChurFailure(ChurStatus.IO_FAILURE, "the export destination")
        } else null
        var published = false
        try {
            tracked("export") { token ->
                fun checkSession() {
                    if ((repository.state.value as? VaultState.Unlocked)?.generation != request.generation) {
                        throw ChurFailure(ChurStatus.SESSION_EXPIRED, "the private note export")
                    }
                    if (cancellationRequested(token)) throw ChurFailure(ChurStatus.CANCELLED, "the private note export")
                }
                checkSession()
                val output = destination ?: withContext(Dispatchers.Default) { exports.create(
                    request.filename, request.contentType, target, uri, request.exportSize,
                ) } ?: throw ChurFailure(ChurStatus.IO_FAILURE, "the export destination")
                destination = output
                checkSession()
                val nativeOperation = withContext(Dispatchers.Default) {
                    val attachmentId = request.attachmentId
                    if (attachmentId == null) repository.beginPrivateNoteExport(request.generation, request.noteId, request.revision, output.descriptor)
                    else repository.beginPrivateNoteAttachmentExport(request.generation, request.noteId, request.revision, attachmentId, output.descriptor)
                }
                val terminal = try { drain(nativeOperation, token) } finally { closeOperation(nativeOperation) }
                if (terminal != 0) throw ChurFailure(ChurStatus.fromValue(terminal), "the private note export")
                checkSession()
                if (!withContext(Dispatchers.Default) { output.publishChecked() }) throw ChurFailure(ChurStatus.IO_FAILURE, "the export destination")
                checkSession()
                published = true
                say(utilityText("Note exported. The destination may keep an unencrypted copy.", "Заметка экспортирована. В месте назначения может остаться незашифрованная копия."))
            }
        } finally {
            try { if (!published) destination?.discard() } finally { destination?.close() }
        }
    }

    private suspend fun exportOne(objectId: ByteArray, token: Long, target: ExportTarget, uri: String?) {
        var destination = if (target == ExportTarget.FILES && uri != null) {
            withContext(Dispatchers.Default) { exports.create("", "", target, uri) }
                ?: throw ChurFailure(ChurStatus.IO_FAILURE, "the export destination")
        } else null
        var published = false
        try {
            val detail = withContext(Dispatchers.Default) { repository.detail(objectId) }
            val output = destination ?: withContext(Dispatchers.Default) { exports.create(
                detail.filename.ifBlank { "chur-export" }, detail.contentType, target, uri, detail.plaintextSize,
            ) } ?: throw ChurFailure(ChurStatus.IO_FAILURE, "the export destination")
            destination = output
            writeVerifiedExport(objectId, output, token)
            published = true
            say(utilityText("Export prepared. The destination may keep a plaintext copy.", "Всё готово к экспорту. В месте назначения может остаться незашифрованная копия."))
        } finally {
            try {
                if (!published) destination?.discard()
            } finally {
                destination?.close()
            }
        }
    }

    private suspend fun writeVerifiedExport(objectId: ByteArray, output: ExportSink.Destination, token: Long) {
        if (cancellationRequested(token)) throw ChurFailure(ChurStatus.CANCELLED, "the export")
        val operation = withContext(Dispatchers.Default) { repository.beginExport(objectId, output.descriptor) }
        val terminal = try { drain(operation, token) } finally { closeOperation(operation) }
        if (terminal != 0) throw ChurFailure(ChurStatus.fromValue(terminal), "the export")
        if (cancellationRequested(token) || repository.state.value !is VaultState.Unlocked) {
            throw ChurFailure(ChurStatus.CANCELLED, "the export")
        }
        if (!withContext(Dispatchers.Default) { output.publishChecked() }) throw ChurFailure(ChurStatus.IO_FAILURE, "the export destination")
        if (cancellationRequested(token) || repository.state.value !is VaultState.Unlocked) {
            throw ChurFailure(ChurStatus.CANCELLED, "the export")
        }
    }

    fun restoreLivePhoto(objectId: ByteArray, uri: String) {
        val requestedGeneration = (repository.state.value as? VaultState.Unlocked)?.generation
        val requestedObject = objectId.copyOf()
        guarded {
            var root: ExportDirectory? = null
            var child: ExportDirectory? = null
            try {
                tracked("live-photo-export") { token ->
                    withContext(Dispatchers.Default) {
                        root = exports.openDirectory(uri)
                            ?: throw ChurFailure(ChurStatus.IO_FAILURE, "the Live Photo directory")
                        fun cancelled() = cancellationRequested(token) || requestedGeneration == null ||
                            (repository.state.value as? VaultState.Unlocked)?.generation != requestedGeneration
                        if (cancelled()) throw ChurFailure(ChurStatus.CANCELLED, "the Live Photo export")
                        child = root?.createDirectory("Live Photo")
                            ?: throw ChurFailure(ChurStatus.IO_FAILURE, "the Live Photo directory")
                        val count = restoreLivePhotoResources(repository, requestedObject, requireNotNull(child),
                            cancelled = ::cancelled,
                            onProgress = { item, total ->
                                _activeOperation.update { current -> current?.takeIf { it.id == token }?.copy(
                                    item = item, items = total, processed = 0, total = 0, stage = 1, cancellable = true,
                                ) ?: current }
                            })
                        say(utilityText("Live Photo restored: $count resources and a portable original. Exported copies are unencrypted.", "Live Photo восстановлено. Экспортированы переносимый оригинал и ресурсы ($count). Копии не зашифрованы."))
                    }
                }
            } finally {
                withContext(NonCancellable + Dispatchers.Default) {
                    try { child?.close() } finally { root?.close() }
                }
            }
        }
    }

    fun exportAlbum(albumId: ByteArray, uri: String) {
        val requestedGeneration = (repository.state.value as? VaultState.Unlocked)?.generation
        val requestedAlbum = albumId.copyOf()
        guarded {
            var selectedRoot: ExportDirectory? = null
            var outcome: AlbumExportOutcome? = null
            var cleanupFailed = false
            var rootClosed = false
            suspend fun closeRoot() {
                if (rootClosed) return
                rootClosed = true
                withContext(NonCancellable + Dispatchers.Default) {
                    try { selectedRoot?.close() }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { cleanupFailed = true }
                }
            }
            try {
                withContext(Dispatchers.Default) {
                    selectedRoot = exports.openDirectory(uri)
                        ?: throw ChurFailure(ChurStatus.IO_FAILURE, "the export directory")
                }
                val root = requireNotNull(selectedRoot)
                outcome = tracked("album-export") { token ->
                    try {
                        withContext(Dispatchers.Default) {
                            fun invalidated() = requestedGeneration == null ||
                                (repository.state.value as? VaultState.Unlocked)?.generation != requestedGeneration
                            if (invalidated()) throw ChurFailure(ChurStatus.CANCELLED, "the album export")
                            val catalogGeneration = repository.page(ObjectQuery(limit = 1)).catalogGeneration
                            exportAlbumTree(
                                albumId = requestedAlbum,
                                albums = repository.albums(),
                                root = root,
                                page = repository::page,
                                expectedGeneration = catalogGeneration,
                                cancelled = { cancellationRequested(token) || invalidated() },
                                onItem = { item, count ->
                                    _activeOperation.update { current -> current?.takeIf { it.id == token }?.copy(
                                        item = item, items = count, processed = 0, total = 0, stage = 1,
                                        cancellable = true,
                                    ) ?: current }
                                },
                                export = { directory, objectId ->
                                    val detail = repository.detail(objectId)
                                    if (invalidated()) throw ChurFailure(ChurStatus.CANCELLED, "the album export")
                                    val destination = directory.createFile(
                                        safeExportName(detail.filename, "chur-export"), detail.contentType, detail.plaintextSize,
                                    ) ?: throw ChurFailure(ChurStatus.IO_FAILURE, "the export destination")
                                    var published = false
                                    try {
                                        writeVerifiedExport(objectId, destination, token)
                                        if (invalidated()) throw ChurFailure(ChurStatus.CANCELLED, "the album export")
                                        published = true
                                    } finally {
                                        try { if (!published) destination.discard() } finally { destination.close() }
                                    }
                                },
                            )
                        }
                    } finally { closeRoot() }
                }
            } finally { closeRoot() }
            outcome?.let {
                val result = if (cleanupFailed) it.copy(status = it.status ?: ChurStatus.IO_FAILURE, cleanupFailed = true) else it
                say(result.summary(), security = result.status in SECURITY_STATUSES)
            }
        }
    }

    fun exportAll(
        objectIds: List<ByteArray>,
        target: ExportTarget = ExportTarget.DEFAULT,
        onSuccess: () -> Unit = {},
    ) = guarded {
        var exported = 0
        try {
            tracked("export") { token ->
                objectIds.forEach {
                    if (cancellationRequested(token)) {
                        throw ChurFailure(ChurStatus.CANCELLED, "the export")
                    }
                    exportOne(it, token, target, null)
                    exported += 1
                }
                if (cancellationRequested(token)) {
                    throw ChurFailure(ChurStatus.CANCELLED, "the export")
                }
                onSuccess()
            }
        } catch (failure: ChurFailure) {
            if (failure.status == ChurStatus.CANCELLED && exported > 0) {
                say(utilityText("Cancelled after exporting $exported. Exported copies remain outside the vault.", "Экспорт отменён. За пределами хранилища остались экспортированные копии ($exported)."))
            } else {
                throw failure
            }
        }
    }

    private val archiveCredentials = mutableSetOf<ArchiveCredentialHold>()

    fun retainArchiveCredential(credential: ArchiveCredential): ArchiveCredentialHold =
        ArchiveCredentialHold(credential) { archiveCredentials.remove(it) }.also { archiveCredentials.add(it) }

    private fun clearArchiveCredentials() {
        val pending = archiveCredentials.toList()
        archiveCredentials.clear()
        pending.forEach { it.revoke() }
    }

    private var externalArchiveSecret: ArchiveCredential? = null
    private var externalArchiveBytes: ByteArray? = null
    private fun clearExternalArchiveSecret() {
        externalArchiveSecret?.clear(); externalArchiveSecret = null
        externalArchiveBytes?.fill(0); externalArchiveBytes = null
    }
    private var externalArchiveReturn: AppRoute = AppRoute.PublicSettings
    private var externalArchiveGeneration: Long? = null
    internal val externalArchiveVisit: Long get() = routeVisit
    internal fun externalArchiveCurrent(visit: Long): Boolean =
        _route.value == AppRoute.EncryptFiles && routeVisit == visit

    fun openExternalArchive() {
        if (_route.value != AppRoute.PublicSettings && _route.value != AppRoute.Vault) return
        if (_activeOperation.value != null) { report(utilityText("Finish the current operation first.", "Сначала завершите текущую операцию.")); return }
        externalArchiveReturn = _route.value
        externalArchiveGeneration = (repository.state.value as? VaultState.Unlocked)?.generation
        privacy.setEnabled(true)
        setRoute(AppRoute.EncryptFiles)
    }

    fun closeExternalArchive() {
        if (_route.value != AppRoute.EncryptFiles) return
        cancelActiveOperation()
        val sameVault = externalArchiveGeneration != null &&
            (repository.state.value as? VaultState.Unlocked)?.generation == externalArchiveGeneration
        val next = if (externalArchiveReturn == AppRoute.Vault && sameVault) AppRoute.Vault else AppRoute.PublicSettings
        setRoute(next)
        privacy.setEnabled(next == AppRoute.Vault)
    }

    internal fun externalArchiveActivity(visit: Long): (() -> Unit)? {
        if (!externalArchiveCurrent(visit)) return null
        val epoch = promptEpoch
        beginHostActivity()
        var ended = false
        return {
            if (!ended) {
                ended = true
                if (promptEpoch == epoch) endHostActivity()
            }
        }
    }

    fun exportExternalArchive(
        visit: Long,
        selection: ExternalArchiveSelection,
        credential: ArchiveCredential,
        target: ExportTarget,
        uri: String? = null,
    ) = guarded {
        val opened = mutableListOf<dev.po4yka.chur.imports.PickedMedia>()
        var destination: ExportSink.Destination? = null
        var password: ByteArray? = null
        var published = false
        var nativeOperation: OperationHandle? = null
        try {
            if (target == ExportTarget.FILES && uri != null) {
                destination = withContext(Dispatchers.Default) { exports.createArchive("", "", target, uri) }
                    ?: throw ChurFailure(ChurStatus.IO_FAILURE, "the archive destination")
            }
            tracked("external-archive") { token ->
                fun checkOwner() {
                    if (!externalArchiveCurrent(visit) || cancellationRequested(token)) {
                        throw ChurFailure(ChurStatus.CANCELLED, "the external archive")
                    }
                }
                checkOwner()
                externalArchiveSecret = credential
                if (selection.count !in 1..32 || target !in listOf(ExportTarget.FILES, ExportTarget.SHARE)) {
                    throw ChurFailure(ChurStatus.INVALID_INPUT, "the external archive")
                }
                val files = mutableListOf<dev.po4yka.chur.ffi.ExternalArchiveFile>()
                var knownTotal = 0L
                for (index in 0 until selection.count) {
                    checkOwner()
                    val source = withContext(Dispatchers.Default) {
                        selection.open(index) { _, _ ->
                            externalArchiveCurrent(visit) && !cancellationRequested(token)
                        }?.also { opened += it }
                    } ?: throw ChurFailure(ChurStatus.IO_FAILURE, "the external file")
                    checkOwner()
                    source.knownLength?.let { size ->
                        if (size < 0 || size > 4L * 1024 * 1024 * 1024 - knownTotal) {
                            throw ChurFailure(ChurStatus.RESOURCE_LIMIT_EXCEEDED, "the external files")
                        }
                        knownTotal += size
                    }
                    files += dev.po4yka.chur.ffi.ExternalArchiveFile(source.nativeDescriptor,
                        source.originalFilename?.takeIf { it.isNotBlank() } ?: "file-${index + 1}", source.contentTypeHint, source.knownLength)
                }
                val capacity = if (destination != null) Long.MAX_VALUE else exports.archiveCapacity(target)
                if (capacity <= 0) throw ChurFailure(ChurStatus.RESOURCE_LIMIT_EXCEEDED, "the archive destination")
                val output = destination ?: withContext(Dispatchers.Default) { exports.createArchive("chur-archive.churbak", "application/octet-stream", target, uri, capacity) }
                    ?: throw ChurFailure(ChurStatus.IO_FAILURE, "the archive destination")
                destination = output
                val bytes = credential.copyBytes()
                password = bytes
                externalArchiveBytes = bytes
                try {
                    withContext(Dispatchers.Default) {
                        nativeOperation = repository.beginExternalArchive(files, bytes, output.descriptor, capacity)
                    }
                } finally { bytes.fill(0); credential.clear() }
                val operation = requireNotNull(nativeOperation)
                val result = drainProgress(operation, token, keepVaultAlive = false)
                closeOperation(operation)
                nativeOperation = null
                if (result.status != 0) throw ChurFailure(ChurStatus.fromValue(result.status), "the external archive")
                checkOwner()
                if (!withContext(Dispatchers.Default) { output.publishChecked() }) throw ChurFailure(ChurStatus.IO_FAILURE, "the archive destination")
                checkOwner()
                published = true
                say(utilityText("Encrypted archive ready. Use its password to restore it or import fresh copies. The library was not changed.", "Зашифрованный архив готов. С его паролем можно восстановить архив или импортировать копии. Библиотека не изменилась."))
            }
        } finally {
            nativeOperation?.let { runCatching { closeOperation(it) } }
            password?.fill(0)
            credential.clear()
            if (externalArchiveSecret === credential) clearExternalArchiveSecret()
            opened.forEach { runCatching { it.close() } }
            runCatching { selection.close() }
            destination?.let { output ->
                try { if (!published) output.discard() } finally { output.close() }
            }
        }
    }

    fun exportSelectiveArchive(
        request: SelectiveExportRequest,
        credential: ArchiveCredential,
        target: ExportTarget,
        uri: String? = null,
    ) = guarded {
        var bytes: ByteArray? = null
        var destination: ExportSink.Destination? = null
        var published = false
        try {
            if (target == ExportTarget.FILES && uri != null) {
                destination = withContext(Dispatchers.Default) { exports.createArchive("", "", target, uri) }
                    ?: throw ChurFailure(ChurStatus.IO_FAILURE, "the archive destination")
            }
            tracked("archive-export") { token ->
                fun checkSession() {
                    if ((repository.state.value as? VaultState.Unlocked)?.generation != request.generation) {
                        throw ChurFailure(ChurStatus.SESSION_EXPIRED, "the archive export")
                    }
                    if (cancellationRequested(token)) throw ChurFailure(ChurStatus.CANCELLED, "the archive export")
                }
                checkSession()
                if (target != ExportTarget.FILES && target != ExportTarget.SHARE) {
                    throw ChurFailure(ChurStatus.INVALID_INPUT, "the archive destination")
                }
                val capacity = if (destination != null) Long.MAX_VALUE else exports.archiveCapacity(target)
                if (capacity <= 0) throw ChurFailure(ChurStatus.RESOURCE_LIMIT_EXCEEDED, "the archive destination")
                val output = destination ?: withContext(Dispatchers.Default) { exports.createArchive("chur-archive.churbak", "application/octet-stream", target, uri, capacity) }
                    ?: throw ChurFailure(ChurStatus.IO_FAILURE, "the archive destination")
                destination = output
                val password = credential.copyBytes()
                bytes = password
                val nativeOperation = try {
                    withContext(Dispatchers.Default) {
                        repository.beginSelectiveExport(request.generation, request.objectIds, request.albumIds,
                            request.notes, password, output.descriptor, capacity)
                    }
                } finally { password.fill(0); credential.clear() }
                val result = try { drainProgress(nativeOperation, token) } finally { closeOperation(nativeOperation) }
                if (result.status != 0) throw ChurFailure(ChurStatus.fromValue(result.status), "the archive export")
                checkSession()
                if (!withContext(Dispatchers.Default) { output.publishChecked() }) throw ChurFailure(ChurStatus.IO_FAILURE, "the archive destination")
                checkSession()
                published = true
                say(utilityText("Encrypted archive ready. Open it with its archive password using Restore or Import encrypted archive.", "Зашифрованный архив готов. Чтобы открыть его, выберите восстановление или импорт зашифрованного архива и введите его пароль."))
            }
        } finally {
            bytes?.fill(0)
            credential.clear()
            try { if (!published) destination?.discard() } finally { destination?.close() }
        }
    }

    fun discardArchiveDestination(uri: String) = guarded(clearMessage = false) {
        val destination = withContext(Dispatchers.Default) { exports.create("", "", ExportTarget.FILES, uri) } ?: return@guarded
        try { destination.discard() } finally { destination.close() }
    }

    fun importSelectiveArchive(generation: Long, sourceFd: Int, credential: ArchiveCredential, close: () -> Unit) {
        val hold = retainArchiveCredential(credential)
        guarded {
            var bytes: ByteArray? = null
            try {
                tracked("archive-import") { token ->
                    if ((repository.state.value as? VaultState.Unlocked)?.generation != generation) {
                        throw ChurFailure(ChurStatus.SESSION_EXPIRED, "the archive import")
                    }
                    val password = credential.copyBytes()
                    bytes = password
                    val operation = try {
                        withContext(Dispatchers.Default) { repository.beginSelectiveImport(generation, sourceFd, password) }
                    } finally { password.fill(0); credential.clear() }
                    val result = try { drainProgress(operation, token) } finally { closeOperation(operation) }
                    if ((repository.state.value as? VaultState.Unlocked)?.generation != generation) return@tracked
                    val revision = library.revision
                    val query = library.query.copy(cursor = null)
                    val refreshed = try {
                        withContext(Dispatchers.Default) {
                            fun checkGeneration() {
                                if ((repository.state.value as? VaultState.Unlocked)?.generation != generation) {
                                    throw ChurFailure(ChurStatus.SESSION_EXPIRED, "the archive import")
                                }
                            }
                            checkGeneration()
                            val importedPage = repository.page(query)
                            checkGeneration()
                            val importedAlbums = repository.albums()
                            checkGeneration()
                            val importedTags = repository.tags()
                            checkGeneration()
                            Triple(importedPage, importedAlbums, importedTags)
                        }
                    } catch (cancelled: CancellationException) { throw cancelled
                    } catch (_: Exception) { null }
                    if ((repository.state.value as? VaultState.Unlocked)?.generation != generation) return@tracked
                    if (refreshed != null) {
                        if (library.revision == revision) library.replace(refreshed.first)
                        _albums.value = refreshed.second
                        _tags.value = refreshed.third
                    }
                    val refreshCopy = if (refreshed == null) utilityText(" Refresh the library to see the imported items.", " Обновите библиотеку, чтобы увидеть импортированные объекты.") else ""
                    if (result.status == 0) {
                        say(utilityText("${result.processed} items imported from the encrypted archive. Existing items were kept.", "Импортировано из зашифрованного архива: ${result.processed}. Существующие объекты сохранены.") + refreshCopy)
                    } else if (result.processed > 0) {
                        say(utilityText("${result.processed} items saved. Saved originals and notes remain; tags, previews, or album organization may be incomplete. ", "Сохранено объектов: ${result.processed}. Оригиналы и заметки сохранены. Некоторые метки, миниатюры или сведения об альбомах могли не сохраниться. ") +
                            userCopy(ChurStatus.fromValue(result.status)) + refreshCopy)
                    } else {
                        throw ChurFailure(ChurStatus.fromValue(result.status), "the archive import")
                    }
                }
            } finally {
                bytes?.fill(0)
                credential.clear()
                hold.release()
                close()
            }
        }
    }

    fun restoreArchiveAsSeparateVault() = guarded {
        if (_activeOperation.value != null) { say(utilityText("Finish the current operation first.", "Сначала завершите текущую операцию.")); return@guarded }
        val epoch = endOpenSession()
        if (epoch != lockEpoch) return@guarded
        privacy.setEnabled(true)
        setRoute(AppRoute.RestoreBackup)
    }

    fun createBackup(target: ExportTarget = ExportTarget.DEFAULT) = guarded {
        tracked("backup") { token ->
            val destination = withContext(Dispatchers.Default) { exports.createArchive("chur-backup", "application/octet-stream", target, null) }
                ?: throw ChurFailure(ChurStatus.IO_FAILURE, "the backup destination")
            var published = false
            try {
                val operation = withContext(Dispatchers.Default) {
                    repository.beginBackup(destination.descriptor)
                }
                val terminal = try {
                    drain(operation, token)
                } finally {
                    closeOperation(operation)
                }
                if (terminal != 0) {
                    throw ChurFailure(ChurStatus.fromValue(terminal), "the backup")
                }
                if (_activeOperation.value?.id != token) {
                    throw ChurFailure(ChurStatus.CANCELLED, "the backup")
                }
                if (!withContext(Dispatchers.Default) { destination.publishChecked() }) {
                    throw ChurFailure(ChurStatus.IO_FAILURE, "the backup destination")
                }
                published = true
                if (target == ExportTarget.SHARE) {
                    say(utilityText("Backup ready. Choose where to save or share it.", "Резервная копия готова. Выберите, куда её сохранить или отправить."))
                } else {
                    say(utilityText("Backup prepared. It opens with the password or phrase you use now.", "Резервная копия подготовлена. Для открытия нужен текущий пароль или фраза восстановления."))
                }
            } finally {
                try {
                    if (!published) destination.discard()
                } finally {
                    destination.close()
                }
            }
        }
    }

    fun restoreBackup(sourceFd: Int, password: String, close: (cancelled: Boolean) -> Unit) =
        restoreBackup(sourceFd, ArchiveCredential(password), close)

    fun restoreBackup(sourceFd: Int, credential: ArchiveCredential, close: (cancelled: Boolean) -> Unit) {
        val guideToken = guide.session.value?.token
        val hold = retainArchiveCredential(credential)
        guarded {
            var bytes: ByteArray? = null
            var cancelled = false
            var heldActivity = false
            try {
                val password = credential.copyBytes()
                bytes = password
                beginHostActivity()
                heldActivity = true
                tracked("restore") { token ->
                    val operation = withContext(Dispatchers.Default) {
                        repository.beginRestore(sourceFd, password)
                    }
                    val terminal = try {
                        drain(operation, token)
                    } finally {
                        closeOperation(operation)
                    }
                    if (terminal != 0) {
                        cancelled = terminal == ChurStatus.CANCELLED.value
                        if (terminal == ChurStatus.CONFLICT.value) {
                            say(utilityText("This vault could not be created. Try a different credential.", "Не удалось создать хранилище. Попробуйте другой пароль или ПИН-код."))
                            return@tracked
                        }
                        throw ChurFailure(ChurStatus.fromValue(terminal), "the restore")
                    }
                    withContext(Dispatchers.Default) { repository.start() }
                    guide.event(dev.po4yka.chur.app.onboarding.GuideStep.RESTORE, guideToken)
                    setRoute(AppRoute.Unlock)
                }
            } finally {
                bytes?.fill(0)
                credential.clear()
                hold.release()
                if (heldActivity) endHostActivity()
                close(cancelled)
            }
        }
    }

    fun createSecondIdentity() {
        setRoute(AppRoute.CreateVault)
    }

    fun verifyEverything() = guarded {
        tracked("verification") { token ->
            val operation = withContext(Dispatchers.Default) { repository.beginIntegrityScan(null) }
            try {
                val result = drainProgress(operation, token)
                val corrupt = result.status == ChurStatus.OBJECT_CORRUPT.value
                if (result.status == 0 || corrupt) {
                    val quarantined = quarantinedCount()
                    val unverifiable = unverifiableCount()
                    say(
                        verificationSummary(result.processed, corrupt, quarantined, unverifiable),
                        security = corrupt || quarantined > 0 || unverifiable > 0,
                    )
                } else {
                    val status = ChurStatus.fromValue(result.status)
                    say(userCopy(status), security = status in SECURITY_STATUSES)
                }
            } finally {
                closeOperation(operation)
                if (repository.state.value is VaultState.Unlocked) reload()
            }
        }
    }

    suspend fun updatePublicNotes(selected: List<Note>, pinned: Boolean?) {
        for (note in selected) {
            if (pinned == null) trashPublicNote(note)
            else publicNoteWrites.withLock {
                val latest = notes.all().firstOrNull { it.id == note.id } ?: return@withLock
                persistPublicNote(latest.copy(pinned = pinned))
            }
        }
    }

    fun putNote(note: Note) = guarded {
        publicNoteWrites.withLock {
            try {
                persistPublicNote(note)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                _publicNoteWriteFailureId.value = note.id
                throw failure
            }
        }
    }

    private suspend fun persistPublicNote(note: Note, allowBlank: Boolean = false) {
        check(note.id !in retiredPublicNoteIds) { "note is no longer editable; reopen it" }
        val all = notes.all()
        val stored = all.firstOrNull { it.id == note.id }
        if (!allowBlank && stored == null && note.title.isBlank() && note.body.isBlank()) return
        val current = note.copy(attachments = stored?.attachments.orEmpty(), folder = stored?.folder, tags = stored?.tags.orEmpty(),
            revision = stored?.revision ?: note.revision)
        if (stored != null && stored.copy(updatedMs = current.updatedMs) == current) {
            _notes.value = all
            if (_publicNoteWriteFailureId.value == current.id) _publicNoteWriteFailureId.value = null
            return
        }
        val first = !notes.disclosureAcknowledged()
        notes.put(current.copy(updatedMs = clock()))
        _notes.value = notes.all()
        if (_publicNoteWriteFailureId.value == current.id) _publicNoteWriteFailureId.value = null
        if (first) _disclosureDue.value = true
    }

    suspend fun addPublicNoteAttachment(note: Note, name: String, data: ByteArray): NoteAttachment =
        withContext(Dispatchers.Default) {
            publicNoteWrites.withLock {
                persistPublicNote(note, allowBlank = true)
                val added = notes.addAttachment(note.id, name, data)
                _notes.value = notes.all()
                added
            }
        }

    suspend fun readPublicNoteAttachment(noteId: String, attachmentId: String): ByteArray =
        withContext(Dispatchers.Default) { notes.readAttachment(noteId, attachmentId) }

    suspend fun removePublicNoteAttachment(noteId: String, attachmentId: String) = withContext(Dispatchers.Default) {
        publicNoteWrites.withLock {
            notes.removeAttachment(noteId, attachmentId)
            _notes.value = notes.all()
        }
    }

    suspend fun exportPublicNotePackage(note: Note): ByteArray = withContext(Dispatchers.Default) {
        publicNoteWrites.withLock {
            persistPublicNote(note, allowBlank = true)
            notes.exportPackage(note.id)
        }
    }

    suspend fun importPublicNotePackage(data: ByteArray, noteId: String): Note = withContext(Dispatchers.Default) {
        publicNoteWrites.withLock {
            val first = !notes.disclosureAcknowledged()
            val imported = notes.importPackage(data, noteId, clock())
            _notes.value = notes.all()
            if (first) _disclosureDue.value = true
            imported
        }
    }

    suspend fun publicNoteHistory(id: String): List<dev.po4yka.chur.notes.NoteRevision> =
        withContext(Dispatchers.Default) { publicNoteWrites.withLock { notes.history(id) } }
    suspend fun organizePublicNote(id: String, folder: String?, tags: List<String>) = withContext(Dispatchers.Default) {
        publicNoteWrites.withLock { withContext(NonCancellable) {
            notes.updateOrganization(id, folder, tags)
            _notes.value = notes.all()
        } }
    }
    suspend fun restorePublicNoteRevision(id: String, revision: String): Note = withContext(Dispatchers.Default) {
        publicNoteWrites.withLock { withContext(NonCancellable) {
            val restored = notes.restoreRevision(id, revision)
            _notes.value = notes.all()
            restored
        } }
    }
    fun refreshPublicTrash() = guarded {
        publicNoteWrites.withLock { _trashedNotes.value = notes.trash() }
    }
    suspend fun restorePublicNote(id: String) = withContext(Dispatchers.Default) {
        publicNoteWrites.withLock { withContext(NonCancellable) {
            notes.restore(id, clock())
            retiredPublicNoteIds.remove(id)
            _notes.value = notes.all(); _trashedNotes.value = notes.trash()
        } }
    }
    suspend fun purgePublicNote(id: String) = withContext(Dispatchers.Default) {
        publicNoteWrites.withLock { withContext(NonCancellable) {
            notes.purge(id)
            retiredPublicNoteIds.add(id)
            _trashedNotes.value = notes.trash()
        } }
    }

    suspend fun trashPublicNote(note: Note) = withContext(Dispatchers.Default) {
        publicNoteWrites.withLock { withContext(NonCancellable) {
            persistPublicNote(note, allowBlank = true)
            notes.remove(note.id)
            retiredPublicNoteIds.add(note.id)
            _notes.value = notes.all(); _trashedNotes.value = notes.trash()
        } }
    }

    fun acknowledgeDisclosure() {
        val shell = _publicShell.value
        guarded {
            if (shell == PublicShell.NOTES) {
                notes.acknowledgeDisclosure()
                _disclosureDue.value = false
            }
            publicUtilities.acknowledgeDisclosure(shell)
            if (_publicShell.value == shell) _publicDisclosureRequired.value = false
        }
    }

    fun removeNote(id: String) = guarded {
        publicNoteWrites.withLock {
            notes.remove(id)
            retiredPublicNoteIds.add(id)
            _notes.value = notes.all()
            _trashedNotes.value = notes.trash()
            if (_publicNoteWriteFailureId.value == id) _publicNoteWriteFailureId.value = null
        }
    }

    fun reportImport(message: String?, expectedGeneration: Long? = null) = guarded(clearMessage = expectedGeneration == null) {
        if (expectedGeneration != null) {
            if ((repository.state.value as? VaultState.Unlocked)?.generation != expectedGeneration) return@guarded
            say(null)
        }
        say(message)
        reload()
    }

    fun report(message: String?) {
        post(message)
    }

    fun report(message: String, action: Pair<String, () -> Unit>) {
        post(message, action = action)
    }

    fun cancelActiveOperation() {
        val cancelDirectory = _activeOperation.value?.let { it.name == "album-export" && it.cancellable } == true
        if (_activeOperation.value?.name == "external-archive") clearExternalArchiveSecret()
        _activeOperation.update { current ->
            current?.takeIf { it.cancellable }?.copy(cancelling = true) ?: current
        }
        if (cancelDirectory) exports.cancelDirectoryOperations()
    }

    suspend fun importMedia(importer: MediaImporter, requestedObjectId: ByteArray? = null, open: () -> PickedMedia?): MediaImporter.Outcome? {
        val generation = (repository.state.value as? VaultState.Unlocked)?.generation ?: return null
        return tracked("import") { token ->
            _activeOperation.update { current ->
                current?.takeIf { it.id == token }?.copy(item = 1, items = 1) ?: current
            }
            importItem(importer, token, generation, requestedObjectId) { open() }
        }
    }

    fun importPicked(
        importer: MediaImporter,
        count: Int,
        albumId: ByteArray?,
        expectedGeneration: Long,
        open: suspend (index: Int) -> PickedMedia?,
        onFinished: (List<MediaImporter.Outcome>) -> Unit = {},
    ) = guarded(clearMessage = false, context = sessionSync) {
        onFinished(importAll(importer, count, albumId, expectedGeneration) { index, _ -> open(index) })
    }

    suspend fun importAll(
        importer: MediaImporter,
        count: Int,
        albumId: ByteArray?,
        expectedGeneration: Long? = null,
        open: suspend (index: Int, prepare: (processed: Long, total: Long) -> Boolean) -> PickedMedia?,
    ): List<MediaImporter.Outcome> {
        val generation = expectedGeneration ?: (repository.state.value as? VaultState.Unlocked)?.generation ?: return emptyList()
        if ((repository.state.value as? VaultState.Unlocked)?.generation != generation) return emptyList()
        val outcomes = mutableListOf<MediaImporter.Outcome>()
        tracked("import") { token ->
            val prepare = { processed: Long, total: Long ->
                _activeOperation.update { current ->
                    current?.takeIf { it.id == token }?.copy(processed = processed, total = total) ?: current
                }
                !cancellationRequested(token) && (repository.state.value as? VaultState.Unlocked)?.generation == generation
            }
            for (index in 0 until count) {
                if (cancellationRequested(token) || (repository.state.value as? VaultState.Unlocked)?.generation != generation) break
                _activeOperation.update { current ->
                    current?.takeIf { it.id == token }?.copy(
                        processed = 0,
                        total = 0,
                        stage = 1,
                        cancellable = true,
                        item = index + 1,
                        items = count,
                    ) ?: current
                }
                val outcome = importItem(importer, token, generation) { open(index, prepare) }
                outcomes += outcome
                if (outcome is MediaImporter.Outcome.Refused && outcome.status in PICK_STOPPING_STATUSES) break
                if (outcome is MediaImporter.Outcome.Imported &&
                    outcome.previewWarning == MediaImporter.PreviewWarning.DECODER_CLEANUP_FAILED) break
            }
        } ?: return outcomes
        if (outcomes.isEmpty() || (repository.state.value as? VaultState.Unlocked)?.generation != generation) return outcomes
        val summary = importSummary(outcomes, count, intoAlbum = albumId != null)
        val imported = outcomes.filterIsInstance<MediaImporter.Outcome.Imported>().map { it.objectId }
        if (albumId != null && imported.isNotEmpty()) {
            placeObjectsInAlbum(albumId, imported, expectedGeneration = generation) { report(summary) }
        } else {
            reportImport(summary, expectedGeneration = generation)
        }
        return outcomes
    }

    suspend fun shutdown() = withContext(NonCancellable) {
        clearLauncherAction()
        scope.coroutineContext.job.cancelAndJoin()
        withContext(Dispatchers.Default) { repository.shutdown() }
    }

    private suspend fun <T> tracked(name: String, body: suspend (Long) -> T): T? {
        if (_activeOperation.value != null) {
            say(utilityText("Finish the current operation first.", "Сначала завершите текущую операцию."))
            return null
        }
        val token = ++operationToken
        _activeOperation.value = ActiveOperation(token, name)
        try {
            val result = body(token)
            return result.takeIf { _activeOperation.value?.id == token }
        } finally {
            _activeOperation.update { current -> current?.takeUnless { it.id == token } }
        }
    }

    private suspend fun importItem(
        importer: MediaImporter,
        token: Long,
        generation: Long,
        requestedObjectId: ByteArray? = null,
        open: suspend () -> PickedMedia?,
    ): MediaImporter.Outcome {
        val guideToken = guide.session.value?.token
        return try {
            withContext(Dispatchers.Default) {
                importer.import(
                    repository = repository,
                    source = open(),
                    expectedGeneration = generation,
                    requestedObjectId = requestedObjectId,
                    onProgress = { updateOperation(token, it, keepCancellableOnSuccess = true) },
                    cancelRequested = { cancellationRequested(token) },
                )
            }.also { outcome ->
                if (outcome is MediaImporter.Outcome.Imported && (repository.state.value as? VaultState.Unlocked)?.generation == generation)
                    guide.event(dev.po4yka.chur.app.onboarding.GuideStep.IMPORT, guideToken)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: ChurFailure) {
            MediaImporter.Outcome.Refused(failure.status)
        } catch (_: dev.po4yka.chur.imports.LivePhotoBundleException) {
            MediaImporter.Outcome.Refused(ChurStatus.OBJECT_CORRUPT)
        } catch (_: Exception) {
            MediaImporter.Outcome.Refused(ChurStatus.INTERNAL_FAILURE)
        }
    }

    private fun cancellationRequested(token: Long): Boolean =
        _activeOperation.value?.let { it.id != token || it.cancelling } ?: true

    private fun updateOperation(
        token: Long,
        progress: OperationProgress,
        keepCancellableOnSuccess: Boolean = false,
    ) {
        _activeOperation.update { current ->
            current?.takeIf { it.id == token }?.copy(
                processed = progress.processed,
                total = progress.total,
                stage = progress.stage,
                cancellable = !progress.terminal || (keepCancellableOnSuccess && progress.status == 0),
            ) ?: current
        }
    }

    private fun startReencryption(epoch: Long) {
        reencryption?.cancel()
        reencryption = scope.launch {
            try {
                val counts = withContext(Dispatchers.Default) { repository.reencryptionCounts() }
                if (counts.pending > 0) {
                    val operation = withContext(Dispatchers.Default) { repository.beginReencryption() }
                    try {
                        while (epoch == lockEpoch) {
                            val progress = withContext(Dispatchers.Default) {
                                repository.poll(operation, noteActivity = false)
                            }
                            if (progress.terminal) break
                            delay(REENCRYPTION_POLL_MS)
                        }
                    } finally {
                        closeOperation(operation)
                    }
                }
                if (epoch != lockEpoch) return@launch
                val after = withContext(Dispatchers.Default) { repository.reencryptionCounts() }
                _reencryptionNotice.value = if (after.failed > 0) reencryptionFailedCopy else null
            } catch (_: ChurFailure) {
            }
        }
    }

    private suspend fun closeOperation(operation: OperationHandle) {
        withContext(NonCancellable + Dispatchers.Default) {
            try {
                repository.cancel(operation)
            } finally {
                repository.closeOperation(operation)
            }
        }
    }

    private suspend fun quarantinedCount(): Long = withContext(Dispatchers.Default) {
        repository.page(ObjectQuery(QueryScope.QUARANTINE, limit = 1)).totalCount
    }

    private suspend fun unverifiableCount(): Long {
        var query = ObjectQuery(sort = QuerySort.IMPORT_DESC, limit = 500)
        var count = 0L
        while (true) {
            val page = withContext(Dispatchers.Default) { repository.page(query) }
            count += page.objects.count { projection ->
                when (PresentedState.of(projection)) {
                    PresentedState.INCOMPLETE, PresentedState.UNSUPPORTED -> true
                    else -> false
                }
            }
            query = query.copy(cursor = page.nextCursor ?: return count)
        }
    }

    private fun verificationSummary(checked: Long, corrupt: Boolean, quarantined: Long, unverifiable: Long): String {
        val problems = buildList {
            if (corrupt) add(utilityText("at least 1 corrupt and no longer shown in the library", "как минимум один повреждённый объект скрыт из библиотеки"))
            if (quarantined > 0) add(utilityText("$quarantined quarantined (see Browse > Quarantine)", "на карантине: $quarantined (см. «Обзор» → «Карантин»)"))
            if (unverifiable > 0) add(utilityText("$unverifiable incomplete or in an unsupported format (marked in the library)", "неполных или неподдерживаемых объектов: $unverifiable (отмечены в библиотеке)"))
        }
        val checkedLine = utilityText("Checked $checked ${if (checked == 1L) "item" else "items"}.", "Проверено объектов: $checked.")
        return if (problems.isEmpty()) {
            utilityText("$checkedLine No problems found.", "$checkedLine Проблем не найдено.")
        } else {
            utilityText("$checkedLine Some items could not be verified: ${problems.joinToString("; ")}.", "$checkedLine Не удалось проверить часть объектов: ${problems.joinToString("; ")}.")
        }
    }

    private suspend fun drainProgress(operation: OperationHandle, token: Long, keepVaultAlive: Boolean = true): OperationProgress {
        var signalled = false
        while (true) {
            if (!signalled && cancellationRequested(token)) {
                withContext(Dispatchers.Default) { repository.cancel(operation) }
                signalled = true
            }
            val progress =
                withContext(Dispatchers.Default) { repository.poll(operation, noteActivity = keepVaultAlive) }
            updateOperation(token, progress, keepCancellableOnSuccess = _activeOperation.value?.name == "album-export")
            if (progress.terminal) return progress
            delay(POLL_INTERVAL_MS)
        }
    }

    private suspend fun drain(operation: OperationHandle, token: Long): Int = drainProgress(operation, token).status

    private suspend fun reload(expectedGeneration: Long? = null) {
        val session = privateSession() ?: return
        val generation = session.generation
        if (expectedGeneration == null || expectedGeneration == generation) {
            library.refresh(valid = session::isCurrent)
        }
    }

    private suspend fun refreshAlbums(expectedGeneration: Long? = null) {
        val session = privateSession() ?: return
        if (expectedGeneration != null && expectedGeneration != session.generation) return
        val result = withContext(Dispatchers.Default) { repository.albums() }
        if (session.isCurrent()) _albums.value = result
    }

    private suspend fun endOpenSession(): Long {
        val previousEpoch = lockEpoch
        if (repository.state.value is VaultState.Unlocked) guide.conceal()
        if (!awaitLockCleanup(previousEpoch) || repository.state.value !is VaultState.Unlocked) return previousEpoch
        lifecycle.replaceSession()
        val epoch = lockEpoch
        clearPrivateProjections()
        closeTrackedSession(LockReason.USER)
        return epoch
    }

    private fun clearPrivateProjections() {
        clearArchiveCredentials()
        clearLauncherAction()
        launcherNavigationBusy = false
        guideNavigationBusy = false
        _guideObscured.value = hostBackground
        contentIndexer.reset()
        _activeOperation.value = null
        library.reset()
        thumbnails.invalidate()
        _albums.value = emptyList()
        _tags.value = emptyList()
        _slots.value = emptyList()
        _devicePairing.value = dev.po4yka.chur.app.vault.DevicePairingUiState()
        _pairingApproval.value?.fill(0)
        _pairingApproval.value = null
        _recoveryPhrase.value = null
        endSessionSync()
        hostActivities = 0
        prompts = 0
        promptEpoch += 1
    }

    private fun endSessionSync() {
        stopPeerSync()
        sync?.endSession()
        sessionSync.cancelChildren()
    }

    private suspend fun completeUnlock(target: AppRoute, epoch: Long) {
        if (epoch != lockEpoch || _route.value != target) {
            clearPrivateProjections()
            closeTrackedSession(LockReason.BACKGROUND)
            return
        }
        if ((target == AppRoute.AppUnlock || target == AppRoute.AppRecover) && pendingLauncherAction == null) {
            closeTrackedSession(LockReason.USER)
            if (epoch != lockEpoch || _route.value != target) return
            setRoute(AppRoute.PublicShell)
            privacy.setEnabled(needsPrivacyCover(repository.state.value, _route.value, _recoveryPhrase.value != null))
        } else {
            val checkedDigest = trialDigest.takeIf { trialSubmitted }
            trialDigest = null
            trialSubmitted = false
            var setupNotice: String? = null
            if (checkedDigest != null) {
                setupNotice = try {
                    publicUtilities.configureDigest(checkedDigest)
                    guide.verifiedEntry()
                    refreshPublicPresentation()
                    utilityText("Entry checked. Discreet mode is enabled.", "Вход проверен. Скрытый режим включён.")
                } catch (_: Exception) { utilityText("The entry was checked, but settings could not be saved. Try setup again.", "Вход проверен, но сохранить настройки не удалось. Повторите настройку.") }
            }
            enterVault(notice = setupNotice)
        }
    }

    private suspend fun enterVault(notice: String? = null) {
        val generation = (repository.state.value as? VaultState.Unlocked)?.generation ?: return
        val epoch = lockEpoch
        val initialQueryRevision = library.revision
        privacy.setEnabled(true)
        guide.event(dev.po4yka.chur.app.onboarding.GuideStep.RESTORE_UNLOCK)
        guide.event(dev.po4yka.chur.app.onboarding.GuideStep.CREATE)
        guide.event(dev.po4yka.chur.app.onboarding.GuideStep.RECOVERY)
        setRoute(AppRoute.Vault)
        dispatchLauncherAction()
        post(notice)
        val initialPage = withContext(Dispatchers.Default + repository.sessionContext()) { repository.page(ObjectQuery()) }
        if (epoch != lockEpoch || (repository.state.value as? VaultState.Unlocked)?.generation != generation) return
        if (library.revision == initialQueryRevision) library.replace(initialPage)
        startReencryption(epoch)
        sync?.let { engine ->
            guarded(clearMessage = false, context = sessionSync) {
                withContext(Dispatchers.Default) { engine.refresh() }
            }
        }
    }

    private fun guarded(
        clearMessage: Boolean = true,
        copy: (ChurStatus) -> String = ::userCopy,
        context: CoroutineContext = EmptyCoroutineContext,
        body: suspend () -> Unit,
    ) {
        val session = SessionVisit(lockEpoch, (repository.state.value as? VaultState.Unlocked)?.generation)
        scope.launch(context + RouteVisit(routeVisit) + session + repository.sessionContext()) {
            try {
                if (clearMessage) say(null)
                body()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (failure: ChurFailure) {
                say(copy(failure.status), security = failure.status in SECURITY_STATUSES)
            } catch (_: Exception) {
                say(userCopy(ChurStatus.INTERNAL_FAILURE))
            }
        }
    }

    private fun attempt(copy: (ChurStatus) -> String = ::userCopy, body: suspend () -> Unit) {
        val token = lifecycle.begin(SessionCoordinator.Entry.UNLOCK) ?: return
        val epoch = lockEpoch
        guarded(copy = copy) {
            try {
                if (!lifecycle.current(token) || !awaitLockCleanup(epoch)) return@guarded
                body()
            } finally {
                lifecycle.finish(token)
            }
        }
    }

    private fun setRoute(next: AppRoute) {
        if (next == AppRoute.RestoreBackup) guide.chooseRestore()
        if (next == AppRoute.CreateVault && _route.value == AppRoute.RestoreBackup) guide.returnToCreation()
        if (next != _route.value && (next == AppRoute.PublicShell || next == AppRoute.PublicSettings) &&
            guide.session.value?.publicOnly == false && guide.session.value?.step !in listOf(
                dev.po4yka.chur.app.onboarding.GuideStep.CHOOSE, dev.po4yka.chur.app.onboarding.GuideStep.PRIVACY)) guide.conceal()
        if (next !in setOf(AppRoute.Vault, AppRoute.Unlock, AppRoute.AppUnlock, AppRoute.Recover, AppRoute.AppRecover)) clearLauncherAction()
        if (_route.value == AppRoute.EncryptFiles && next != AppRoute.EncryptFiles) clearExternalArchiveSecret()
        routeVisit += 1
        _notice.value = null
        _formError.value = null
        _route.value = next
        if (next == AppRoute.PublicShell && _publicShell.value == PublicShell.PET) guide.showPendingPetLesson()
    }

    private fun post(
        text: String?,
        visit: Long = routeVisit,
        security: Boolean = false,
        action: Pair<String, () -> Unit>? = null,
        pointsToSettings: Boolean = false,
    ) {
        if (visit != routeVisit) return
        if (_route.value in FORM_ROUTES) {
            _formError.value = text
        } else if (text != null) {
            _notice.value = Notice(++noticeCount, text, security, action, pointsToSettings)
        } else {
            _notice.update { current -> current?.takeIf { it.security } }
        }
    }

    private suspend fun say(
        text: String?,
        security: Boolean = false,
        action: Pair<String, () -> Unit>? = null,
        pointsToSettings: Boolean = false,
    ) {
        post(text, currentCoroutineContext()[RouteVisit]?.number ?: routeVisit, security, action, pointsToSettings)
    }

    private inner class PrivateSession(val epoch: Long, val generation: Long) {
        fun isCurrent(): Boolean = !launcherLocking && epoch == lockEpoch &&
            (repository.state.value as? VaultState.Unlocked)?.generation == generation
    }

    private suspend fun privateSession(): PrivateSession? {
        val generation = (repository.state.value as? VaultState.Unlocked)?.generation ?: return null
        val action = currentCoroutineContext()[SessionVisit]
        if (action != null && (action.epoch != lockEpoch ||
                (action.generation != null && action.generation != generation))) return null
        return PrivateSession(lockEpoch, generation).takeIf { it.isCurrent() }
    }

    private suspend fun <T> publishPrivate(target: MutableStateFlow<T>, read: suspend () -> T) {
        val session = privateSession() ?: return
        val result = withContext(Dispatchers.Default) { read() }
        if (session.isCurrent()) target.value = result
    }

    private class SessionVisit(val epoch: Long, val generation: Long?) : AbstractCoroutineContextElement(SessionVisit) {
        companion object Key : CoroutineContext.Key<SessionVisit>
    }

    private class RouteVisit(val number: Long) : AbstractCoroutineContextElement(RouteVisit) {
        companion object Key : CoroutineContext.Key<RouteVisit>
    }

    private companion object {
        val phraseSaved: String get() = utilityText("Recovery phrase saved.", "Фраза восстановления сохранена.")

        val newPasswordRule: String get() = utilityText("Use at least 12 characters, or a PIN of at least 12 digits.", "Введите пароль длиной не менее 12 символов или ПИН-код длиной не менее 12 цифр.")

        val FORM_ROUTES: Set<AppRoute> = setOf(
            AppRoute.CreateVault,
            AppRoute.RestoreBackup,
            AppRoute.Unlock,
            AppRoute.AppUnlock,
            AppRoute.Recover,
            AppRoute.AppRecover,
        )

        val SECURITY_STATUSES: Set<ChurStatus> = setOf(
            ChurStatus.SYNC_CHAIN_FORK,
            ChurStatus.SYNC_HEAD_ROLLBACK,
            ChurStatus.VAULT_CORRUPT,
            ChurStatus.CATALOG_CORRUPT,
            ChurStatus.OBJECT_CORRUPT,
        )

        val PICK_STOPPING_STATUSES: Set<ChurStatus> = setOf(
            ChurStatus.PROTECTED_DATA_UNAVAILABLE,
            ChurStatus.VAULT_CORRUPT,
            ChurStatus.CATALOG_CORRUPT,
            ChurStatus.STORAGE_UNAVAILABLE,
        )

        const val POLL_INTERVAL_MS = 50L

        const val REENCRYPTION_POLL_MS = 500L

        val reencryptionFailedCopy: String get() = utilityText("Some items could not be protected with new keys. A former member may still open copies they already have.", "Не удалось защитить некоторые объекты новыми ключами. Бывший участник по-прежнему может открыть сохранённые у него копии.")

        fun items(count: Int): String = if (count == 1) "1 item" else "$count items"

        fun importSummary(outcomes: List<MediaImporter.Outcome>, requested: Int, intoAlbum: Boolean): String {
            val single = outcomes.singleOrNull()
            if (requested == 1 && single != null) return when (single) {
                is MediaImporter.Outcome.Imported -> when {
                    single.storedAsFile -> utilityText("Saved original as a file; a media preview is unavailable on this device.", "Оригинал сохранён как файл. На этом устройстве нельзя создать предпросмотр.")
                    single.previewWarning == MediaImporter.PreviewWarning.DECODING_FAILED && intoAlbum ->
                        utilityText("Imported original into album; some previews could not be decoded.", "Оригинал добавлен в альбом. Не удалось декодировать некоторые миниатюры.")
                    single.previewWarning == MediaImporter.PreviewWarning.DECODING_FAILED ->
                        utilityText("Imported original; some previews could not be decoded.", "Оригинал импортирован. Не удалось декодировать некоторые миниатюры.")
                    single.previewWarning == MediaImporter.PreviewWarning.DECODER_CLEANUP_FAILED && intoAlbum ->
                        utilityText("Imported original into album; preview processing could not stop safely. Restart Chur before importing more media.", "Оригинал добавлен в альбом. Не удалось безопасно завершить обработку миниатюр. Перед следующим импортом перезапустите Чур.")
                    single.previewWarning == MediaImporter.PreviewWarning.DECODER_CLEANUP_FAILED ->
                        utilityText("Imported original; preview processing could not stop safely. Restart Chur before importing more media.", "Оригинал импортирован. Не удалось безопасно завершить обработку миниатюр. Перед следующим импортом перезапустите Чур.")
                    single.previewWarning == MediaImporter.PreviewWarning.STORAGE_FAILED && intoAlbum ->
                        utilityText("Imported original into album; some previews could not be saved.", "Оригинал добавлен в альбом. Не удалось сохранить некоторые миниатюры.")
                    single.previewWarning == MediaImporter.PreviewWarning.STORAGE_FAILED ->
                        utilityText("Imported original; some previews could not be saved.", "Оригинал импортирован. Не удалось сохранить некоторые миниатюры.")
                    single.previewWarning == MediaImporter.PreviewWarning.TIMED_OUT && intoAlbum ->
                        utilityText("Imported original into album; preview generation timed out.", "Оригинал добавлен в альбом. Время создания миниатюр истекло.")
                    single.previewWarning == MediaImporter.PreviewWarning.TIMED_OUT ->
                        utilityText("Imported original; preview generation timed out.", "Оригинал импортирован. Время создания миниатюр истекло.")
                    single.previewsSkipped && intoAlbum -> utilityText("Imported original into album; remaining previews cancelled.", "Оригинал добавлен в альбом. Создание оставшихся миниатюр отменено.")
                    single.previewsSkipped -> utilityText("Imported original; remaining previews cancelled.", "Оригинал импортирован. Создание оставшихся миниатюр отменено.")
                    intoAlbum -> utilityText("Imported into album.", "Добавлено в альбом.")
                    else -> utilityText("Imported into vault.", "Сохранено в хранилище.")
                }
                is MediaImporter.Outcome.TooLarge -> single.reason
                MediaImporter.Outcome.Unreadable -> utilityText("That file could not be opened.", "Не удалось открыть файл.")
                is MediaImporter.Outcome.Refused -> userCopy(single.status)
            }
            val imported = outcomes.filterIsInstance<MediaImporter.Outcome.Imported>()
            val unreadable = outcomes.count { it == MediaImporter.Outcome.Unreadable }
            val tooLarge = outcomes.count { it is MediaImporter.Outcome.TooLarge }
            val refused = outcomes.filterIsInstance<MediaImporter.Outcome.Refused>()
            val failed = refused.filter { it.status != ChurStatus.CANCELLED }
            val decoderStopped = imported.any { it.previewWarning == MediaImporter.PreviewWarning.DECODER_CLEANUP_FAILED }
            val stopped = decoderStopped || failed.lastOrNull()?.status in PICK_STOPPING_STATUSES
            val unopened = requested - outcomes.size
            val skipped = if (stopped) unopened else 0
            val cancelled = refused.size - failed.size + unopened - skipped
            val counts = listOfNotNull(
                utilityText("${imported.size} imported", "импортировано: ${imported.size}"),
                utilityText("$unreadable could not be opened", "не удалось открыть: $unreadable").takeIf { unreadable > 0 },
                utilityText("$tooLarge too large to import", "превышают допустимый размер: $tooLarge").takeIf { tooLarge > 0 },
                utilityText("${failed.size} could not be imported", "не удалось импортировать: ${failed.size}").takeIf { failed.isNotEmpty() },
                utilityText("$cancelled cancelled", "отменено: $cancelled").takeIf { cancelled > 0 },
                utilityText("$skipped skipped", "пропущено: $skipped").takeIf { skipped > 0 },
            ).joinToString(", ")
            val previews = listOfNotNull(
                utilityText("some originals were saved as files without media previews", "некоторые оригиналы сохранены как файлы без миниатюр").takeIf { imported.any { it.storedAsFile } },
                utilityText("some previews could not be decoded", "не удалось декодировать некоторые миниатюры").takeIf { imported.any {
                    it.previewWarning == MediaImporter.PreviewWarning.DECODING_FAILED && !it.storedAsFile
                } },
                utilityText("some previews could not be saved", "не удалось сохранить некоторые миниатюры").takeIf { imported.any { it.previewWarning == MediaImporter.PreviewWarning.STORAGE_FAILED } },
                utilityText("preview generation timed out", "время создания миниатюр истекло").takeIf { imported.any { it.previewWarning == MediaImporter.PreviewWarning.TIMED_OUT } },
                utilityText("remaining previews cancelled", "создание оставшихся миниатюр отменено").takeIf { imported.any { it.previewsSkipped } },
            ).joinToString("; ").let { if (it.isEmpty()) "" else "; $it" }
            val reason = failed.firstOrNull { it.status in SECURITY_STATUSES }
                ?: if (stopped) failed.lastOrNull() else failed.firstOrNull()
            val decoderWarning = if (decoderStopped)
                utilityText(" Preview processing could not stop safely. Restart Chur before importing more media.", " Не удалось безопасно завершить обработку миниатюр. Перед следующим импортом перезапустите Чур.") else ""
            return "$counts$previews." + reason?.let { " " + userCopy(it.status) }.orEmpty() + decoderWarning
        }

        const val IDLE_TICK_MS = 1_000L
    }
}

interface ExportSink {
    fun archiveCapacity(target: ExportTarget): Long = 4L * 1024 * 1024 * 1024

    fun cancelPending(): Boolean

    fun cancelDirectoryOperations() = Unit

    interface Destination {
        val descriptor: Int

        fun publishChecked(): Boolean

        fun discard()

        fun close()
    }

    fun openDirectory(uri: String): ExportDirectory? = null

    fun create(displayName: String, contentType: String): Destination?

    fun create(
        displayName: String,
        contentType: String,
        target: ExportTarget,
        uri: String?,
    ): Destination?

    fun createArchive(
        displayName: String,
        contentType: String,
        target: ExportTarget,
        uri: String?,
        capacity: Long = archiveCapacity(target),
    ): Destination? = create(displayName, contentType, target, uri, capacity)

    fun create(
        displayName: String,
        contentType: String,
        target: ExportTarget,
        uri: String?,
        plaintextSize: Long,
    ): Destination? = create(displayName, contentType, target, uri)
}

enum class ExportTarget { DEFAULT, FILES, MEDIA_LIBRARY, SHARE }

data class Notice(
    val id: Long,
    val text: String,
    val security: Boolean = false,
    val action: Pair<String, () -> Unit>? = null,
    val pointsToSettings: Boolean = false,
) {
    private var securityHapticDelivered = false

    internal fun consumeSecurityHaptic(): Boolean {
        if (!security || securityHapticDelivered) return false
        securityHapticDelivered = true
        return true
    }
}

internal fun moreSevere(current: ChurFailure?, next: ChurFailure): ChurFailure {
    if (current == null) return next
    fun rank(failure: ChurFailure): Int = when (failure.status) {
        ChurStatus.PLATFORM_KEY_INVALIDATED -> 3
        ChurStatus.PLATFORM_KEY_UNAVAILABLE -> 2
        ChurStatus.AUTHENTICATION_FAILED -> 0
        else -> 1
    }
    return if (rank(next) > rank(current)) next else current
}

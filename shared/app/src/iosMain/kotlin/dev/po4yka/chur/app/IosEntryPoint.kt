@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlin.experimental.ExperimentalNativeApi::class)

package dev.po4yka.chur.app

import androidx.compose.runtime.CompositionLocalProvider
import dev.po4yka.chur.app.vault.IosPrivateModalHost
import dev.po4yka.chur.app.vault.LocalPrivateModalPresenter
import dev.po4yka.chur.app.vault.IosVaultChrome
import dev.po4yka.chur.app.vault.LocalIosVaultChrome
import dev.po4yka.chur.app.vault.IosVaultScenes
import dev.po4yka.chur.app.vault.LocalIosVaultScenes
import dev.po4yka.chur.app.vault.AdaptiveRegion
import dev.po4yka.chur.app.vault.adaptiveContentRegion
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRectMake
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.uikit.OnFocusBehavior
import androidx.compose.ui.window.ComposeUIViewController
import dev.po4yka.chur.ffi.ChurVault
import dev.po4yka.chur.notes.FileNoteStore
import dev.po4yka.chur.notes.NoteStore
import dev.po4yka.chur.sync.PeerSyncCoordinator
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSDate
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.Foundation.NSUserDefaults
import platform.Foundation.timeIntervalSince1970
import platform.UIKit.UIStatusBarAnimation
import platform.UIKit.UIStatusBarStyle
import platform.UIKit.UIStatusBarStyleDefault
import platform.UIKit.UIStatusBarStyleLightContent
import platform.UIKit.UIView
import platform.UIKit.UIViewAutoresizingFlexibleHeight
import platform.UIKit.UIViewAutoresizingFlexibleWidth
import platform.UIKit.UIViewController
import platform.UIKit.addChildViewController
import platform.UIKit.didMoveToParentViewController
import kotlin.native.ref.WeakReference

fun ChurViewController(controller: ChurController, gate: GateResult, privacy: IosPrivacyCover): UIViewController {
    val chrome = IosVaultChrome()
    val modals = IosPrivateModalHost(controller, chrome)
    val scenes = IosVaultScenes(controller, gate, chrome, modals)
    val modalReference = WeakReference(modals)
    chrome.onClearPrivateModals = { modalReference.get()?.clear() }
    val compose = ComposeUIViewController(configure = { onFocusBehavior = OnFocusBehavior.DoNothing }) {
        val route by controller.route.collectAsState()
        val state by controller.vaultState.collectAsState()
        CompositionLocalProvider(LocalIosVaultChrome provides chrome, LocalIosVaultScenes provides scenes,
            LocalPrivateModalPresenter provides modals) {
            ChurApp(gate = gate, route = route) {
                IosRoutes(controller = controller, route = route, vaultState = state)
            }
        }
    }
    val root = ChurRootViewController(compose, chrome)
    modals.attach(root)
    val rootReference = WeakReference(root)
    chrome.onGuideLayout = { rootReference.get()?.view?.setNeedsLayout() }
    val controllerReference = WeakReference(controller)
    val chromeReference = WeakReference(chrome)
    val scenesReference = WeakReference(scenes)
    scenes.viewerChrome = { rootReference.get()?.viewerChrome = it }
    privacy.onStateChange = { enabled ->
        if (enabled && controllerReference.get()?.route?.value != AppRoute.Vault) {
            chromeReference.get()?.clear()
            scenesReference.get()?.clear()
            rootReference.get()?.viewerChrome = null
        }
    }
    return root
}

internal class ChurRootViewController(
    private val content: UIViewController,
    private val vaultChrome: IosVaultChrome,
) : UIViewController(nibName = null, bundle = null) {
    private var occlusions: List<AdaptiveRegion> = emptyList()
    private var divisions: List<AdaptiveRegion> = emptyList()
    private var statusBarInSplit = false

    internal fun updateRegions(occlusions: List<AdaptiveRegion>, divisions: List<AdaptiveRegion>) {
        if (this.occlusions == occlusions && this.divisions == divisions) return
        this.occlusions = occlusions
        this.divisions = divisions
        view.setNeedsLayout()
    }

    var petScene: Boolean = false
        set(value) {
            field = value
            setNeedsStatusBarAppearanceUpdate()
        }

    var viewerChrome: Boolean? = null
        set(value) {
            if (field == value) return
            field = value
            UIView.animateWithDuration(0.15) { setNeedsStatusBarAppearanceUpdate() }
        }

    override fun viewDidLoad() {
        super.viewDidLoad()
        addChildViewController(content)
        content.view.setFrame(view.bounds)
        content.view.setAutoresizingMask(UIViewAutoresizingFlexibleWidth or UIViewAutoresizingFlexibleHeight)
        view.addSubview(content.view)
        content.didMoveToParentViewController(this)
        val tabs = vaultChrome.presentationController
        addChildViewController(tabs)
        tabs.view.setFrame(view.bounds)
        tabs.view.setAutoresizingMask(UIViewAutoresizingFlexibleWidth or UIViewAutoresizingFlexibleHeight)
        view.addSubview(tabs.view)
        tabs.didMoveToParentViewController(this)
    }

    override fun viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        val (width, height) = view.bounds.useContents { size.width to size.height }
        val region = adaptiveContentRegion(width, height, occlusions, divisions)
        content.view.setFrame(CGRectMake(region.x, region.y, region.width, region.height))
        val vaultHeight = (height - vaultChrome.guideBottomInset.coerceAtMost(height * .4)).coerceAtLeast(0.0)
        vaultChrome.presentationController.view.setFrame(CGRectMake(0.0, 0.0, width, vaultHeight))
        vaultChrome.updateGeometry(width, vaultHeight, occlusions, divisions)
        if (statusBarInSplit != vaultChrome.dualPane) {
            statusBarInSplit = vaultChrome.dualPane
            setNeedsStatusBarAppearanceUpdate()
        }
    }

    override fun preferredStatusBarStyle(): UIStatusBarStyle =
        if (petScene || (viewerChrome != null && !vaultChrome.dualPane)) UIStatusBarStyleLightContent else UIStatusBarStyleDefault

    override fun prefersStatusBarHidden(): Boolean = viewerChrome == false && !vaultChrome.dualPane

    override fun preferredStatusBarUpdateAnimation(): UIStatusBarAnimation =
        UIStatusBarAnimation.UIStatusBarAnimationFade
}

fun churUpdateLayout(controller: UIViewController, occlusions: List<AdaptiveRegion>, divisions: List<AdaptiveRegion>) {
    (controller as? ChurRootViewController)?.updateRegions(occlusions, divisions)
}

fun churNativeGate(releaseApplication: Boolean): GateResult {
    val handshake = ChurVault.handshake()
    return gate(
        NativeHandshake(
            abiVersionMajor = handshake.major.toUInt(),
            abiVersionMinor = handshake.minor.toUInt(),
            capabilities = handshake.capabilities.toULong(),
            objectFormatMin = handshake.objectFormatMin.toUInt(),
            objectFormatMax = handshake.objectFormatMax.toUInt(),
            keySlotFormatMin = handshake.keySlotFormatMin.toUInt(),
            keySlotFormatMax = handshake.keySlotFormatMax.toUInt(),
            buildFlavor = handshake.buildFlavor.toUInt(),
        ),
        releaseApplication = releaseApplication,
    )
}

fun churIsFreshInstall(): Boolean {
    val documents = NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, true).first() as String
    return runCatching {
        val existing = NSFileManager.defaultManager.contentsOfDirectoryAtPath(documents, null) ?: error("Cannot inspect existing files")
        existing.isEmpty() && listOf("publicShell", "autoLock", "lockWholeApp", "deviceSlotStrict").all {
            NSUserDefaults.standardUserDefaults.objectForKey(it) == null
        }
    }.getOrDefault(false)
}

fun churController(privacy: IosPrivacyCover, exports: ExportSink, freshInstall: Boolean): ChurController {
    val documents = NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, true).first() as String
    val guide = dev.po4yka.chur.app.onboarding.GuideCoordinator(
        dev.po4yka.chur.app.onboarding.platformGuideStore("$documents/guide-settings"), freshInstall)
    val obsolete = "$documents/chur-sync"
    if (NSFileManager.defaultManager.fileExistsAtPath(obsolete))
        check(NSFileManager.defaultManager.removeItemAtPath(obsolete, error = null)) { "obsolete network state could not be removed" }
    val clock = { (NSDate().timeIntervalSince1970 * 1000).toLong() }
    val sync = PeerSyncCoordinator(clock = clock)
    val controller = ChurController(
        storageRoot = churStorageRoot(),
        privacy = privacy,
        exports = exports,
        appleDeviceUnlock = IosAppleDeviceUnlock(),
        deviceSlotPolicy = DeviceSlotPolicySetting(
            reader = { NSUserDefaults.standardUserDefaults.boolForKey("deviceSlotStrict") },
            writer = { NSUserDefaults.standardUserDefaults.setBool(it, forKey = "deviceSlotStrict") },
        ),
        appLockSetting = AppLockSetting(
            reader = { NSUserDefaults.standardUserDefaults.boolForKey("lockWholeApp") },
            writer = { NSUserDefaults.standardUserDefaults.setBool(it, forKey = "lockWholeApp") },
        ),
        publicUtilities = dev.po4yka.chur.app.publicshell.publicUtilityStore("$documents/public/utilities", "$documents/utility-settings"),
        guide = guide,
        publicShellSetting = PublicShellSetting(
            reader = { NSUserDefaults.standardUserDefaults.stringForKey("publicShell") },
            writer = { NSUserDefaults.standardUserDefaults.setObject(it, forKey = "publicShell") },
        ),
        autoLockSetting = AutoLockSetting(
            reader = { NSUserDefaults.standardUserDefaults.stringForKey("autoLock") },
            writer = { NSUserDefaults.standardUserDefaults.setObject(it, forKey = "autoLock") },
        ),
        clock = clock,
        notes = churNoteStore(),
        sync = sync,
        contentExtractor = dev.po4yka.chur.app.vault.IosContentTextExtractor(),
        localNetworkAlert = true,
    )
    sync.bind(RepositorySyncBoundary(controller.vault))
    return controller
}

fun churStorageRoot(): String {
    val documents = NSSearchPathForDirectoriesInDomains(
        NSDocumentDirectory,
        NSUserDomainMask,
        true,
    ).first() as String
    return "$documents/chur"
}

fun churNoteStore(): NoteStore {
    val documents = NSSearchPathForDirectoriesInDomains(
        NSDocumentDirectory,
        NSUserDomainMask,
        true,
    ).first() as String
    return FileNoteStore("$documents/notes.json")
}

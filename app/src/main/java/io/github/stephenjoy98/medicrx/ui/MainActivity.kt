package io.github.stephenjoy98.medicrx.ui

import io.github.stephenjoy98.common.sharing.SharedSettings
import androidx.lifecycle.lifecycleScope
import io.github.stephenjoy98.medicrx.R
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.AnimatedVisibility
import io.github.stephenjoy98.common.theme.spatialSpring
import io.github.stephenjoy98.common.ui.dockInset
import io.github.stephenjoy98.common.ui.LocalDockInset
import io.github.stephenjoy98.common.ui.DockTab
import io.github.stephenjoy98.common.ui.AppDock
import io.github.stephenjoy98.common.ui.PredictiveBackPages
import io.github.stephenjoy98.common.changelog.WhatsNewSheet
import androidx.compose.animation.core.spring
import androidx.compose.ui.unit.IntOffset
import io.github.stephenjoy98.common.theme.effectsSpring
import io.github.stephenjoy98.common.theme.LocalExpressive
import io.github.stephenjoy98.common.haptics.*

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.stephenjoy98.medicrx.BuildConfig
import io.github.stephenjoy98.common.changelog.Changelog
import io.github.stephenjoy98.common.names.UsernameFormPage
import io.github.stephenjoy98.medicrx.cloud.Names
import io.github.stephenjoy98.medicrx.cloud.ShareWorker
import io.github.stephenjoy98.medicrx.cloud.SyncWorker
import io.github.stephenjoy98.medicrx.data.Prefs
import io.github.stephenjoy98.common.changelog.Release
import io.github.stephenjoy98.common.ui.DockButton
import io.github.stephenjoy98.medicrx.remind.Reminders
import io.github.stephenjoy98.medicrx.scan.ScanSession
import io.github.stephenjoy98.medicrx.update.UpdateWorker
import io.github.stephenjoy98.medicrx.update.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The pages above the list of medicines. */
sealed interface Page {
    data object Scan : Page
    /** The package in [Drafts.current]: a new one to check, or one being edited. */
    data object Form : Page
    /** Two ways to a picture for the package in [Drafts.current]. */
    data object Icon : Page
    data object FindPicture : Page
    /** Telling the shared list that package [id]'s product changed: first what changed, then the change itself. */
    data class Suggest(val id: String) : Page
    data object Change : Page
    /** The camera, for one barcode number. */
    data object OneCode : Page
    /** One package; [gone] also asks whether to delete it (from "It's gone" on a notification). */
    data class Package(val id: String, val gone: Boolean = false) : Page
    data object Stats : Page
    /** Everything that was used; of one medicine when opened from package [id]'s page. */
    data class History(val id: String? = null) : Page
    data object Settings : Page
    data object Account : Page
    /** The username there is, making or changing one, and what it's on. */
    data object Username : Page
    data object UsernameForm : Page
    data object SharedAs : Page
    data object Backup : Page
    data object Look : Page
    data object Reminders : Page
    data object Lookup : Page
    data object Localization : Page
    data object Permissions : Page
    data object Data : Page
    data object About : Page
    data object Changelog : Page
    data object Features : Page
    data object Updates : Page

    /** Its name in a saved page stack, and in what notifications open. */
    fun key(): String = when (this) {
        is Suggest -> "suggest:$id"
        is History -> if (id == null) "history" else "history:$id"
        is Package -> (if (gone) "gone:" else "package:") + id
        else -> PLAIN.entries.first { it.value == this }.key
    }

    companion object {
        private val PLAIN by lazy {
            mapOf(
                "scan" to Scan, "form" to Form, "icon" to Icon, "find-picture" to FindPicture, "change" to Change, "one-code" to OneCode, "stats" to Stats, "settings" to Settings, "account" to Account, "backup" to Backup, "username" to Username, "username-form" to UsernameForm, "shared-as" to SharedAs, "look" to Look, "reminders" to Reminders, "lookup" to Lookup, "localization" to Localization,
                "permissions" to Permissions, "data" to Data, "about" to About, "changelog" to Changelog, "features" to Features, "updates" to Updates,
            )
        }

        fun fromKey(key: String): Page? = when {
            key.startsWith("package:") -> Package(key.removePrefix("package:"))
            key.startsWith("gone:") -> Package(key.removePrefix("gone:"), gone = true)
            key == "history" -> History()
            key.startsWith("history:") -> History(key.removePrefix("history:"))
            key.startsWith("suggest:") -> Suggest(key.removePrefix("suggest:"))
            key in listOf("change", "one-code") && Changes.current.value == null -> null
            // Android may have ended the app since: the draft went with it.
            key in listOf("form", "icon", "find-picture") && Drafts.current.value == null -> null
            else -> PLAIN[key]
        }
    }
}

/** The app's only window: the page stack and the dock. */
class MainActivity : ComponentActivity() {
    private var stoppedAt = 0L
    private val requested = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handle(intent)
        setContent {
            MedicRxTheme {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                    App(requested.value) { requested.value = null }
                    AskDrive()
                    // The winter theme's snow falls in front of everything (app-common; off outside December to February).
                    io.github.stephenjoy98.common.winter.Snowfall()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        intent ?: return
        intent.getStringExtra(EXTRA_OPEN)?.let { requested.value = it }
        DebugScan.handle(this, intent)
    }

    override fun onResume() {
        super.onResume()
        Updater.inForeground = true
        // An update still "installing" when you come back means Android's confirmation was missed: offer it again.
        if (Updater.resumeMissedInstall()) UpdatePrompt.offeredThisSession = false
    }

    override fun onPause() {
        super.onPause()
        Updater.inForeground = false
    }

    override fun onStart() {
        super.onStart()
        // Back after a while away counts as opening the app again: a new version may be offered once more.
        if (stoppedAt > 0 && System.currentTimeMillis() - stoppedAt > NEW_SESSION_AFTER_MS) UpdatePrompt.offeredThisSession = false
        // A choice made meanwhile in another of my apps is taken over.
        lifecycleScope.launch { SharedSettings.pull(this@MainActivity) }
        UpdateWorker.runNow(this)
        Reminders.catchUp(this)
        SyncWorker.runNow(this)
        ShareWorker.runNow(this)
    }

    override fun onStop() {
        super.onStop()
        stoppedAt = System.currentTimeMillis()
        // An update downloaded while you were using the app installs once you leave it.
        if (Prefs.autoUpdate.value) {
            val app = applicationContext
            CoroutineScope(Dispatchers.IO).launch { Updater.installIfWaiting(app) }
        }
    }

    companion object {
        const val EXTRA_OPEN = "open"
        const val OPEN_UPDATES = "updates"
        private const val NEW_SESSION_AFTER_MS = 30 * 60_000L

        /** A tap target for notifications; each page gets its own request code so their intents stay distinct. */
        fun openIntent(context: Context, page: String?): PendingIntent {
            val intent = Intent(context, MainActivity::class.java)
                .setAction("open.${page ?: "app"}")
                .apply { if (page != null) putExtra(EXTRA_OPEN, page) }
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            return PendingIntent.getActivity(context, (page ?: "app").hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
    }
}

private val stackSaver = listSaver<SnapshotStateList<Page>, String>(
    save = { list -> list.map { it.key() } },
    restore = { keys -> mutableStateListOf<Page>().apply { addAll(keys.mapNotNull(Page::fromKey)) } },
)

@Composable
private fun App(requested: String?, onHandled: () -> Unit) {
    val context = LocalContext.current
    val stack = rememberSaveable(saver = stackSaver) { mutableStateListOf() }
    var popping by remember { mutableStateOf(false) }
    var whatsNew by remember { mutableStateOf<List<Release>?>(null) }
    // Keeps each page's saved state (filter, search, scroll) while it's in the stack, so coming back restores it.
    val saved = rememberSaveableStateHolder()

    fun open(page: Page) {
        popping = false
        if (stack.lastOrNull() != page) stack.add(page)
    }

    fun pop() {
        popping = true
        if (stack.isNotEmpty()) {
            val gone = stack.removeAt(stack.lastIndex)
            if (gone !in stack) saved.removeState(gone.key())
        }
    }

    fun home() { while (stack.isNotEmpty()) pop() }

    /** A new scan, with nothing left of the last one. */
    fun scan() { ScanSession.reset(); open(Page.Scan) }

    LaunchedEffect(requested) {
        val page = requested?.let(Page::fromKey)
        if (page != null && page != stack.lastOrNull()) {
            home()
            if (page == Page.Scan) scan() else open(page)
        }
        if (requested != null) onHandled()
    }
    LaunchedEffect(Unit) {
        val last = Prefs.lastSeenVersion
        if (last != null && last != BuildConfig.VERSION_NAME) {
            whatsNew = Changelog.whatsNew(Changelog.load(context), last, BuildConfig.VERSION_NAME).ifEmpty { null }
        }
        Prefs.lastSeenVersion = BuildConfig.VERSION_NAME
    }

    // Predictive back: the page shrinks a little with the gesture, then goes.
    // The pages, with Material 3 expressive motion and predictive back (app-common): the back gesture shrinks the
    // page over the one it goes back to.
    // The pages leave room at the bottom for the dock (app-common), which floats over them.
    CompositionLocalProvider(LocalDockInset provides dockInset()) {
        PredictiveBackPages(
            current = stack.lastOrNull(),
            previous = stack.getOrNull(stack.size - 2),
            canGoBack = stack.isNotEmpty(),
            backwards = popping,
            onBack = ::pop,
        ) { page ->
            Box(Modifier.fillMaxSize()) {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                    saved.SaveableStateProvider(page?.key() ?: "medicines") {
                        when (page) {
                            null -> MedicinesScreen { if (it == Page.Scan) scan() else open(it) }
                            // A page that's animating out may still call back (what it showed just went away): it only
                            // closes itself while it's still on top.
                            Page.Scan -> ScanScreen(onClose = { if (stack.lastOrNull() == Page.Scan) pop() }, onForm = { open(Page.Form) }, onUsed = ::home)
                            Page.Form -> FormScreen(
                                // Back to the camera, or to the page it was opened from.
                                onClose = { if (stack.lastOrNull() == Page.Form) pop() },
                                onSaved = { id ->
                                    if (stack.getOrNull(stack.lastIndex - 1) is Page.Package) pop()
                                    else { home(); if (id.isNotEmpty()) open(Page.Package(id)) }
                                },
                                open = ::open,
                            )
                            Page.Icon -> IconScreen { if (stack.lastOrNull() == Page.Icon) pop() }
                            Page.FindPicture -> FindPictureScreen { if (stack.lastOrNull() == Page.FindPicture) pop() }
                            is Page.Suggest -> SuggestScreen(page.id, { if (stack.lastOrNull() == page) pop() }, ::open)
                            Page.Change -> ChangeScreen({ if (stack.lastOrNull() == Page.Change) pop() }, { ScanSession.one(); open(Page.OneCode) })
                            Page.OneCode -> ScanScreen(onClose = { if (stack.lastOrNull() == Page.OneCode) pop() }, onForm = {}, onOne = { n ->
                                Changes.current.update { it?.copy(barcode = n) }
                                if (stack.lastOrNull() == Page.OneCode) pop()
                            })
                            is Page.Package -> PackageScreen(page.id, page.gone, { if (stack.lastOrNull() == page) pop() }, ::open)
                            is Page.History -> HistoryScreen(page.id, if (page.id == null) null else ({ if (stack.lastOrNull() == page) pop() }), ::home)
                            Page.Stats -> StatsScreen(::home)
                            Page.Settings -> SettingsScreen(::pop, ::open)
                            Page.Account -> AccountScreen(::pop, ::open)
                            Page.Username -> UsernameScreen({ if (stack.lastOrNull() == Page.Username) pop() }, ::open)
                            Page.UsernameForm -> UsernameFormPage(Names.api) { if (stack.lastOrNull() == Page.UsernameForm) pop() }
                            Page.SharedAs -> SharedAsScreen(::pop)
                            Page.Backup -> BackupScreen(::pop)
                            Page.Look -> LookScreen(::pop)
                            Page.Reminders -> RemindersScreen(::pop)
                            Page.Lookup -> LookupScreen(::pop)
                            Page.Localization -> LocalizationScreen(::pop)
                            Page.Permissions -> PermissionsScreen(::pop)
                            Page.Data -> DataScreen(::pop, ::open)
                            Page.About -> AboutScreen(::pop, ::open)
                            Page.Changelog -> ChangelogScreen(::pop)
                            Page.Features -> FeaturesScreen(::pop)
                            Page.Updates -> UpdatesScreen(::pop)
                        }
                    }
                }
            }
        }
    }
    // app-common's dock, the same in every app: Medicines on the left, My stats, Settings on the right,
    // and the round button that scans. It shows on the first page
    // and on Settings; the pages opened from them have a back arrow instead.
    // History and My stats are in between.
    val tab = when (stack.lastOrNull()) { null -> 0; Page.History() -> 1; Page.Stats -> 2; Page.Settings -> 3; else -> -1 }
    // While it slides away under another page, the tab it was on stays lit.
    var lastTab by remember { mutableIntStateOf(maxOf(tab, 0)) }
    SideEffect { if (tab >= 0) lastTab = tab }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(
            visible = tab >= 0,
            enter = slideInVertically(spatialSpring()) { it } + fadeIn(effectsSpring()),
            exit = slideOutVertically(spatialSpring()) { it } + fadeOut(effectsSpring()),
        ) {
            AppDock(
                home = DockTab("Medicines", R.drawable.ic_medication),
                settings = DockTab("Settings", R.drawable.ic_settings),
                selected = lastTab,
                middle = listOf(DockTab("History", R.drawable.ic_history), DockTab("My stats", R.drawable.ic_insights)),
                onSelect = { i ->
                    if (i == 0) home() else if (i != tab) { home(); open(when (i) { 1 -> Page.History(); 2 -> Page.Stats; else -> Page.Settings }) }
                },
                actions = { DockButton(R.drawable.ic_qr_code_scanner, "Scan a package", ::scan) },
            )
        }
    }

    whatsNew?.let { WhatsNewSheet(it) { whatsNew = null } }
    // A newer version slides up on the list of medicines, once per session, never over What's new.
    UpdateSheet(onHome = stack.isEmpty() && whatsNew == null)
}

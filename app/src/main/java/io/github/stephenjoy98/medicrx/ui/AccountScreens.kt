package io.github.stephenjoy98.medicrx.ui

import io.github.stephenjoy98.common.ui.EmptyState
import io.github.stephenjoy98.common.ui.TipIconButton
import io.github.stephenjoy98.common.ui.WideAlertDialog
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.stephenjoy98.common.drive.AskDriveAfterSignIn
import io.github.stephenjoy98.common.drive.DriveBackup
import io.github.stephenjoy98.common.haptics.*
import io.github.stephenjoy98.common.names.*
import io.github.stephenjoy98.common.settings.*
import io.github.stephenjoy98.medicrx.R
import io.github.stephenjoy98.medicrx.cloud.Account
import io.github.stephenjoy98.medicrx.cloud.Backup
import io.github.stephenjoy98.medicrx.cloud.DriveAccess
import io.github.stephenjoy98.medicrx.cloud.FirebaseGate
import io.github.stephenjoy98.medicrx.cloud.Names
import io.github.stephenjoy98.medicrx.cloud.SharedList
import io.github.stephenjoy98.medicrx.cloud.SyncWorker
import io.github.stephenjoy98.medicrx.data.Prefs
import io.github.stephenjoy98.medicrx.lookup.Answer
import io.github.stephenjoy98.medicrx.lookup.Facts
import io.github.stephenjoy98.medicrx.store.Meds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

internal fun packages(n: Int) = if (n == 1) "1 package" else "$n packages"

/** Signing in with Google, the same row wherever it's offered. [toShare]: only to add to the shared list, so Google isn't asked about Drive; the Backup page does that. */
@Composable
fun MedicRxSignIn(snackbar: SnackbarHostState, toShare: Boolean = false, onSignedIn: () -> Unit = {}) {
    val context = LocalContext.current
    SignInRow(remember { FirebaseGate.isConfigured(context) }, if (toShare) "To add to the shared list" else "Back up, and add to the shared list", snackbar, { Account.signIn(it) }) {
        if (!toShare) Account.user.value?.uid?.let { Backup.drive.signedIn(it) }
        SyncWorker.runNow(context, changed = true)
        onSignedIn()
    }
}

/** Google's question for Drive, right after signing in. At the activity's root, as the page somebody signed in on may be gone by then. "No" leaves it to the Backup page. */
@Composable
fun AskDrive() {
    val context = LocalContext.current
    if (!remember { FirebaseGate.isConfigured(context) }) return
    val scope = rememberCoroutineScope()
    AskDriveAfterSignIn(Backup.drive, DriveAccess.rememberAsk(onAllowed = { scope.launch { Backup.afterAllowed(context) } }, onError = {}))
}

/** The account: who's signed in, and all that comes with it. app-common's page, the same in every app. */
@Composable
fun AccountScreen(onBack: () -> Unit, open: (Page) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val user by Account.user.collectAsStateWithLifecycle()
    val last by Prefs.lastBackup.collectAsStateWithLifecycle()
    val name by Names.api.name.collectAsStateWithLifecycle()
    val seen by Prefs.usernameSeen.collectAsStateWithLifecycle()
    // It may have been made in another app since.
    LaunchedEffect(user?.uid) { if (user != null) Names.api.refresh() }
    // So that this page says it too when Drive still has to be allowed.
    LaunchedEffect(user?.uid) { if (user != null) Backup.drive.look() }
    SettingsPage("", onBack, snackbar) {
        AccountPage(
            user != null, user?.displayName, user?.email, user?.photoUrl?.toString(), last, onBackup = { open(Page.Backup) },
            stays = "Your medicines stay on this phone", onSignOut = { scope.launch { Account.signOut(context) } },
            signIn = { MedicRxSignIn(snackbar) },
            own = { if (user != null) usernameSection(name, new = !seen) { Prefs.setUsernameSeen(); open(if (name == null) Page.UsernameForm else Page.Username) } },
            drive = if (user != null) Backup.drive else null,
        )
    }
}

/** The username there is: what sharing starts with, what it's on, changing and deleting it. app-common's, the same in every app. */
@Composable
fun UsernameScreen(onBack: () -> Unit, open: (Page) -> Unit) {
    val snackbar = remember { SnackbarHostState() }
    val name by Names.api.name.collectAsStateWithLifecycle()
    val named by Prefs.shareNamed.collectAsStateWithLifecycle()
    // While the page goes away after deleting it, it keeps showing the name it had.
    var last by rememberSaveable { mutableStateOf(name.orEmpty()) }
    LaunchedEffect(name) { val n = name; if (n == null) onBack() else last = n }
    // Asked again when coming back from the list, where names are taken off.
    val count by produceState<Int?>(null, last) { value = named { Names.api.mine().size } }
    SettingsPage("@$last", onBack, snackbar) {
        UsernameContent(
            Names.api, last, "MedicRx", snackbar, named, Prefs::setShareNamed,
            shared = count?.let { if (it == 1) "1 product" else "$it products" }, onShared = { open(Page.SharedAs) },
            onChange = { open(Page.UsernameForm) }, onDeleted = { Prefs.setShareNamed(false) },
        )
    }
}

/** What [ask] gives, or null when the usernames service can't be reached or refuses. */
private suspend fun <T> named(ask: suspend () -> T): T? = try {
    ask()
} catch (e: IOException) {
    null
} catch (e: NameRefused) {
    null
}

/** The products with the username on them, each to be taken off again. */
@Composable
fun SharedAsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = rememberHaptic()
    val snackbar = remember { SnackbarHostState() }
    val name by Names.api.name.collectAsStateWithLifecycle()
    val here by Meds.packages.collectAsStateWithLifecycle()
    var items by remember { mutableStateOf<List<String>?>(null) }
    var failed by remember { mutableStateOf(false) }
    val titles = remember { mutableStateMapOf<String, String>() }
    LaunchedEffect(Unit) { items = named { Names.api.mine() }; failed = items == null }
    // The name on this phone's own package, else the list's.
    LaunchedEffect(items, here) {
        for (gtin in items.orEmpty()) if (gtin !in titles) {
            val own = here?.firstOrNull { it.upc == gtin }?.name
            val title = own ?: if (Facts.shareable(gtin) && SharedList.canAsk(context)) (SharedList.ask(gtin) as? Answer.Found)?.value?.facts?.name else null
            if (title != null) titles[gtin] = title
        }
    }
    fun put(gtin: String, on: Boolean) = scope.launch {
        val before = items.orEmpty()
        items = if (on) listOf(gtin) + before else before - gtin
        try {
            Names.api.put(gtin, on)
            haptic(if (on) Haptic.CONFIRM else Haptic.OFF)
        } catch (e: IOException) {
            items = before; haptic(Haptic.REJECT); snackbar.showSnackbar(nameTrouble(e))
        } catch (e: NameRefused) {
            items = before; haptic(Haptic.REJECT); snackbar.showSnackbar(nameTrouble(e))
        }
    }
    SettingsPage("Shared as @${name.orEmpty()}", onBack, snackbar) {
        val all = items
        when {
            failed -> EmptyState(R.drawable.ic_error, "Can't be reached now", "Try again when you're connected.")
            all == null -> { IndeterminateHaptics(); Box(Modifier.fillMaxWidth().padding(48.dp), Alignment.Center) { CircularProgressIndicator() } }
            all.isEmpty() -> EmptyState(R.drawable.ic_list_alt, "Nothing has your name on it", "When you save a new package, you can choose to put it there.")
            else -> {
                SettingsGroup(null) {
                    for (gtin in all) tile {
                        Row(Modifier.padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { SettingRow(R.drawable.ic_medication, titles[gtin] ?: "Barcode $gtin", if (gtin in titles) "Barcode $gtin" else null) }
                            TipIconButton(R.drawable.ic_close, "Take your name off ${titles[gtin] ?: gtin}", { put(gtin, false) })
                        }
                    }
                }
                Text(
                    "What you shared stays in the list, as anonymous.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 28.dp, vertical = 12.dp),
                )
            }
        }
    }
}

/** Backing up and restoring: app-common's page, the same in every app. */
@Composable
fun BackupScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val haptic = rememberHaptic()
    val snackbar = remember { SnackbarHostState() }
    val work = rememberBackupWork(snackbar)
    val user by Account.user.collectAsStateWithLifecycle()
    val last by Prefs.lastBackup.collectAsStateWithLifecycle()
    val count by Prefs.backupCount.collectAsStateWithLifecycle()
    val auto by Prefs.autoBackup.collectAsStateWithLifecycle()
    val every by Prefs.backupEveryHours.collectAsStateWithLifecycle()
    val cloud by Prefs.cloudBytes.collectAsStateWithLifecycle()
    val pictures by Prefs.backupPictures.collectAsStateWithLifecycle()
    val wifiOnly by Prefs.backupWifiOnly.collectAsStateWithLifecycle()
    val here by Meds.packages.collectAsStateWithLifecycle()
    var preview by remember { mutableStateOf<Backup.Preview?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val phone by produceState<PhoneStorage?>(null, here) {
        value = withContext(Dispatchers.IO) {
            PhoneStorage.measure(context, listOf(StoragePart("Medicines", Meds.databaseBytes()), StoragePart("Pictures", Meds.pictures.listFiles().orEmpty().sumOf { it.length() })))
        }
    }

    val backUpNow: () -> Unit = {
        work.start("Backing up…", "Backup failed") {
            val did = Backup.backUp(context)
            val what = listOfNotNull(
                did.packages.takeIf { it > 0 }?.let(::packages),
                did.pictures.takeIf { it > 0 }?.let { if (it == 1) "1 picture" else "$it pictures" },
                did.deleted.takeIf { it > 0 }?.let { "$it deleted" },
            )
            if (did.needsDrive) "Allow Google Drive first"
            else (if (did.nothing) "Already up to date" else what.joinToString(", ", prefix = "Backed up: ")) + if (did.picturesWait) ". Pictures wait for Wi-Fi." else ""
        }
    }
    val scope = rememberCoroutineScope()
    val tell: (String) -> Unit = { message -> scope.launch { snackbar.showSnackbar(message) } }
    // Google's own question for the app's folder in their Drive; then the move, or the first backup.
    val askToMove = DriveAccess.rememberAsk(onAllowed = { Backup.move(context) }, onError = tell)
    val askToAllow = DriveAccess.rememberAsk(onAllowed = { Backup.drive.allowed(); backUpNow() }, onError = tell)
    val drive = if (user == null) null else remember {
        DrivePart(Backup.drive, "Your medicines are", onMove = { askToMove() }, onAllow = { askToAllow() }, onDeleteOld = { Backup.deleteOld() }, onDeleted = { Backup.forgotten() })
    }
    val where = drive?.backup?.state?.collectAsStateWithLifecycle()?.value

    SettingsPage("Backup", onBack, snackbar) {
        BackupPage(
            "MedicRx", work, user != null, user?.email, signIn = { MedicRxSignIn(snackbar) },
            last = last, held = packages(count),
            onBackUp = backUpNow,
            onRestore = {
                work.start("Checking your backup…", "Couldn't read your backup") {
                    val found = Backup.preview()
                    if (found.total == 0) "There's nothing in your backup yet" else { haptic(Haptic.WARNING); preview = found; null }
                }
            },
            automatic = auto, onAutomatic = { Prefs.setAutoBackup(it); if (it) SyncWorker.runNow(context, changed = true) },
            everyHours = every, onEveryHours = { Prefs.setBackupEveryHours(it); SyncWorker.schedule(context) },
            phone = phone, cloud = listOf(StoragePart("Backup", cloud)),
            switches = {
                BackupSwitch("Back up pictures", "Pictures of your packages too", pictures, onChange = Prefs::setBackupPictures)
                BackupSwitch("Only on Wi-Fi", "Pictures wait for Wi-Fi", wifiOnly && pictures, enabled = pictures, onChange = Prefs::setBackupWifiOnly)
            },
            below = {
                if (user != null) tile { SettingRow(R.drawable.ic_list_alt, "Products you checked", "Stay in the shared list, where everyone can use them. They aren't part of your backup.") }
                // In Drive, the page brings its own; with no backup there's nothing to delete.
                if (where?.place == DriveBackup.Place.OLD) tile {
                    SettingRow(R.drawable.ic_delete, "Delete the backup…", "Nothing on this phone changes", enabled = work.doing == null && where.moving == null, feel = Haptic.WARNING, onClick = { deleting = true })
                }
            },
            drive = drive,
        )
    }

    preview?.let { p ->
        val n = p.toRestore.size
        // Discarded ones only bring their history, for My stats.
        val live = p.toRestore.count { it.pack.gone == 0L }
        WideAlertDialog(
            onDismiss = { preview = null }, title = "Restore from backup?",
            text = {
                Text(
                    "Your backup has ${packages(p.total)}. " + when (live) {
                        0 -> if (n == 0) "This phone already has everything in it." else "The history of ones you discarded comes back, for My stats."
                        1 -> "1 isn't on this phone, or is newer in the backup, and comes back with its history. Packages only on this phone stay as they are."
                        else -> "$live aren't on this phone, or are newer in the backup, and come back with their history. Packages only on this phone stay as they are."
                    },
                )
            },
            confirm = {
                TextButton(enabled = n > 0, onClick = tapped {
                    preview = null
                    work.start("Restoring…", "Restore failed") { Backup.restore(p) { done -> work.doing = "Restoring… $done of $n" }.let { if (it == 0) "Restored your history" else "Restored " + packages(it) } }
                }) { Text("Restore") }
            },
            dismiss = { TextButton(onClick = tapped { preview = null }) { Text("Cancel") } },
        )
    }
    if (deleting) WideAlertDialog(
        onDismiss = { deleting = false }, title = "Delete the backup?",
        text = {
            Text("Everything in your backup is deleted from your account. This can't be undone. What's on this phone stays, and “Back up automatically” " +
                "is turned off here. Another phone that still backs up puts its own packages back.")
        },
        confirm = {
            TextButton(onClick = tapped { deleting = false; work.start("Deleting the backup…", "Couldn't delete it") { Backup.deleteAll(); "Backup deleted" } }) { Text("Delete") }
        },
        dismiss = { TextButton(onClick = tapped { deleting = false }) { Text("Cancel") } },
    )
}

package io.github.stephenjoy98.medicrx.cloud

import android.app.Activity
import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.MemoryCacheSettings
import io.github.stephenjoy98.common.settings.forgetAccountPicture
import io.github.stephenjoy98.medicrx.data.Prefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.tasks.await

/** Google sign-in through Firebase Auth, for the backup. Everything else works without it. */
object Account {
    private val _user = MutableStateFlow<FirebaseUser?>(null)
    val user: StateFlow<FirebaseUser?> = _user

    private var initialized = false

    fun init(context: Context) {
        if (initialized || !FirebaseGate.isConfigured(context)) return
        initialized = true
        // The packages are on the phone already; keep Firestore's cache in memory so they aren't stored twice.
        if (FirebaseGate.testApp == null) FirebaseGate.store.firestoreSettings = FirebaseFirestoreSettings.Builder()
            .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build())
            .build()
        _user.value = FirebaseGate.auth.currentUser
        // Where this account's backup is: app-common's DriveBackup keeps it per account.
        Backup.init(context)
        Backup.drive.account(FirebaseGate.auth.currentUser?.uid)
        FirebaseGate.auth.addAuthStateListener {
            _user.value = it.currentUser
            Backup.drive.account(it.currentUser?.uid)
            if (it.currentUser != null) Names.signedIn() else Names.forget()
        }
    }

    suspend fun signIn(activity: Activity) {
        val clientId = FirebaseGate.webClientId(activity) ?: error("Firebase isn't set up in this build (missing web client id)")
        val request = GetCredentialRequest.Builder().addCredentialOption(GetSignInWithGoogleOption.Builder(clientId).build()).build()
        val credential = CredentialManager.create(activity).getCredential(activity, request).credential
        check(credential is CustomCredential) { "Unexpected credential type" }
        val google = GoogleIdTokenCredential.createFrom(credential.data)
        FirebaseGate.auth.signInWithCredential(GoogleAuthProvider.getCredential(google.idToken, null)).await()
    }

    suspend fun signOut(context: Context) {
        FirebaseGate.auth.signOut()
        // The next person to sign in may be someone else, whose backup this isn't.
        Prefs.setBackupDone(0, 0, 0)
        ShareWorker.clear(context)
        forgetAccountPicture(context)
        runCatching { CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest()) }
    }
}

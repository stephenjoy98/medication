package io.github.stephenjoy98.medicrx.cloud

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.MemoryCacheSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URL

/**
 * Makes a debug build use the Firebase emulators on the computer that runs the Android emulator, when the file
 * `files/test-firebase` exists: the smoke test must never write to the real project. A provider, because those are made
 * before the Application, which already looks at who's signed in.
 */
class TestFirebase : ContentProvider() {
    override fun onCreate(): Boolean {
        val context = context ?: return false
        if (!File(context.filesDir, "test-firebase").exists()) return true
        FirebaseGate.testApp = FirebaseApp.initializeApp(
            context, FirebaseOptions.Builder().setProjectId("demo-medicrx").setApplicationId("1:1:android:1").setApiKey("made-up").build(), "test",
        )
        FirebaseGate.testNames = "http://$HOST:8092"
        FirebaseGate.testDrive = "http://$HOST:8093"
        FirebaseGate.allowTestDrive = { withContext(Dispatchers.IO) { URL("http://$HOST:8093/allow").readText() } }
        FirebaseGate.auth.useEmulator(HOST, 9099)
        FirebaseGate.store.firestoreSettings = FirebaseFirestoreSettings.Builder()
            .setHost("$HOST:8080").setSslEnabled(false).setLocalCacheSettings(MemoryCacheSettings.newBuilder().build()).build()
        return true
    }

    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?) = null
    override fun getType(uri: Uri) = null
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0

    companion object {
        /** The computer, as the Android emulator sees it. */
        private const val HOST = "10.0.2.2"

        /** Signs in as a made-up person. The Auth emulator takes the token's contents instead of a real token. */
        suspend fun signIn(askDrive: Boolean) {
            check(FirebaseGate.testApp != null) { "not the test's Firebase" }
            val token = """{"sub": "tester", "email": "tester@example.com", "email_verified": true, "name": "Test Person"}"""
            FirebaseGate.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
            if (askDrive) FirebaseGate.auth.currentUser?.uid?.let { Backup.drive.signedIn(it) }
            Log.i("DebugScan", "signed in to the test's Firebase")
        }
    }
}

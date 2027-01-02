package io.github.stephenjoy98.medicrx.ui

import io.github.stephenjoy98.common.ui.PageScaffold
import io.github.stephenjoy98.common.changelog.ReleaseNotes
import io.github.stephenjoy98.common.haptics.*
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import io.github.stephenjoy98.medicrx.BuildConfig
import io.github.stephenjoy98.medicrx.R
import io.github.stephenjoy98.common.changelog.Changelog
import io.github.stephenjoy98.common.changelog.Release
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import io.github.stephenjoy98.common.apps.*
import io.github.stephenjoy98.common.about.*

/** Everything MedicRx currently does. Keep this in step with every release (see CLAUDE.md). */
private val FEATURES = listOf(
    R.drawable.ic_qr_code_scanner to "Scans a package: the barcode says what it is, then the camera reads the DIN, the lot and expiry date, and the count, one at a time, with a green, yellow or red box on the words; a misread lot is corrected with a tap",
    R.drawable.ic_add to "Adds several boxes of a product in one go: each box's lot and expiry date is read, and the one that expires sooner is marked",
    R.drawable.ic_event_busy to "Sorts by expiry date, name or date added, and marks what has expired or expires soon; a date it can't be sure of is left for you to pick",
    R.drawable.ic_inventory_2 to "Counts what's left: scan a box or swipe a card to note what you used and when, put the count right, and see when a package runs low",
    R.drawable.ic_history to "History: everything you used, by day; correct a time or take it back",
    R.drawable.ic_timer to "Asks before you use something sooner than your box says, or right after another medicine with the same ingredient; only for what you set yourself",
    R.drawable.ic_insights to "My stats: what you used and how often, and for pods, sensors, vials and pens a timeline and how long each one lasts, by lot too, even after you discard the package",
    R.drawable.ic_notifications to "Reminds you 30, 60 or 90 days before a package expires, once it has expired, and when it's time for a refill, at the time you choose",
    R.drawable.ic_rule to "Shows everything it found, and where from, for you to check before anything is saved; what needs a look is yellow",
    R.drawable.ic_center_focus_weak to "Reads lots and dates stamped in dots or pressed into the box with a reader made for them, on your phone",
    R.drawable.ic_health_and_safety to "Lists every ingredient with its strength, looked up by DIN in Health Canada's Drug Product Database",
    R.drawable.ic_group to "Fills in products other people have checked, and shares what you check if you sign in: never dates or counts, and anonymously unless you choose otherwise",
    R.drawable.ic_alternate_email to "One username for all my apps, to put on what you share if you like; take it off, change it or delete it at any time",
    R.drawable.ic_autorenew to "Tells you when a product has a new name, box or version, and lets you suggest one",
    R.drawable.ic_medication to "Shows several packages of the same medicine on one card, added up, each with its own expiry date and count, in tablets, mL, vials, sensors, pods and more",
    R.drawable.ic_backup to "Backs up to your own Google Drive if you sign in, automatically or by hand, and restores on a new phone; it can't see your other files there",
    R.drawable.ic_language to "Writes dates as 2028-01-31, or one of five other ways you choose under Localization, the same in all my apps on this phone",
    R.drawable.ic_lock to "Keeps pharmacy labels private: their barcodes are never looked up, saved or sent",
    R.drawable.ic_search to "Search names, ingredients, DINs and notes; filter by expired, soon and low",
    R.drawable.ic_edit_note to "Type a medicine in by hand, with notes, without the camera",
    R.drawable.ic_image_search to "A picture for each package: a photo, one from Google Images, or one of 12 drawn icons in any colour",
    R.drawable.ic_delete to "Discards expired medicine with one button, after asking",
    R.drawable.ic_touch_app to "A different vibration for each kind of action: tap, choose, switch, saved, warning, failed",
    R.drawable.ic_palette to "Light and dark themes, colours from your wallpaper, and Material expressive",
    R.drawable.ic_open_in_new to "Lists my other apps: open the ones you have, read about and install the others",
    R.drawable.ic_system_update to "Updates itself from GitHub releases: stable, new features only, or beta, by hand or automatically",
    R.drawable.ic_ac_unit to "A winter theme from December to February: snow falls over the pages and settles on the cards",
)

@Composable
fun AboutScreen(onBack: () -> Unit, open: (Page) -> Unit) {
    val context = LocalContext.current
    fun browse(url: String) = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    PageScaffold("About", onBack) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Icon at the side, as in every app by @stephenjoy98 (see CLAUDE.md, "About page").
            Row(verticalAlignment = Alignment.CenterVertically) {
                // painterResource can't draw adaptive icons, so the launcher icon's two layers are drawn here.
                androidx.compose.foundation.layout.Box(
                    Modifier.size(64.dp).clip(RoundedCornerShape(18.dp))
                        .then(Modifier.background(androidx.compose.ui.res.colorResource(R.color.ic_launcher_background))),
                ) {
                    // The 108 dp foreground, scaled so its 72 dp visible part fills the tile.
                    Image(
                        painterResource(R.drawable.ic_launcher_foreground), null,
                        Modifier.size(64.dp).graphicsLayer { scaleX = 1.5f; scaleY = 1.5f },
                    )
                }
                Column(Modifier.padding(start = 16.dp)) {
                    Text("MedicRx", style = MaterialTheme.typography.headlineSmall)
                    val channel = when (BuildConfig.CHANNEL) {
                        "beta" -> " · beta ${BuildConfig.BUILD_NUMBER}"
                        "dev" -> " · development build"
                        else -> ""
                    }
                    Text(
                        "Version ${BuildConfig.VERSION_NAME}$channel",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                "MedicRx keeps track of the medicine you have at home: what it is, how much is left and when it expires. Scan the box, " +
                    "check what it read, and it tells you before something expires or runs low.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FeaturesCard(FEATURES, onSeeAll = { open(Page.Features) })

            // Links: icon, title, grey line; GitHub, Changelog, the app's own links, Licence. Same in every app.
            AboutCard(padding = 0.dp) {
                Column(Modifier.padding(vertical = 8.dp)) {
                    LinkRow(R.drawable.ic_code, "GitHub", "@$GITHUB_USER") { browse(GITHUB_PROFILE) }
                    LinkRow(R.drawable.ic_history, "Changelog", "Everything that changed, version by version") { open(Page.Changelog) }
                    LinkRow(R.drawable.ic_code, "Source code", "github.com/$GITHUB_USER/medic-rx") {
                        browse("https://github.com/$GITHUB_USER/medic-rx")
                    }
                    LinkRow(R.drawable.ic_description, "Licence", "GNU GPL 3.0 or later") {
                        browse("https://github.com/$GITHUB_USER/medic-rx/blob/main/LICENSE")
                    }
                }
            }

            AboutCard {
                Text("Not medical advice", style = MaterialTheme.typography.titleMedium)
                Text(
                    "MedicRx counts packages. It doesn't say what to take, how much or when. For that, read the label and " +
                        "ask your pharmacist. What it looks up can be wrong or out of date, so check it against the box.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }

            CreditsCard("Where the details come from", SOURCES) { browse(it) }
            CreditsCard("Open-source libraries", LIBRARIES) { browse(it) }

            AppsSection(Modifier.fillMaxWidth())
            // Privacy line, then the credit: the same order and look in every app.
            Text(
                "Your medicines stay on your phone, and in your own Google storage if you back up. Only a product's barcode number or DIN is looked up, and product details are shared only if you say so.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            MadeWith(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 24.dp)) { browse(GITHUB_PROFILE) }
        }
    }
}


/** Who is asked about products (Settings, Scanning and lookup). */
private val SOURCES = listOf(
    Credit("Health Canada, Drug Product Database", "Open Government Licence – Canada", "https://www.canada.ca/en/health-canada/services/drugs-health-products/drug-products/drug-product-database.html"),
    Credit("UPCitemdb", "Free plan", "https://www.upcitemdb.com"),
)

/** Everything MedicRx is built with, with its licence (see THIRD_PARTY_NOTICES.md). */
private val LIBRARIES = listOf(
    Credit("app-common (shared look of @stephenjoy98's apps)", "GNU GPL 3.0 or later", "https://github.com/stephenjoy98/app-common"),
    Credit("Jetpack Compose, Material 3 and AndroidX (incl. CameraX, Room, WorkManager)", "Apache License 2.0", "https://developer.android.com/jetpack/androidx"),
    Credit("Kotlin and kotlinx.coroutines", "Apache License 2.0", "https://github.com/Kotlin/kotlinx.coroutines"),
    Credit("ML Kit barcode scanning and text recognition", "ML Kit Terms of Service", "https://developers.google.com/ml-kit/terms"),
    Credit("Firebase Authentication and Cloud Firestore", "Apache License 2.0 (SDK); Firebase Terms of Service", "https://firebase.google.com/terms"),
    Credit("Google Identity (sign-in, and permission for the backup's folder in Google Drive), Google Play services", "Android Software Development Kit Licence", "https://developers.google.com/identity"),
    Credit("Material icons", "Apache License 2.0", "https://github.com/google/material-design-icons"),
    Credit("JoyPixels emoji artwork (flag)", "JoyPixels Free License, with attribution", "https://www.joypixels.com/licenses"),
)

/** Every feature on its own page (opened from "See all" on About), so the About page itself never shifts. */
@Composable
fun FeaturesScreen(onBack: () -> Unit) {
    PageScaffold("What it does", onBack) { padding ->
        LazyColumn(
            contentPadding = padding,
            modifier = Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 16.dp),
        ) {
            item {
                Text(
                    "${FEATURES.size} features",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            items(FEATURES) { (icon, text) -> FeatureRow(icon, text) }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
fun ChangelogScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val releases = remember { Changelog.load(context) }
    PageScaffold("Changelog", onBack) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 16.dp),
        ) {
            releases.forEach { ReleaseNotes(it) }
            Spacer(Modifier.height(24.dp))
        }
    }
}


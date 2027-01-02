package io.github.stephenjoy98.medicrx.ui

import io.github.stephenjoy98.common.ui.MaterialIcon
import io.github.stephenjoy98.common.ui.TipIconButton
import android.content.Context
import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.stephenjoy98.common.crop.PictureCropSheet
import io.github.stephenjoy98.common.haptics.*
import io.github.stephenjoy98.common.pictures.rememberPhotos
import io.github.stephenjoy98.common.settings.SettingRow
import io.github.stephenjoy98.common.settings.SettingsGroup
import io.github.stephenjoy98.medicrx.R
import io.github.stephenjoy98.medicrx.cloud.Account
import io.github.stephenjoy98.medicrx.cloud.Idea
import io.github.stephenjoy98.medicrx.cloud.Listed
import io.github.stephenjoy98.medicrx.cloud.ShareWorker
import io.github.stephenjoy98.medicrx.cloud.SharedList
import io.github.stephenjoy98.medicrx.data.Prefs
import io.github.stephenjoy98.medicrx.lookup.Answer
import io.github.stephenjoy98.medicrx.lookup.Fact
import io.github.stephenjoy98.medicrx.lookup.Facts
import io.github.stephenjoy98.medicrx.store.Amounts
import io.github.stephenjoy98.medicrx.store.Ingredient
import io.github.stephenjoy98.medicrx.store.MedPackage
import io.github.stephenjoy98.medicrx.store.Meds
import io.github.stephenjoy98.medicrx.store.Pictures
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File

/** What can change about a product people already have. */
enum class ChangeKind(@DrawableRes val icon: Int, val title: String, val sub: String, val page: String) {
    NAME(R.drawable.ic_edit, "It has a new name", "The company or the brand changed", "New name"),
    LOOK(R.drawable.ic_add_photo_alternate, "It looks different", "A new box or label: add a picture", "New look"),
    VERSION(R.drawable.ic_autorenew, "There's a new version", "Replaced by another product, with its own barcode", "New version"),
    DETAIL(R.drawable.ic_rule, "A detail is wrong", "Ingredients, strength, size or DIN", "Put a detail right"),
}

/** A suggestion being made for the product of [pack]. */
data class Change(
    val pack: MedPackage, val kind: ChangeKind, val listed: Listed?,
    val name: String = "", val picture: File? = null, val sameBarcode: Boolean = kind != ChangeKind.VERSION, val barcode: String = "",
    val mine: Boolean = kind != ChangeKind.VERSION, val parts: List<Ingredient>, val size: String, val unit: String, val din: String,
) {
    val barcodeOk get() = Facts.shareable(barcode) && barcode != pack.upc

    /** The details as they'd be with the change. */
    val facts get() = Facts(name.trim().ifEmpty { listed?.facts?.name ?: pack.name }, parts, Amounts.read(size), unit, din)

    /** The details that are different from what's in the list, or from the package when the list doesn't have it. */
    val different: Map<Fact, String> get() {
        val now = listed?.texts ?: pack.facts.texts()
        return facts.texts().filter { (f, v) -> now[f]?.let { Facts.plain(f, it) == Facts.plain(f, v) } != true }
    }
    val canSend get() = when (kind) {
        ChangeKind.NAME -> Fact.NAME in different && (sameBarcode || barcodeOk)
        ChangeKind.LOOK -> picture != null
        ChangeKind.VERSION -> name.trim().length >= 2 && barcodeOk
        ChangeKind.DETAIL -> different.isNotEmpty() && (size.isBlank() || Amounts.read(size) != null) && (din.isEmpty() || din.length == 8)
    }

    companion object {
        fun of(p: MedPackage, kind: ChangeKind, listed: Listed?): Change {
            val f = listed?.facts ?: p.facts
            return Change(p, kind, listed, parts = f.parts, size = f.size?.let(Amounts::show).orEmpty(), unit = f.unit.ifEmpty { p.unit }, din = f.din)
        }
    }
}

/** What the shared list may know about this package's product. */
val MedPackage.facts get() = Facts(name, ingredients, size, unit, din)

/** The suggestion on the page, and what to say on the page before once it's sent. */
object Changes {
    val current = MutableStateFlow<Change?>(null)
    val sent = MutableStateFlow(false)

    /** Sends [c], and changes the package here too if that was asked for. */
    suspend fun send(context: Context, c: Change) {
        val p = c.pack
        val jpeg = c.picture?.let { small(context, it) }
        // A product the list doesn't have goes in as it is now; for one it has, only the change is sent.
        if (c.kind == ChangeKind.DETAIL || c.kind == ChangeKind.LOOK || (c.kind == ChangeKind.NAME && c.sameBarcode)) {
            if (c.listed == null) ShareWorker.send(context, p.upc, c.facts, picture = jpeg) else ShareWorker.send(context, p.upc, ideas = if (c.kind == ChangeKind.LOOK) emptyMap() else c.different, picture = jpeg)
        } else {
            // The same details, but its count or strength may be new too, so for a new version only the name is sure.
            ShareWorker.send(context, c.barcode, if (c.kind == ChangeKind.VERSION) Facts(c.name.trim()) else c.facts, picture = jpeg)
            ShareWorker.send(context, p.upc, if (c.listed == null) p.facts else null, ideas = mapOf(Fact.NEXT to c.barcode))
            Prefs.settle(settled(p.upc, Fact.NEXT, c.barcode))
        }
        if (jpeg != null) Prefs.settle("${p.upc}|${Facts.ideaId(jpeg)}")
        if (c.mine) {
            var q = if (c.kind == ChangeKind.NAME) p.renamed(c.name.trim()) else p
            if (c.kind == ChangeKind.NAME && !c.sameBarcode) q = q.copy(codes = "${q.codes} ${c.barcode}".trim())
            if (c.kind == ChangeKind.DETAIL) c.different.keys.let { d ->
                if (Fact.PARTS in d) q = q.copy(ingredients = c.parts)
                if (Fact.DIN in d) q = q.copy(din = c.din)
                // Never fewer in the package than are left.
                if (Fact.SIZE in d) q = q.copy(size = maxOf(c.facts.size ?: q.size, q.left), unit = c.unit)
            }
            Meds.save(q.copy(updatedAt = System.currentTimeMillis()), c.picture)
        }
        sent.value = true
    }

    /** What stands for one change in [Prefs.settle]. */
    fun settled(gtin: String, fact: Fact, value: String) = "$gtin|${Facts.ideaId(fact, value)}"

    /** The picture small enough for the list: firestore.rules takes 80 kB. */
    private suspend fun small(context: Context, file: File): ByteArray? = withContext(Dispatchers.IO) {
        val f = draftFile(context, "small")
        listOf(480 to 80, 400 to 70, 320 to 60, 240 to 50).firstNotNullOfOrNull { (side, quality) ->
            if (Pictures.saveJpeg({ file.inputStream() }, f, maxSide = side, quality = quality)) f.readBytes().takeIf { it.size <= 80_000 } else null
        }.also { f.delete() }
    }
}

/** What the list has of [gtin], or null while it isn't known. */
@Composable
private fun rememberListed(gtin: String, again: Boolean): Answer<Listed>? {
    val context = LocalContext.current
    val answer by produceState<Answer<Listed>?>(null, gtin) { value = if (Facts.shareable(gtin) && SharedList.canAsk(context)) SharedList.ask(gtin, again) else Answer.Unknown }
    return answer
}

/** A picture from the list. */
@Composable
private fun ListPicture(jpeg: ByteArray, modifier: Modifier) {
    val image = remember(jpeg) { runCatching { BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)?.asImageBitmap() }.getOrNull() }
    if (image != null) Image(image, null, modifier, contentScale = ContentScale.Crop) else MedImage(null, modifier)
}

/** "What changed?" for the product of package [id], and what others suggested for it. */
@Composable
fun SuggestScreen(id: String, onBack: () -> Unit, open: (Page) -> Unit) {
    val p = Meds.packages.collectAsStateWithLifecycle().value?.firstOrNull { it.id == id } ?: return
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val signedIn = Account.user.collectAsStateWithLifecycle().value != null
    val sent by Changes.sent.collectAsStateWithLifecycle()
    val answer = rememberListed(p.upc, again = true)
    val listed = (answer as? Answer.Found)?.value
    val ideas by produceState(emptyList<Idea>(), listed, signedIn) { value = if (listed == null) emptyList() else SharedList.ideas(p.upc, listed) }
    var agreed by remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(sent) {
        if (sent) {
            Haptics.play(context, Haptic.CONFIRM)
            snackbar.showSnackbar("Suggested. The list takes it once a second person agrees.")
            Changes.sent.value = false
        }
    }
    SettingsPage("Suggest a change", onBack, snackbar) {
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) { Product(p, listed, if (answer is Answer.Failed) "The MedicRx list can't be reached now" else null) }
        }
        if (!signedIn) {
            SettingsGroup("Sign in first") { tile { MedicRxSignIn(snackbar, toShare = true) } }
            Text("So each person counts once. Your name isn't shown.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 28.dp, vertical = 12.dp))
        } else {
            SettingsGroup("What changed?") {
                for (k in ChangeKind.entries) tile { SettingRow(k.icon, k.title, k.sub, onClick = { Changes.current.value = Change.of(p, k, listed); open(Page.Change) }, chevron = true) }
            }
            if (ideas.isNotEmpty()) SettingsGroup("Suggested so far") {
                for (i in ideas) tile {
                    val done = i.mine || i.id in agreed
                    Row(Modifier.padding(end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (i.picture != null) ListPicture(i.picture, Modifier.padding(start = 18.dp, top = 12.dp, bottom = 12.dp).size(56.dp).clip(RoundedCornerShape(14.dp)))
                        Box(Modifier.weight(1f)) {
                            val people = i.people + if (i.id in agreed && !i.mine) 1 else 0
                            SettingRow(R.drawable.ic_group, describe(i), "$people ${if (people == 1) "person says" else "people say"} so" + if (done) ", you too" else "")
                        }
                        if (!done) FilledTonalButton(onClick = tapped(Haptic.CONFIRM) {
                            agreed = agreed + i.id
                            ShareWorker.send(context, p.upc, ideas = if (i.picture == null) mapOf(i.fact to i.text) else emptyMap(), picture = i.picture)
                        }) { Text("Mine too") }
                    }
                }
            }
            Text(
                "Suggestions show as “suggested” until a second person with the same product agrees. Your name isn't shown.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 28.dp, vertical = 12.dp),
            )
        }
    }
}

private fun describe(i: Idea) = when (i.fact) {
    Fact.NAME -> "New name: ${i.text}"
    Fact.PICTURE -> "This is what it looks like"
    Fact.NEXT -> "New version, with barcode ${i.text}"
    Fact.DIN -> "DIN ${i.text}"
    Fact.SIZE -> "${i.text} in the package"
    Fact.PARTS -> Facts.of(mapOf(Fact.PARTS to i.text)).parts.joinToString(" + ")
}

/** The product as the list has it, or as the package here says while the list doesn't. */
@Composable
private fun RowScope.Product(p: MedPackage, listed: Listed?, note: String?) {
    val shape = Modifier.size(56.dp).clip(RoundedCornerShape(16.dp))
    if (listed?.picture != null) ListPicture(listed.picture, shape) else MedImage(Meds.picture(p), shape, targetPx = 200)
    Column(Modifier.weight(1f).padding(start = 16.dp)) {
        val f = listed?.facts ?: p.facts
        Text(f.name, style = MaterialTheme.typography.titleMedium)
        Text(
            note ?: (listOfNotNull(f.parts.joinToString(" + ").ifEmpty { null }, f.size?.let { Amounts.show(it, f.unit) }) + if (listed == null) "Not in the list yet" else "Checked by ${listed.checkedBy}").joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The change itself: a new name, picture, barcode or detail. Nothing is sent before Send. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChangeScreen(onClose: () -> Unit, onScan: () -> Unit) {
    val c = Changes.current.collectAsStateWithLifecycle().value
    if (c == null) { LaunchedEffect(Unit) { onClose() }; return }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val photos = rememberPhotos()
    val fitted = rememberFitted()
    var busy by remember { mutableStateOf(false) }
    var ingredient by rememberSaveable { mutableStateOf<Int?>(null) }
    fun edit(change: Change.() -> Change) = Changes.current.update { it?.change() }
    fun send() {
        if (busy || !c.canSend) return
        busy = true
        scope.launch { Changes.send(context.applicationContext, c); onClose() }
    }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(c.kind.page) }, navigationIcon = { TipIconButton(R.drawable.ic_close, "Close", onClose) },
            actions = { Button(onClick = tapped { send() }, enabled = c.canSend && !busy, modifier = Modifier.padding(end = 12.dp)) { Text("Send") } },
        )
    }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 12.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Head(if (c.listed != null) "Now in the list" else "Now on your package")
            Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Product(c.pack, c.listed, null) }
            }
            Head(if (c.kind == ChangeKind.VERSION) "What the new box says" else "What your box says")
            if (c.kind == ChangeKind.DETAIL) {
                Ingredients(c.parts, null, onEdit = { ingredient = it }) { i -> edit { copy(parts = parts.filterIndexed { n, _ -> n != i }) } }
                Pair({ m -> Field("In the package", c.size, { v -> edit { copy(size = v) } }, m, number = true, hint = "How many") }, { m -> UnitField(c.unit, m) { v -> edit { copy(unit = v) } } })
                Field("DIN", c.din, { v -> edit { copy(din = v.filter { it in '0'..'9' }.take(8)) } }, Modifier.fillMaxWidth(), icon = R.drawable.ic_tag, hint = "8 digits, on the box", number = true,
                    problem = "A DIN has 8 digits".takeIf { c.din.isNotEmpty() && c.din.length != 8 })
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    MedImage(c.picture, Modifier.size(74.dp).clip(RoundedCornerShape(18.dp)), targetPx = 240, placeholder = R.drawable.ic_add_photo_alternate)
                    if (c.kind == ChangeKind.LOOK) Text("A picture of the new box or label", style = MaterialTheme.typography.bodyLarge)
                    else Field("New name", c.name, { v -> edit { copy(name = v.take(120)) } }, Modifier.weight(1f), note = "As it's printed on the box", words = true)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = tapped { photos.take() }, modifier = Modifier.weight(1f)) { MaterialIcon(R.drawable.ic_photo_camera, null, Modifier.padding(end = 8.dp).size(20.dp)); Text("Take a picture", maxLines = 1) }
                    FilledTonalButton(onClick = tapped { photos.choose() }, modifier = Modifier.weight(1f)) { MaterialIcon(R.drawable.ic_photo_library, null, Modifier.padding(end = 8.dp).size(20.dp)); Text("Pick one", maxLines = 1) }
                }
                photos.problem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp)) }
                Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                    SettingRow(R.drawable.ic_lock, "Only the box, please", "Others can see this picture. No pharmacy label, name or address in it.")
                }
            }
            val rows = buildList<@Composable () -> Unit> {
                if (c.kind == ChangeKind.NAME) add { SettingRow(R.drawable.ic_qr_code_scanner, "The barcode is the same", "Off: scan the new one, and both find this product", checked = c.sameBarcode, onChecked = { v -> edit { copy(sameBarcode = v) } }) }
                if (c.kind != ChangeKind.VERSION) add { SettingRow(R.drawable.ic_medication, "Change my package too", "Its count and history stay", checked = c.mine, onChecked = { v -> edit { copy(mine = v) } }) }
            }
            if (!c.sameBarcode) Field(
                "The new barcode", c.barcode, { v -> edit { copy(barcode = v.filter { it in '0'..'9' }.take(14)) } }, Modifier.fillMaxWidth(), icon = R.drawable.ic_qr_code_scanner, number = true,
                note = "All its digits, also the small ones at the ends", problem = when { c.barcode.length < 12 || c.barcodeOk -> null; c.barcode == c.pack.upc -> "That's the old one"; else -> "Not a product's barcode number" },
                end = { FilledTonalButton(onClick = tapped(onClick = onScan), modifier = Modifier.padding(end = 8.dp), contentPadding = PaddingValues(horizontal = 14.dp)) { Text("Scan it") } },
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                rows.forEachIndexed { i, r -> Surface(shape = io.github.stephenjoy98.common.settings.tileShape(i, rows.size, 24.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) { r() } }
            }
        }
    }
    photos.picture?.let { bmp ->
        PictureCropSheet(bmp, photos.forget, onUse = fitted::save, onDone = { fitted.used { f -> edit { copy(picture = f) } }; photos.forget() }, words = SQUARE)
    }
    ingredient?.let { at ->
        IngredientDialog(c.parts.getOrNull(at), { ingredient = null }) { v ->
            ingredient = null
            edit { copy(parts = if (at in parts.indices) parts.mapIndexed { n, old -> if (n == at) v else old } else parts + v) }
        }
    }
}

@Composable
private fun Head(text: String) = Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, top = 10.dp))

/** On a package's page: its product has a new name, look or version by now. Nothing changes until the person says so. */
@Composable
fun ChangedCard(p: MedPackage) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listed = (rememberListed(p.upc, again = false) as? Answer.Found)?.value ?: return
    // Read again after each answer.
    var answers by remember { mutableIntStateOf(0) }
    val (name, picture, next) = remember(listed, p.name, answers) {
        val name = listed.facts.name.takeIf { (listed.agreed[Fact.NAME] ?: 0) >= 2 && Facts.plain(Fact.NAME, it) != Facts.plain(Fact.NAME, p.name) && !Prefs.isSettled(Changes.settled(p.upc, Fact.NAME, it)) }
        val picture = listed.picture?.takeIf { (listed.agreed[Fact.PICTURE] ?: 0) >= 2 && !Prefs.isSettled("${p.upc}|${Facts.ideaId(it)}") }
        val next = listed.next?.takeIf { !p.hasCode(it) && !Prefs.isSettled(Changes.settled(p.upc, Fact.NEXT, it)) }
        Triple(name, picture, next)
    }
    if (name == null && picture == null && next == null) return
    val change = name != null || picture != null
    val newer = if (change || next == null) null else (rememberListed(next, again = false) as? Answer.Found)?.value

    fun answer(use: Boolean) {
        if (change) {
            name?.let { Prefs.settle(Changes.settled(p.upc, Fact.NAME, it)) }
            picture?.let { Prefs.settle("${p.upc}|${Facts.ideaId(it)}") }
            scope.launch {
                val file = picture?.takeIf { use }?.let { jpeg ->
                    withContext(Dispatchers.IO) { draftFile(context, "listed").takeIf { f -> runCatching { Pictures.saveJpeg({ ByteArrayInputStream(jpeg) }, f, maxSide = 800) }.getOrDefault(false) } }
                }
                // Kept under the old name, it's still found by the new one.
                val q = if (name == null) p else if (use) p.renamed(name) else p.renamed(name).renamed(p.name)
                Meds.save(q.copy(updatedAt = System.currentTimeMillis()), file)
            }
        } else next?.let { Prefs.settle(Changes.settled(p.upc, Fact.NEXT, it)) }
        answers++
    }

    val people = listOfNotNull(Fact.NAME.takeIf { name != null }, Fact.PICTURE.takeIf { picture != null }, Fact.NEXT.takeIf { !change }).maxOf { listed.agreed[it] ?: 2 }
    Surface(
        shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer, border = BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val shown = if (change) picture else newer?.picture
                if (shown != null) ListPicture(shown, Modifier.padding(end = 14.dp).size(56.dp).clip(RoundedCornerShape(16.dp)))
                Column {
                    Text(
                        when { name != null -> "Now called $name"; change -> "It looks different now"; newer != null -> "There's a new version: ${newer.facts.name}"; else -> "There's a new version" },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    val what = when { name != null && picture != null -> "New name and box"; name != null -> "New name"; change -> "New box"; else -> "Barcode $next" }
                    Text("$what · $people people agree", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (change) {
                    FilledTonalButton(onClick = tapped { answer(false) }, modifier = Modifier.weight(1f)) { Text("Keep the old one", maxLines = 1) }
                    Button(onClick = tapped(Haptic.CONFIRM) { answer(true) }, modifier = Modifier.weight(1f)) { Text("Use the new one", maxLines = 1) }
                } else FilledTonalButton(onClick = tapped { answer(false) }, modifier = Modifier.fillMaxWidth()) { Text("Got it") }
            }
        }
    }
}

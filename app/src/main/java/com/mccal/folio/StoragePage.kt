package com.mccal.folio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.provider.Settings
import android.text.format.Formatter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The result of the first read: [snapshot] is null when Android would not say. */
internal class StorageLoad(val snapshot: StorageSnapshot?)

/** The rough widths of the five app rows' shapes while their sizes are measured, so the list does not look like a table. */
private val MEASURING_WIDTHS = listOf(.46f, .38f, .42f, .30f, .34f)

/**
 * Settings > General > Storage. Real numbers from Android, read off the main thread in two steps (the phone, then the
 * slower app sizes), and a plain "Unavailable" for anything Android would not tell us. Nothing here deletes or moves a
 * file: every row opens one of Android's own screens.
 */
@Composable
internal fun StoragePage() {
    val context = LocalContext.current
    val internalLabel = stringResource(R.string.storage_this_phone)
    val removableLabel = stringResource(R.string.storage_removable)
    var refresh by remember { mutableIntStateOf(0) }

    // Read again when the person comes back (from Usage Access, say) and when a drive is attached or removed.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, context) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refresh++ }
        lifecycle.addObserver(observer)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) { refresh++ }
        }
        val filter = IntentFilter().apply {
            listOf(Intent.ACTION_MEDIA_MOUNTED, Intent.ACTION_MEDIA_UNMOUNTED, Intent.ACTION_MEDIA_EJECT,
                Intent.ACTION_MEDIA_REMOVED, Intent.ACTION_MEDIA_BAD_REMOVAL).forEach(::addAction)
            addDataScheme("file")
        }
        val registered = runCatching { context.registerReceiver(receiver, filter) }.isSuccess
        onDispose {
            lifecycle.removeObserver(observer)
            if (registered) runCatching { context.unregisterReceiver(receiver) }
        }
    }

    val load by produceState<StorageLoad?>(null, refresh) {
        value = StorageLoad(withContext(Dispatchers.IO) {
            runCatching { StorageProbe.read(context, internalLabel, removableLabel) }.getOrNull()
        })
    }
    // The second step. A new read keeps the sizes on screen until it finishes, so coming back does not empty the list.
    val allowed = load?.snapshot?.appSizesAllowed == true
    val apps by produceState<List<AppSize>?>(null, refresh, allowed) {
        value = if (!allowed) null
        else withContext(Dispatchers.IO) { runCatching { StorageProbe.appSizes(context) }.getOrDefault(emptyList()) }
    }
    val hasCleanupScreen = remember(context) { StorageActions.hasCleanupScreen(context) }
    StorageContent(load, apps, hasCleanupScreen)
}

/** The page for one moment of the reads: [load] is null while the phone is read, [apps] while app sizes are measured. */
@Composable
internal fun StorageContent(load: StorageLoad?, apps: List<AppSize>?, hasCleanupScreen: Boolean) {
    val data = load?.snapshot
    if (load != null && data == null) {
        SettingsCard(null) {
            StorageValueRow(stringResource(R.string.storage_this_phone), stringResource(R.string.unavailable))
            CardNote(stringResource(R.string.storage_unavailable_note))
        }
        ManageCard(hasCleanupScreen)
    } else {
        // While Android is asked, the phone's card keeps its shape with an empty bar, so the page does not jump when
        // the numbers arrive; the bar then grows from empty.
        val internal = data?.internal ?: VolumeInfo("internal", stringResource(R.string.storage_this_phone), null, null,
            removable = false, primary = true, mounted = true)
        SettingsCard(null) {
            VolumeSummary(internal, reading = data == null)
            if (internal.nearlyFull) CardNote(stringResource(R.string.storage_nearly_full))
        }
        // Nearly full: the screens that free space come right under the phone, not after the app list.
        if (internal.nearlyFull) ManageCard(hasCleanupScreen)
        if (data != null) {
            if (data.destinations.isNotEmpty()) SettingsCard(stringResource(R.string.storage_removable)) {
                data.destinations.forEach { VolumeSummary(it) }
            }
            AppsSection(appsCard(data.appSizesAllowed, apps), apps.orEmpty())
        }
        if (!internal.nearlyFull) ManageCard(hasCleanupScreen)
    }
}

@Composable
private fun AppsSection(card: AppsCard, apps: List<AppSize>) {
    val context = LocalContext.current
    SettingsCard(stringResource(R.string.apps)) {
        when (card) {
            AppsCard.ShowAppSizes -> {
                IosNavRow(stringResource(R.string.storage_show_app_sizes), null,
                    { runCatching { context.startActivity(Suggestions.usageAccessIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
                    "storage-app-sizes-row")
                CardNote(stringResource(R.string.storage_app_sizes_note))
            }
            AppsCard.Measuring -> {
                MEASURING_WIDTHS.forEach { AppPlaceholderRow(it) }
                CardNote(stringResource(R.string.storage_measuring_apps))
            }
            AppsCard.NoneReported -> Row(Modifier.fillMaxWidth().heightIn(min = FolioRow.NAV.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.storage_no_app_sizes), color = Color.White.copy(alpha = .55f), fontSize = FolioType.BODY.sp)
            }
            AppsCard.Biggest -> {
                // Each app opens Android's App info, where clearing or uninstalling it is the person's own choice.
                apps.forEach { app ->
                    val unavailable = stringResource(R.string.app_is_unavailable, app.label)
                    IosNavRow(app.label, Formatter.formatFileSize(context, app.bytes), {
                        if (!openAppInfo(context, app.packageName)) IslandEvents.notice(context, unavailable)
                    }, "storage-app-${app.packageName}")
                }
                CardNote(stringResource(R.string.storage_measured_by_android))
            }
        }
    }
}

/** Android's App info for [packageName]; false when the phone would not open it (the app was just removed, say). */
private fun openAppInfo(context: Context, packageName: String): Boolean = runCatching {
    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}.isSuccess

/** The shape of an app row while its size is measured. Still: nothing shimmers or loops. */
@Composable
private fun AppPlaceholderRow(width: Float) {
    val line = with(LocalDensity.current) { (FolioType.BODY * .6f).sp.toDp() }
    val shape = Color.White.copy(alpha = .15f)
    Row(Modifier.fillMaxWidth().heightIn(min = FolioRow.NAV.dp).clearAndSetSemantics {}, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { Box(Modifier.fillMaxWidth(width).height(line).clip(CircleShape).background(shape)) }
        Box(Modifier.width(56.dp).height(line).clip(CircleShape).background(shape))
    }
}

/** Android's own screens; on a phone with no cleanup screen, one row instead of two that open the same place. */
@Composable
private fun ManageCard(hasCleanupScreen: Boolean) {
    SettingsCard(stringResource(R.string.storage_manage)) {
        StorageActions.manageRows(hasCleanupScreen).forEach { StorageActionRow(it) }
    }
}

/** A volume's name, "X of Y used", a bar and "Z available", read by TalkBack as one sentence. */
@Composable
private fun VolumeSummary(volume: VolumeInfo, reading: Boolean = false) {
    val context = LocalContext.current
    val total = volume.totalBytes
    val used = volume.usedBytes
    val free = volume.freeBytes
    val unavailable = stringResource(R.string.unavailable)
    val usedText = when {
        reading -> stringResource(R.string.storage_reading)
        used != null && total != null -> stringResource(R.string.storage_used_of, Formatter.formatFileSize(context, used), Formatter.formatFileSize(context, total))
        else -> unavailable
    }
    // While reading, a blank line keeps the card's height.
    val freeText = when {
        reading -> " "
        free != null && used != null -> stringResource(R.string.storage_available, Formatter.formatFileSize(context, free))
        else -> unavailable
    }
    val fraction = volume.usedFraction
    val shown by animateFloatAsState(fraction ?: 0f,
        if (LocalReduceMotion.current) snap() else FolioMotion.spring(FolioMotion.Settle), label = "storage-bar")
    val sentence = if (reading) "${volume.label}, $usedText" else stringResource(R.string.storage_row_description, volume.label, usedText, freeText)
    // Nearly full turns the bar amber, a status color that never follows the accent.
    val fill = if (volume.nearlyFull) FolioColors.Warning else LocalAccent.current.fill
    Column(Modifier.fillMaxWidth().padding(vertical = FolioSpace.SMALL.dp).clearAndSetSemantics { contentDescription = sentence }) {
        Text(volume.label, color = Color.White, fontSize = FolioType.BODY.sp)
        Text(usedText, color = Color.White.copy(alpha = .55f), fontSize = FolioType.BODY.sp)
        Box(Modifier.padding(vertical = FolioSpace.SNUG.dp).fillMaxWidth().height(8.dp).clip(CircleShape)
            .background(Color.White.copy(alpha = .15f)).testTag("storage-bar-${volume.id}")) {
            if (fraction != null) Box(Modifier.fillMaxWidth(shown).fillMaxHeight().background(fill))
        }
        Text(freeText, color = Color.White.copy(alpha = .55f), fontSize = FolioType.BODY.sp)
    }
}

/** A label with its value on the right, read as one sentence. */
@Composable
private fun StorageValueRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().heightIn(min = FolioRow.NAV.dp).semantics(mergeDescendants = true) { contentDescription = "$label, $value" },
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontSize = FolioType.BODY.sp, modifier = Modifier.weight(1f))
        Text(value, color = Color.White.copy(alpha = .55f), fontSize = FolioType.BODY.sp)
    }
}

/** A row that opens one of Android's screens; if the phone has none, a calm notice instead of a crash. */
@Composable
private fun StorageActionRow(action: StorageAction) {
    val context = LocalContext.current
    val (title, tag) = when (action) {
        StorageAction.FreeUpSpace -> R.string.storage_free_up_space to "storage-free-up"
        StorageAction.StorageSettings -> R.string.storage_settings to "storage-settings"
        StorageAction.Files -> R.string.storage_files to "storage-files"
        StorageAction.Downloads -> R.string.storage_downloads to "storage-downloads"
    }
    val name = stringResource(title)
    val missing = stringResource(R.string.storage_action_unavailable, name)
    IosNavRow(name, null, {
        if (StorageActions.launch(action, StorageActions.starter(context)) is StorageLaunch.Unavailable) IslandEvents.notice(context, missing)
    }, tag)
}

package com.mccal.folio

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.draw.alpha
import kotlinx.coroutines.delay
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * The note for a phone maker whose phones need one more step before `pm grant` works, or null. Only makers known to need it
 * are listed: Xiaomi, Redmi and POCO phones keep a second switch, "USB debugging (Security settings)", under Developer options.
 */
internal fun adbMakerNote(manufacturer: String, brand: String = manufacturer): Int? =
    if (listOf(manufacturer, brand).any { it.lowercase() in XIAOMI_MAKERS }) R.string.adb_note_xiaomi else null

private val XIAOMI_MAKERS = setOf("xiaomi", "redmi", "poco")

/**
 * What goes under an adb command in a guide: a Copy button that says "Copied" to a screen reader and on screen (a polite live
 * region, no toast), and the note for this phone's maker where one is known. The command's own result stays the page's to read.
 */
@Composable
internal fun AdbCommandExtras(command: String, copyLabel: String, tag: String) {
    val context = LocalContext.current
    var copied by remember(command) { mutableStateOf(false) }
    var copies by remember(command) { mutableIntStateOf(0) }
    CardAction(copyLabel, Modifier.fillMaxWidth().testTag(tag), onClick = {
        context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("Folio command", command))
        copies++
    })
    // Cleared after a moment, and cleared first on a second tap, so each copy changes the text and is announced again.
    LaunchedEffect(copies) {
        if (copies == 0) return@LaunchedEffect
        copied = false
        delay(60)
        copied = true
        delay(2_000)
        copied = false
    }
    // Always composed, so the live region exists before its text arrives and the change is announced. From Android 13 the system
    // shows its own "copied" confirmation, so the words are only spoken there, not drawn a second time.
    Text(if (copied) stringResource(R.string.adb_copied) else "", style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.then(if (android.os.Build.VERSION.SDK_INT >= 33) Modifier.alpha(0f) else Modifier)
            .semantics { liveRegion = LiveRegionMode.Polite }.testTag("$tag-copied"))
    adbMakerNote(android.os.Build.MANUFACTURER, android.os.Build.BRAND)?.let { CardNote(stringResource(it), Modifier.testTag("$tag-maker")) }
}

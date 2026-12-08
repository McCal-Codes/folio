package com.mccal.folio

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The one empty, failed or waiting state: an optional [icon] and [title], a [message], and an optional [action] (a button the caller
 * draws, so it keeps the look of the surface it sits on). Text is centered and capped in lines so large text cannot push it off a cover screen.
 */
@Composable
internal fun FolioEmptyState(
    message: String,
    modifier: Modifier = Modifier,
    title: String? = null,
    icon: ImageVector? = null,
    primary: Color = Color.White,
    secondary: Color = Color.White.copy(alpha = .75f),
    action: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(FolioSpace.COMPACT.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally) {
        if (icon != null) Icon(icon, null, tint = secondary, modifier = Modifier.size(28.dp))
        if (title != null) Text(title, color = primary, fontSize = FolioType.SUBHEAD.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
            maxLines = 3, overflow = TextOverflow.Ellipsis)
        Text(message, color = secondary, fontSize = FolioType.FOOTNOTE.sp, textAlign = TextAlign.Center, maxLines = 5, overflow = TextOverflow.Ellipsis)
        if (action != null) { Spacer(Modifier.height(FolioSpace.TINY.dp)); action() }
    }
}

/**
 * Starts [intent] for a link or screen; when no app handles it, says so in a short message instead of doing nothing.
 * Returns whether something opened. [onMissing] is replaceable so a test can see the path without a phone.
 */
internal fun startOrExplain(context: Context, intent: Intent, onMissing: (Context) -> Unit = ::toastNoAppForLink): Boolean {
    val opened = runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    if (!opened) onMissing(context)
    return opened
}

internal fun toastNoAppForLink(context: Context) {
    Toast.makeText(context, R.string.no_app_can_open_this_link, Toast.LENGTH_SHORT).show()
}

/** The page of Android's settings for this app, where a permission that can no longer be asked for is turned on by hand. */
internal fun appDetailsIntent(context: Context): Intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))

/** What the App Library's empty list says: the apps are still loading, they could not be loaded, or nothing matches. */
internal enum class LibraryEmpty { LOADING, FAILED, NONE }

internal fun libraryEmptyKind(loading: Boolean, error: String?, appCount: Int): LibraryEmpty = when {
    loading -> LibraryEmpty.LOADING
    error != null && appCount == 0 -> LibraryEmpty.FAILED
    else -> LibraryEmpty.NONE
}

/** Every source answered with a failure and none has a list to show: the Market's lists are blank because nothing is reachable. */
internal fun marketAllUnreachable(statuses: List<SourceStatus>): Boolean =
    statuses.isNotEmpty() && statuses.all { it.failure != null && it.snapshot == null && !it.refreshing }

/**
 * Asks for [permission]; once Android has stopped showing its dialog ("Don't ask again", or two refusals) the next tap opens this app's
 * page in Android's settings instead of doing nothing. [onResult] gets each answer.
 */
@Composable
internal fun rememberPermissionAsker(permission: String, onResult: (Boolean) -> Unit = {}): () -> Unit {
    val context = androidx.compose.ui.platform.LocalContext.current
    var blocked by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted ->
        blocked = !granted && context.asActivity()?.shouldShowRequestPermissionRationale(permission) == false
        onResult(granted)
    }
    return { if (blocked) startOrExplain(context, appDetailsIntent(context)) else launcher.launch(permission) }
}

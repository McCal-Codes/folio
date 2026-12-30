package com.mccal.folio

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource

/**
 * Optional screenshots for an emailed or shared report. The system photo picker hands Folio only the pictures the person
 * chooses (no storage permission), they travel as attachments of the same message, and nothing is read or kept by Folio.
 */
private const val MAX_SCREENSHOTS = 3

/**
 * [inCard]: inside a Settings card (Advanced's diagnostics), where the rows around it are [CardAction]s. A Material button there
 * sat further in, in smaller text, than the rows above and below it (beta 10 RC, the Fold's inner and cover screens). A dialog
 * keeps its buttons.
 */
@Composable
internal fun ReportAttach(picked: List<Uri>, inCard: Boolean = false, onPicked: (List<Uri>) -> Unit) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_SCREENSHOTS)) { onPicked(it) }
    val attach = if (picked.isEmpty()) stringResource(R.string.attach_screenshots) else stringResource(R.string.screenshots_attached, picked.size)
    val launch = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    val note = stringResource(R.string.attach_screenshots_note)
    if (inCard) {
        CardAction(attach, Modifier.fillMaxWidth().testTag("report-attach"), onClick = launch)
        if (picked.isNotEmpty()) CardAction(stringResource(R.string.remove_attached_screenshots),
            Modifier.fillMaxWidth().testTag("report-attach-remove"), onClick = { onPicked(emptyList()) })
        CardNote(note)
        return
    }
    Column {
        TextButton(onClick = launch, modifier = Modifier.testTag("report-attach")) { Text(attach) }
        if (picked.isNotEmpty()) TextButton(onClick = { onPicked(emptyList()) }, modifier = Modifier.testTag("report-attach-remove")) {
            Text(stringResource(R.string.remove_attached_screenshots))
        }
        Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

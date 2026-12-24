package com.mccal.folio

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

@Composable
internal fun LayoutRestorePreview(preview: LayoutImportPreview, onRestore: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(onDismissRequest = onCancel, modifier = Modifier.testTag("layout-restore-preview"),
        title = { Text(stringResource(R.string.review_restored_layout)) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(FolioSpace.COMPACT.dp)) {
                // A named style replaces the alert's own, color and all, and leaves the text black on the dark card.
                val small = MaterialTheme.typography.bodySmall.copy(color = LocalTextStyle.current.color)
                Text(listOf(
                    pluralStringResource(R.plurals.restore_apps, preview.appCount, preview.appCount),
                    pluralStringResource(R.plurals.restore_folders, preview.folderCount, preview.folderCount),
                    pluralStringResource(R.plurals.restore_widgets, preview.widgetCount, preview.widgetCount),
                ).joinToString(" · "))
                if (preview.layout.leadingSlots.any { it != null } || preview.layout.widgetPlacements.any { it.page == -1 })
                    Text(stringResource(R.string.includes_your_unfolded_only_page), style = small)
                if (!preview.fromNova) Text(stringResource(R.string.this_also_restores_icon_layout_labels_se))
                val setup = preview.setup
                if (setup != null) {
                    Text(stringResource(R.string.restore_includes_settings))
                    // A file from someone else could send every web search elsewhere, so where they would go is said.
                    restoredSearchHost(setup)?.let { host ->
                        Text(stringResource(R.string.restore_search_goes_to, host), color = MaterialTheme.colorScheme.error)
                    }
                    Text(stringResource(when {
                        setup.photo != null -> R.string.restore_includes_photo
                        setup.wallpaper != null -> R.string.restore_includes_wallpaper
                        else -> R.string.restore_photo_not_in_backup
                    }), style = small)
                    if (setup.sources.isNotEmpty()) Text(pluralStringResource(R.plurals.restore_includes_sources, setup.sources.size, setup.sources.size),
                        style = small)
                } else if (!preview.fromNova) Text(stringResource(if (preview.setupFromNewerFolio) R.string.restore_settings_from_newer_folio
                    else R.string.your_selected_launcher_background_photo), style = small)
                if (preview.missingApps.isNotEmpty()) {
                    Text(stringResource(R.string.unavailable_apps_1, preview.missingApps.size), style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.error)
                    preview.missingApps.forEach { saved ->
                        val label = saved.substringAfterLast('(').removeSuffix(")").takeIf { it.isNotBlank() } ?: stringResource(R.string.unavailable_app)
                        Text(stringResource(R.string.its_saved_position_will_stay_empty_1, label))
                    }
                }
                if (preview.profileIssues.isNotEmpty()) {
                    Text(stringResource(R.string.profile_attention), style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.error)
                    preview.profileIssues.forEach { Text("• $it") }
                }
                val reconnect = preview.layout.widgetPlacements.count { it.id == NEEDS_BINDING_WIDGET }
                if (reconnect > 0) Text(pluralStringResource(R.plurals.widgets_keep_their_saved_space, reconnect, reconnect))
                if (preview.skippedWidgets > 0) Text(pluralStringResource(R.plurals.restore_widgets_skipped, preview.skippedWidgets, preview.skippedWidgets))
                if (preview.packageCount > 0)
                    Text(pluralStringResource(R.plurals.packages_replace_what_this_phone_has, preview.packageCount, preview.packageCount))
                if (preview.fromNova) {
                    if (preview.leftOutOnImport > 0) Text(pluralStringResource(R.plurals.nova_items_left_out, preview.leftOutOnImport, preview.leftOutOnImport))
                    // The ones with a name in Nova; a duplicate of an app already on Home isn't named.
                    preview.leftOutNamesOnImport.forEach { Text("• $it") }
                    Text(stringResource(R.string.nova_settings_stay_in_nova), style = small)
                }
                Text(stringResource(R.string.nothing_changes_until_you_choose_restore), style = small)
            }
        }, confirmButton = { TextButton(onClick = onRestore, modifier = Modifier.testTag("layout-restore-apply")) { Text(stringResource(R.string.restore)) } },
        dismissButton = { TextButton(onClick = onCancel, modifier = Modifier.testTag("layout-restore-cancel")) { Text(stringResource(R.string.cancel)) } })
}

/** The host a restored custom search engine sends searches to, or null when the backup keeps a preset engine. */
internal fun restoredSearchHost(setup: SetupSection): String? {
    if (setup.state.optString("searchEngine") != CUSTOM_SEARCH) return null
    val url = customSearchUrl(setup.state.optString("searchCustomUrl"), "folio") ?: return null
    return android.net.Uri.parse(url).host?.takeIf { it.isNotBlank() } ?: url.take(60)
}

package com.mccal.folio

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Settings › Search & App Library › Categories ([FeatureGate.LIBRARY_REVAMP]): how the tiles are sorted, each category's name, place
 * and Hide switch, and Reset. Places change with Move Up and Move Down buttons, which a screen reader reaches like any button; Settings
 * has no drag-to-reorder list to follow, so there is no drag here. Moving one puts the tiles in Custom order. Suggestions and Recently
 * Added can be hidden but not renamed or moved; Other is always last.
 */
@Composable
internal fun LibraryCategoriesPage(organization: LibraryOrganization, model: LauncherModel) {
    var renaming by remember { mutableStateOf<LibraryCategory?>(null) }
    var askReset by remember { mutableStateOf(false) }
    val title = { c: LibraryCategory -> organization.prefs(c).name }
    Column(verticalArrangement = Arrangement.spacedBy(FolioSpace.LARGE.dp)) {
        SettingsCard(stringResource(R.string.library_sort)) {
            listOf(LibrarySort.MOST_APPS to R.string.library_sort_most_apps, LibrarySort.A_TO_Z to R.string.library_sort_a_to_z,
                LibrarySort.CUSTOM to R.string.library_sort_custom).forEach { (sort, label) ->
                val selected = organization.sort == sort
                Row(Modifier.fillMaxWidth().heightIn(min = FolioTouch.MIN.dp).selectable(selected, role = Role.RadioButton) { model.setLibrarySort(sort) }
                    .padding(vertical = FolioSpace.SNUG.dp).testTag("library-sort-${sort.name.lowercase()}"), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(label), Modifier.weight(1f), fontSize = FolioType.BODY.sp)
                    if (selected) Icon(Icons.Rounded.Check, null, tint = LocalAccent.current.ink, modifier = Modifier.size(20.dp))
                }
            }
        }
        SettingsCard(stringResource(R.string.library_categories)) {
            // What the switches mean, said before the rows: on shows the category's tile.
            CardNote(stringResource(R.string.library_categories_show_note))
            val order = LibraryOrganizer.pageOrder(organization)
            val movable = order.filter(LibraryOrganizer::movable)
            order.forEach { category ->
                val name = title(category) ?: stringResource(category.title)
                Row(Modifier.fillMaxWidth().heightIn(min = FolioTouch.MIN.dp).testTag("library-category-row-${category.name.lowercase()}"),
                    verticalAlignment = Alignment.CenterVertically) {
                    // Tap the name, with its pencil, to rename it; a long name or large text wraps rather than being cut.
                    Row(Modifier.weight(1f).heightIn(min = FolioTouch.MIN.dp).then(if (LibraryOrganizer.renamable(category))
                        Modifier.clickable(role = Role.Button, onClickLabel = stringResource(R.string.library_rename_category)) { renaming = category } else Modifier)
                        .padding(vertical = FolioSpace.SNUG.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(name, Modifier.weight(1f, fill = false), fontSize = FolioType.BODY.sp)
                        if (LibraryOrganizer.renamable(category)) Icon(Icons.Rounded.Edit, null, tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = FolioSpace.SNUG.dp).size(16.dp))
                    }
                    if (LibraryOrganizer.movable(category)) {
                        val at = movable.indexOf(category)
                        IconButton({ model.moveLibraryCategory(category, -1) }, enabled = at > 0, modifier = Modifier.testTag("library-category-up-${category.name.lowercase()}")) {
                            Icon(Icons.Rounded.KeyboardArrowUp, stringResource(R.string.move_up))
                        }
                        IconButton({ model.moveLibraryCategory(category, 1) }, enabled = at < movable.lastIndex, modifier = Modifier.testTag("library-category-down-${category.name.lowercase()}")) {
                            Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.move_down))
                        }
                    }
                    val showLabel = stringResource(R.string.library_show_category, name)
                    Switch(!organization.prefs(category).hidden, { model.setLibraryCategoryHidden(category, !it) },
                        Modifier.padding(start = FolioSpace.SMALL.dp).semantics { contentDescription = showLabel }.testTag("library-category-show-${category.name.lowercase()}"))
                }
            }
            CardNote(stringResource(R.string.library_categories_note))
        }
        SettingsCard(null) {
            IosActionRow(stringResource(R.string.library_reset_categories), "library-reset-categories", destructive = true) { askReset = true }
        }
    }
    renaming?.let { category ->
        RenameCategoryAlert(stringResource(category.title), title(category).orEmpty(), onDismiss = { renaming = null }) {
            model.renameLibraryCategory(category, it); renaming = null
        }
    }
    if (askReset) AlertDialog(onDismissRequest = { askReset = false },
        title = { Text(stringResource(R.string.library_reset_categories)) },
        text = { Text(stringResource(R.string.library_reset_categories_note)) },
        confirmButton = { TextButton({ model.resetLibraryOrganization(); askReset = false }, Modifier.testTag("library-reset-confirm")) { Text(stringResource(R.string.library_reset)) } },
        dismissButton = { TextButton({ askReset = false }) { Text(stringResource(R.string.cancel)) } })
}

/** Rename a category, in the same alert as Rename App: an empty field puts Folio's name back. */
@Composable
private fun RenameCategoryAlert(defaultName: String, current: String, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    var name by remember { mutableStateOf(current) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val ink = Color.White
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.library_rename_category)) },
        text = {
            Column {
                Text(stringResource(R.string.leave_it_empty_to_use_s_again, defaultName), fontSize = FolioType.FOOTNOTE.sp)
                androidx.compose.foundation.text.BasicTextField(name, { name = it.take(LibraryOrganizer.MAX_NAME) },
                    Modifier.padding(top = FolioSpace.MEDIUM.dp).fillMaxWidth().clip(RoundedCornerShape(FolioRadius.CONTROL.dp))
                        .background(ink.copy(alpha = .08f)).padding(horizontal = FolioSpace.COMPACT.dp, vertical = FolioSpace.COMPACT.dp)
                        .focusRequester(focus).testTag("category-name"),
                    singleLine = true, textStyle = androidx.compose.ui.text.TextStyle(color = ink, fontSize = FolioType.BODY.sp),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(ink),
                    decorationBox = { field ->
                        Box {
                            if (name.isEmpty()) Text(defaultName, color = ink.copy(alpha = .4f), fontSize = FolioType.BODY.sp)
                            field()
                        }
                    },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { onRename(name) }))
            }
        },
        confirmButton = { TextButton(onClick = { onRename(name) }) { Text(stringResource(R.string.done)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}

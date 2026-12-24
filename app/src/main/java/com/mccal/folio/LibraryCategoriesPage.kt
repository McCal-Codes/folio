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
            val measurer = androidx.compose.ui.text.rememberTextMeasurer()
            val nameStyle = androidx.compose.material3.LocalTextStyle.current.merge(androidx.compose.ui.text.TextStyle(fontSize = FolioType.BODY.sp))
            val density = androidx.compose.ui.platform.LocalDensity.current
            order.forEach { category ->
                val name = title(category) ?: stringResource(category.title)
                val renamable = LibraryOrganizer.renamable(category)
                val canMove = LibraryOrganizer.movable(category)
                // Tap the name, with its pencil, to rename it; the whole name row is its touch target, at least FolioTouch.MIN tall.
                val nameRow: @Composable (Modifier) -> Unit = { modifier ->
                    Row(modifier.heightIn(min = FolioTouch.MIN.dp).then(if (renamable)
                        Modifier.clickable(role = Role.Button, onClickLabel = stringResource(R.string.library_rename_category)) { renaming = category } else Modifier)
                        .padding(vertical = FolioSpace.SNUG.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(name, Modifier.weight(1f, fill = false), fontSize = FolioType.BODY.sp)
                        if (renamable) Icon(Icons.Rounded.Edit, null, tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = FolioSpace.SNUG.dp).size(PENCIL_DP.dp))
                    }
                }
                val controls: @Composable () -> Unit = {
                    if (canMove) {
                        val at = movable.indexOf(category)
                        // Each arrow is a full FolioTouch.MIN square at every text size.
                        IconButton({ model.moveLibraryCategory(category, -1) }, enabled = at > 0, modifier = Modifier.size(FolioTouch.MIN.dp).testTag("library-category-up-${category.name.lowercase()}")) {
                            Icon(Icons.Rounded.KeyboardArrowUp, stringResource(R.string.move_up))
                        }
                        IconButton({ model.moveLibraryCategory(category, 1) }, enabled = at < movable.lastIndex, modifier = Modifier.size(FolioTouch.MIN.dp).testTag("library-category-down-${category.name.lowercase()}")) {
                            Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.move_down))
                        }
                    }
                    val showLabel = stringResource(R.string.library_show_category, name)
                    IosSwitch(!organization.prefs(category).hidden, { model.setLibraryCategoryHidden(category, !it) },
                        Modifier.padding(start = FolioSpace.SMALL.dp).semantics { contentDescription = showLabel }.testTag("library-category-show-${category.name.lowercase()}"))
                }
                BoxWithConstraints(Modifier.fillMaxWidth().testTag("library-category-row-${category.name.lowercase()}")) {
                    // The room the name has beside its controls; when its widest word does not fit there, or it would take more than
                    // two lines (large text), the controls go on a line of their own under it and the name gets the row's full width.
                    val controlsWidth = (if (canMove) FolioTouch.MIN.dp * 2 else 0.dp) + FolioSpace.SMALL.dp + SWITCH_DP.dp +
                        (if (renamable) FolioSpace.SNUG.dp + PENCIL_DP.dp else 0.dp)
                    val room = with(density) { (maxWidth - controlsWidth).toPx().coerceAtLeast(1f) }
                    val stack = remember(name, nameStyle, room) {
                        stackRowControls(measurer.longestWordWidth(name, nameStyle),
                            measurer.measure(name, nameStyle, constraints = androidx.compose.ui.unit.Constraints(maxWidth = room.toInt())).lineCount, room)
                    }
                    if (stack) Column(Modifier.fillMaxWidth()) {
                        nameRow(Modifier.fillMaxWidth())
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) { controls() }
                    } else Row(Modifier.fillMaxWidth().heightIn(min = FolioTouch.MIN.dp), verticalAlignment = Alignment.CenterVertically) {
                        nameRow(Modifier.weight(1f))
                        controls()
                    }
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
                            if (name.isEmpty()) Text(defaultName, color = FolioColors.PlaceholderLabel, fontSize = FolioType.BODY.sp)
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

/** The rename pencil beside a category's name. */
private const val PENCIL_DP = 16
/** How wide an [IosSwitch]'s track is, which does not change with the text size; used to leave a category's name its room. */
private const val SWITCH_DP = 52

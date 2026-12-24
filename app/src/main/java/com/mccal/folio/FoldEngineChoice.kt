// SPDX-License-Identifier: MIT
package com.mccal.folio

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Who draws the fold animation: nobody, Folio's own Duet, or the separate Fold Live app. */
internal enum class FoldEngine { OFF, DUET, FOLD_LIVE }

/** Remembers that the user picked Fold Live (it runs in its own app, so Folio only keeps the choice). */
internal object FoldEnginePrefs {
    private const val KEY = "fold_engine_fold_live"
    fun liveChosen(context: Context): Boolean = context.getSharedPreferences("folio", 0).getBoolean(KEY, false)
    fun setLiveChosen(context: Context, value: Boolean) { context.getSharedPreferences("folio", 0).edit().putBoolean(KEY, value).apply() }
}

/** Off, Duet and Fold Live as one group of choices; a tap applies it at once. */
@Composable
internal fun FoldEngineChoice(selected: FoldEngine, onSelect: (FoldEngine) -> Unit) {
    Column(Modifier.fillMaxWidth().selectableGroup().testTag("fold-engine")) {
        FoldEngine.entries.forEach { engine ->
            val on = engine == selected
            val label = when (engine) {
                FoldEngine.OFF -> stringResource(R.string.off)
                FoldEngine.DUET -> "Duet" // english-only
                FoldEngine.FOLD_LIVE -> "Fold Live" // english-only
            }
            Row(Modifier.fillMaxWidth().heightIn(min = FolioTouch.MIN.dp).selectable(on, role = Role.RadioButton) { onSelect(engine) }
                .padding(vertical = FolioSpace.SNUG.dp).testTag("fold-engine-" + engine.name.lowercase()),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(label, fontSize = FolioType.BODY.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
                if (on) Icon(Icons.Rounded.Check, contentDescription = null, tint = FolioColors.Blue)
            }
        }
    }
}

/** What Fold Live says when it is chosen: that it costs battery, and whether it is wired to this Folio. */
@Composable
internal fun FoldLiveInfo() {
    val context = LocalContext.current.applicationContext
    val resumes = remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { resumes.intValue++; onPauseOrDispose { } }
    // Null until the first check returns, so the row never shows "not installed" for a moment.
    val known by produceState<DuoFoldLiveLink.Sync?>(null, resumes.intValue) {
        value = withContext(Dispatchers.IO) { DuoFoldLiveLink.sync(context) }
    }
    CardNote(stringResource(R.string.fold_live_battery_note))
    val sync = known ?: return
    val ok = sync == DuoFoldLiveLink.Sync.SYNCED
    Row(Modifier.fillMaxWidth().padding(vertical = FolioSpace.SNUG.dp).testTag("fold-live-sync"), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FolioSpace.SMALL.dp)) {
        Icon(if (ok) Icons.Rounded.Check else Icons.Rounded.ErrorOutline, contentDescription = null, tint = if (ok) FolioColors.Blue else FolioColors.Orange)
        Text(stringResource(when (sync) {
            DuoFoldLiveLink.Sync.SYNCED -> R.string.fold_live_synced
            DuoFoldLiveLink.Sync.NOT_INSTALLED -> R.string.fold_live_not_installed
            DuoFoldLiveLink.Sync.NO_ACCESS -> R.string.fold_live_no_access
            DuoFoldLiveLink.Sync.OFF -> R.string.fold_live_turned_off
        }), fontSize = FolioType.FOOTNOTE.sp)
    }
}

package com.mccal.folio

import android.content.Context
import android.icu.util.TimeZone
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** "22:30" for a minute of the day, the way a time is stored, and back. */
internal fun storedTime(minute: Int): String = "%02d:%02d".format(java.util.Locale.ROOT, minute / 60, minute % 60)
internal fun minuteOf(stored: String): Int? = runCatching { LocalTime.parse(stored).let { it.hour * 60 + it.minute } }.getOrNull()

/** Android's own clock to pick a time of day, starting at [minute]. */
internal fun pickTime(context: Context, minute: Int, onPicked: (Int) -> Unit) =
    android.app.TimePickerDialog(context, android.R.style.Theme_DeviceDefault_Dialog_Alert, { _, hour, m -> onPicked(hour * 60 + m) },
        minute / 60, minute % 60, android.text.format.DateFormat.is24HourFormat(context)).show()

/** A tweak's time of day: tap it for the clock to change it on. */
@Composable
internal fun TweakTimeRow(label: String, value: String, tag: String, enabled: Boolean = true, onSet: (String) -> Unit) {
    val context = LocalContext.current
    val minute = minuteOf(value) ?: 0
    val said = clockTime(LocalDate.now().atTime(minute / 60, minute % 60), android.text.format.DateFormat.is24HourFormat(context))
    ValueRow(label, said, tag, enabled) { pickTime(context, minute) { onSet(storedTime(it)) } }
}

@Composable
private fun ValueRow(label: String, value: String, tag: String, enabled: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = FolioRow.ACTION.dp).settingsFocus(label).clickable(enabled = enabled, role = Role.Button, onClick = onClick).testTag(tag),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = FolioSpace.MEDIUM.dp), color = Color.White, fontSize = FolioType.BODY.sp)
        Text(value, color = LocalAccent.current.ink, fontSize = FolioType.BODY.sp)
    }
}

/** A city of the World clock: its zone, its name in the phone's language, and what else finds it (the zone's own name, "America New York"). */
internal class WorldCity(val zone: String, val name: String, val keywords: String)

/** One city for each zone that has its own place, by name. UTC comes first, as it belongs to no city. */
/** The cities once looked up, with the language they were named in: another language looks them up again. */
@Volatile private var citiesKept: Pair<java.util.Locale, List<WorldCity>>? = null

internal fun worldCities(): List<WorldCity> {
    val ids = TimeZone.getAvailableIDs(TimeZone.SystemTimeZoneType.CANONICAL_LOCATION, null, null) - "UTC"
    val known = ZoneId.getAvailableZoneIds()
    val cities = ids.filter { it in known }.map { WorldCity(it, cityName(ZoneId.of(it)), it.replace('/', ' ').replace('_', ' ')) }
    return listOf(WorldCity("UTC", "UTC", "GMT Greenwich")) + cities.sortedWith(compareBy(java.text.Collator.getInstance()) { it.name }) // english-only
}

/** A city for the World clock, on a sheet with every city and the time there now. [automatic] is what "" means, where that can be picked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TweakCityRow(label: String, value: String, automatic: String?, tag: String, enabled: Boolean = true, onSet: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ValueRow(label, if (value.isEmpty()) automatic.orEmpty() else cityOf(value), tag, enabled) { open = true }
    if (open) ModalBottomSheet(onDismissRequest = { open = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        var query by remember { mutableStateOf("") }
        // About 400 names to look up and sort: done away from the screen, so the sheet opens smoothly, and kept for the next time.
        val language = java.util.Locale.getDefault()
        val cities by androidx.compose.runtime.produceState(citiesKept?.takeIf { it.first == language }?.second ?: emptyList(), language) {
            if (citiesKept?.first != language) this.value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { worldCities() }.also { citiesKept = language to it }
        }
        val shown = remember(query, cities) { if (query.isBlank()) cities else cities.filter { settingsMatches(query, it.name, it.keywords) } }
        val is24 = android.text.format.DateFormat.is24HourFormat(LocalContext.current)
        val tick by rememberMinuteTick()
        val now = remember(tick) { Instant.now() }
        val pick = { zone: String -> onSet(zone); open = false }
        Column(Modifier.fillMaxWidth().fillMaxHeight(.85f).padding(horizontal = FolioSpace.LARGE.dp).testTag("$tag-sheet")) {
            Text(label, color = Color.White, fontSize = FolioType.TITLE.sp, fontWeight = FontWeight.Bold)
            IosSearchField(query, { query = it }, stringResource(R.string.search), Modifier.padding(vertical = FolioSpace.MEDIUM.dp), Modifier.testTag("$tag-search"))
            val list = rememberLazyListState()
            LazyColumn(Modifier.weight(1f).edgeFade(list), state = list) {
                if (automatic != null && query.isBlank()) item { CityRow(automatic, "", value.isEmpty()) { pick("") } }
                items(shown, key = { it.zone }) { city ->
                    CityRow(city.name, clockTime(now.atZone(ZoneId.of(city.zone)).toLocalDateTime(), is24), city.zone == value) { pick(city.zone) }
                }
            }
        }
    }
}

@Composable
private fun CityRow(name: String, time: String, picked: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = FolioRow.ACTION.dp).clickable(role = Role.RadioButton, onClick = onClick).semantics { selected = picked },
        horizontalArrangement = Arrangement.spacedBy(FolioSpace.MEDIUM.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f), color = Color.White, fontSize = FolioType.BODY.sp)
        Text(time, color = Color.White.copy(alpha = .6f), fontSize = FolioType.BODY.sp)
        if (picked) Icon(Icons.Rounded.Check, null, tint = LocalAccent.current.ink)
    }
}

/** The name of a stored [zone]. UTC has none but its own. */
internal fun cityOf(zone: String): String = if (zone == "UTC") zone else runCatching { cityName(ZoneId.of(zone)) }.getOrDefault(zone)

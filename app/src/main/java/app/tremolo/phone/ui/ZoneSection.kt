package app.tremolo.phone.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.tremolo.phone.report.Fmt
import app.tremolo.shared.stats.ZoneHistory
import java.time.LocalDate
import java.time.ZoneId

/** The time zones the wearer has been in, with a way to add one from before the app noted them. */
@Composable
internal fun ZoneSection() {
    val app = app()
    var history by remember { mutableStateOf(app.zones) }
    var adding by remember { mutableStateOf(false) }

    fun store(changed: ZoneHistory) {
        app.zones = changed
        history = changed
    }

    SectionTitle("Time zones")
    Text(
        "Results use the clock of the place where you were measured. Tremolo notes it when your " +
            "phone changes time zone. Were you in another zone before that? Add it here.",
        style = MaterialTheme.typography.bodySmall,
    )
    history.periods.forEachIndexed { index, period ->
        val next = history.periods.getOrNull(index + 1)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text(zoneName(period.zone))
                Text(
                    // The moment of the change on the new clock, as it was entered.
                    if (next == null) "Current time zone" else "Until ${Fmt.dateTime(next.fromMillis)}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (next != null) {
                TextButton(
                    onClick = { store(history.without(index)) },
                    modifier = Modifier.heightIn(min = TouchTarget),
                ) { Text("Remove") }
            }
        }
    }
    BigOutlinedButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) {
        Text("Add an earlier time zone")
    }
    if (adding) {
        AddZoneDialog(history, onDismiss = { adding = false }) {
            store(it)
            adding = false
        }
    }
}

private fun zoneName(zone: ZoneId) = zone.id.replace('_', ' ')

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddZoneDialog(history: ZoneHistory, onDismiss: () -> Unit, onAdd: (ZoneHistory) -> Unit) {
    var search by remember { mutableStateOf("") }
    var zone by remember { mutableStateOf<ZoneId?>(null) }
    var day by remember { mutableStateOf<LocalDate?>(null) }
    var minute by remember { mutableIntStateOf(12 * 60) }
    var picking by remember { mutableStateOf(false) }
    // Names such as "Europe/Amsterdam"; the technical ones have no place in them.
    val all = remember { ZoneId.getAvailableZoneIds().filter { '/' in it && !it.startsWith("Etc/") && !it.startsWith("SystemV/") }.sorted() }
    val matches = search.trim().replace(' ', '_').let { text ->
        if (text.length < 2) emptyList() else all.filter { it.contains(text, ignoreCase = true) }.take(6)
    }
    val until = day?.let { history.millisOf(it.atStartOfDay().plusMinutes(minute.toLong())) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add an earlier time zone") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = search,
                    onValueChange = {
                        search = it
                        zone = null
                    },
                    label = { Text("City or time zone, in English") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                matches.forEach { id ->
                    FilterChip(
                        selected = zone?.id == id,
                        onClick = { zone = ZoneId.of(id) },
                        label = { Text(id.replace('_', ' ')) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
                Text("When did your phone change to the next zone? Use the time it showed after the change.")
                BigOutlinedButton(onClick = { picking = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(day?.let { Fmt.date(it.toEpochDay()) } ?: "Choose the day")
                }
                TimeField("Clock after the change", minute) { minute = it }
            }
        },
        confirmButton = {
            val chosen = zone
            TextButton(
                enabled = chosen != null && until != null && until <= System.currentTimeMillis(),
                onClick = { if (chosen != null && until != null) onAdd(history.withEarlier(chosen, until)) },
            ) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
    if (picking) {
        val state = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(
                    enabled = state.selectedDateMillis != null,
                    onClick = {
                        // The picker gives midnight UTC of the chosen day.
                        day = state.selectedDateMillis?.let { LocalDate.ofEpochDay(Math.floorDiv(it, 86_400_000L)) }
                        picking = false
                    },
                ) { Text("Choose the day") }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
}

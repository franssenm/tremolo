@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.tremolo.phone.ui

import androidx.compose.runtime.produceState
import app.tremolo.shared.protocol.WatchInfo
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tremolo.phone.SleepImport
import app.tremolo.phone.data.DbsSetting
import app.tremolo.phone.data.Trial
import app.tremolo.phone.report.Fmt
import app.tremolo.shared.i18n.tr
import app.tremolo.shared.stats.SwitchTime
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.launch

@Composable
fun NewTrialScreen(onBack: () -> Unit, onEditSetting: (Long) -> Unit) {
    val app = app()
    val scope = rememberCoroutineScope()
    val settings by app.dao.settings().collectAsStateWithLifecycle(emptyList())
    var selectedId by rememberSaveable { mutableStateOf<Long?>(null) }
    var amount by rememberSaveable { mutableStateOf(app.prefs.defaultTrialDays().toString()) }
    var settleHours by rememberSaveable { mutableStateOf(app.prefs.defaultSettlingHours()) }
    var wrist by remember { mutableStateOf(app.prefs.wrist) }
    var inDays by rememberSaveable { mutableStateOf(true) }
    var starting by remember { mutableStateOf(false) }

    val amountValue = amount.toIntOrNull()?.takeIf { it > 0 }
    val durationMillis = amountValue?.let { it * (if (inDays) 24L else 1L) * 3_600_000L }

    val alarmsBlocked by produceState(false) { value = app.wear.watchInfo()?.exactAlarms == false }
    // Measuring around the clock without sleep times: sleep then has to be estimated.
    val sleepGuessed by produceState(false) {
        value = app.prefs.wakeRange().let { it.first == it.second } && !SleepImport.granted(app)
    }

    Screen(title = "New trial", onBack = onBack) {
        if (alarmsBlocked) {
            Text(WatchInfo.ALARMS_NOT_ALLOWED, color = MaterialTheme.colorScheme.error)
        }
        if (sleepGuessed) {
            Text(
                "This trial measures day and night, and no sleep data is linked. Tremolo will " +
                    "estimate when you slept from how still your arm was, and leave those " +
                    "measurements out. Linking sleep data or setting your waking hours, both in " +
                    "Settings, is more reliable.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        SectionTitle("1. Which DBS setting are you testing?")
        if (settings.isEmpty()) {
            Text("Add the setting you are about to test, for example \"Program B\".")
        }
        settings.forEach { setting ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { selectedId = setting.id },
            ) {
                RadioButton(selected = selectedId == setting.id, onClick = { selectedId = setting.id })
                Column(Modifier.weight(1f)) {
                    Text(setting.label, style = MaterialTheme.typography.titleMedium)
                    setting.details().takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall)
                    }
                }
                TextButton(onClick = { onEditSetting(setting.id) }) { Text("Edit") }
            }
        }
        BigOutlinedButton(onClick = { onEditSetting(0L) }) { Text("Add a setting") }

        SectionTitle("2. How long should the trial run?")
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = amount,
                onValueChange = { text -> amount = text.filter { it.isDigit() }.take(3) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.width(96.dp),
            )
            FilterChip(selected = !inDays, onClick = { inDays = false }, label = { Text("Hours") })
            FilterChip(selected = inDays, onClick = { inDays = true }, label = { Text("Days") })
        }
        Text(
            "Longer trials give more reliable results. Tremor changes from day to day, so a " +
                "week shows much more than a day, and a comparison needs at least 30 measurements.",
            style = MaterialTheme.typography.bodySmall,
        )

        SectionTitle("3. Settling-in time")
        Text(
            "If you have only just switched to this setting, let it settle before measuring " +
                "starts. Choose None if you have been on it for a while already.",
            style = MaterialTheme.typography.bodySmall,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0, 2, 24, 48, 72).forEach { option ->
                FilterChip(
                    selected = settleHours == option,
                    onClick = { settleHours = option },
                    label = { Text(if (option == 0) "None" else "$option h") },
                )
            }
        }

        SectionTitle("4. Before you start")
        Text(
            "Make sure your DBS is already on this setting, and wear the watch as much as you " +
                "can during the trial. Which wrist is the watch on?",
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("left" to "Left wrist", "right" to "Right wrist").forEach { (value, name) ->
                FilterChip(
                    selected = wrist == value,
                    onClick = {
                        wrist = value
                        app.prefs.wrist = value
                    },
                    label = { Text(name) },
                )
            }
        }
        Text(
            "Results from different wrists are kept apart, so you can test each arm in turn.",
            style = MaterialTheme.typography.bodySmall,
        )
        BigButton(
            enabled = selectedId != null && durationMillis != null && !starting,
            onClick = {
                starting = true
                scope.launch {
                    app.trials.start(
                        selectedId!!, durationMillis!!, startDelayMillis = settleHours * 3_600_000L,
                    )
                    onBack()
                }
            },
        ) { Text("Start trial") }
    }
}

/** Every DBS setting, to add or change one at any time, also while a trial is running. */
@Composable
fun DbsSettingsScreen(onBack: () -> Unit, onEditSetting: (Long) -> Unit) {
    val app = app()
    val settings by app.dao.settings().collectAsStateWithLifecycle(emptyList())
    // Not named while a plan runs: a plan may hide which setting is being measured.
    val measuredNow by produceState<Long?>(null) {
        value = app.dao.trialList().firstOrNull { it.isRunning() }?.takeIf { it.planId == null }?.settingId
    }

    Screen(title = "Your DBS settings", onBack = onBack) {
        Text(
            "The programs and amplitudes you want to compare. Add new ones here whenever you " +
                "get them, also while a trial is running.",
            style = MaterialTheme.typography.bodySmall,
        )
        if (settings.isEmpty()) Text("No settings yet.")
        settings.forEach { setting ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(setting.title(), style = MaterialTheme.typography.titleMedium)
                    setting.details().takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall)
                    }
                    if (setting.id == measuredNow) {
                        Text(
                            "Being measured now. If you changed your stimulation, use I changed my DBS setting on the home screen.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                TextButton(onClick = { onEditSetting(setting.id) }) { Text("Edit") }
            }
        }
        BigOutlinedButton(onClick = { onEditSetting(0L) }, modifier = Modifier.fillMaxWidth()) {
            Text("Add a setting")
        }
    }
}

@Composable
fun SettingEditorScreen(settingId: Long, onBack: () -> Unit) {
    val app = app()
    val scope = rememberCoroutineScope()
    var setting by remember { mutableStateOf(DbsSetting(label = "")) }
    var confirmDelete by remember { mutableStateOf(false) }
    val inUse by produceState(false, settingId) { value = settingId != 0L && app.trials.settingInUse(settingId) }
    val trialCount by produceState(0, settingId) { value = app.dao.trialCountFor(settingId) }

    LaunchedEffect(settingId) {
        if (settingId != 0L) app.dao.setting(settingId)?.let { setting = it }
    }

    @Composable
    fun Field(label: String, value: String, numeric: Boolean = false, onChange: (String) -> Unit) {
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            label = { Text(label) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = if (numeric) KeyboardType.Decimal else KeyboardType.Text,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }

    Screen(title = if (settingId == 0L) "Add setting" else "Edit setting", onBack = onBack) {
        Field("Name, e.g. Program B", setting.label) { setting = setting.copy(label = it) }
        Text(
            "Everything below is optional. A photo of the programmer screen is the quickest; " +
                "typed details also appear in the tables of the reports.",
            style = MaterialTheme.typography.bodySmall,
        )

        SettingPhotoSection(
            photo = setting.photoPath,
            onChange = { setting = setting.copy(photoPath = it) },
            // Only what was found replaces what is there; nothing is stored until Save.
            onValues = { found ->
                setting = setting.copy(
                    amplitudeLeft = found.leftBrain.amplitude.ifEmpty { setting.amplitudeLeft },
                    pulseWidthLeft = found.leftBrain.pulseWidth.ifEmpty { setting.pulseWidthLeft },
                    frequencyLeft = found.leftBrain.frequency.ifEmpty { setting.frequencyLeft },
                    contactsLeft = found.leftBrain.contacts.ifEmpty { setting.contactsLeft },
                    amplitudeRight = found.rightBrain.amplitude.ifEmpty { setting.amplitudeRight },
                    pulseWidthRight = found.rightBrain.pulseWidth.ifEmpty { setting.pulseWidthRight },
                    frequencyRight = found.rightBrain.frequency.ifEmpty { setting.frequencyRight },
                    contactsRight = found.rightBrain.contacts.ifEmpty { setting.contactsRight },
                )
            },
        )

        Text(
            "Type the values as your remote shows them: by side of the body.",
            style = MaterialTheme.typography.bodySmall,
        )
        // Body sides, left first, like a patient's remote. Stored by brain side, which is the other one.
        SectionTitle("Left side of your body")
        Text(
            "Shown as L on most remotes. Your DBS programmer calls this the right side of the brain.",
            style = MaterialTheme.typography.bodySmall,
        )
        Field("Amplitude (mA)", setting.amplitudeRight, true) { setting = setting.copy(amplitudeRight = it) }
        Field("Pulse width (µs)", setting.pulseWidthRight, true) { setting = setting.copy(pulseWidthRight = it) }
        Field("Frequency (Hz)", setting.frequencyRight, true) { setting = setting.copy(frequencyRight = it) }
        Field("Contacts", setting.contactsRight) { setting = setting.copy(contactsRight = it) }

        SectionTitle("Right side of your body")
        Text(
            "Shown as R on most remotes. Your DBS programmer calls this the left side of the brain.",
            style = MaterialTheme.typography.bodySmall,
        )
        Field("Amplitude (mA)", setting.amplitudeLeft, true) { setting = setting.copy(amplitudeLeft = it) }
        Field("Pulse width (µs)", setting.pulseWidthLeft, true) { setting = setting.copy(pulseWidthLeft = it) }
        Field("Frequency (Hz)", setting.frequencyLeft, true) { setting = setting.copy(frequencyLeft = it) }
        Field("Contacts", setting.contactsLeft) { setting = setting.copy(contactsLeft = it) }

        SectionTitle("Notes")
        OutlinedTextField(
            value = setting.notes,
            onValueChange = { setting = setting.copy(notes = it) },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
        )

        BigButton(
            enabled = setting.label.isNotBlank(),
            onClick = {
                scope.launch {
                    val cleaned = setting.copy(label = setting.label.trim())
                    if (settingId == 0L) {
                        app.dao.insertSetting(cleaned)
                    } else {
                        app.dao.updateSetting(cleaned)
                        app.dao.refreshRunningSnapshots(settingId, cleaned.toSnapshot())
                    }
                    onBack()
                }
            },
        ) { Text("Save") }
        if (settingId != 0L) {
            // The same program at another amplitude is a different setting to measure.
            BigOutlinedButton(
                enabled = setting.label.isNotBlank(),
                onClick = {
                    scope.launch {
                        app.dao.insertSetting(setting.copy(id = 0, label = setting.label.trim()))
                        onBack()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Save as a new setting") }
            Text(
                "Testing the same program at another amplitude? Change the amplitude above and " +
                    "save it as a new setting. The original stays as it was, and each gets its " +
                    "own results. Finished trials always keep the values they were measured on.",
                style = MaterialTheme.typography.bodySmall,
            )

            if (inUse) {
                Text(
                    "This setting cannot be deleted now: it is being measured or is part of a running plan.",
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                TextButton(
                    onClick = { confirmDelete = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = TouchTarget),
                ) { Text("Delete this setting", color = MaterialTheme.colorScheme.error) }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this setting?") },
            text = {
                Text(
                    when (trialCount) {
                        0 -> "It is removed from your list of settings."
                        1 -> "It is removed from your list of settings. Its trial stays in your " +
                            "results, with the values it was measured on."
                        else -> "It is removed from your list of settings. Its $trialCount trials stay " +
                            "in your results, with the values they were measured on."
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        // Deleted as it is stored, not as it stands half edited on this screen.
                        app.dao.setting(settingId)?.let { app.trials.deleteSetting(it) }
                        onBack()
                    }
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Keep") } },
        )
    }
}

/**
 * Records that the stimulation was changed while a trial runs: which setting it is on now and
 * when the switch was. The trial is split at that moment, so nothing measured before it is
 * counted for the new setting.
 */
@Composable
fun SwitchSettingScreen(trialId: String, onBack: () -> Unit, onEditSetting: (Long) -> Unit) {
    val app = app()
    val scope = rememberCoroutineScope()
    val settings by app.dao.settings().collectAsStateWithLifecycle(emptyList())
    val loaded by produceState<Pair<Boolean, Trial?>>(false to null, trialId) { value = true to app.dao.trial(trialId) }
    val now by tickingNow()
    val zone = ZoneId.systemDefault()
    var selectedId by rememberSaveable { mutableStateOf<Long?>(null) }
    // The half hour that is running now, as a first guess.
    var minute by rememberSaveable {
        mutableStateOf(Instant.ofEpochMilli(System.currentTimeMillis()).atZone(zone).toLocalTime().let { it.hour * 60 + it.minute / 30 * 30 })
    }
    var settleHours by rememberSaveable { mutableStateOf(0) }
    var switching by remember { mutableStateOf(false) }

    Screen(title = "Changed DBS setting", onBack = onBack) {
        if (!loaded.first) return@Screen
        val trial = loaded.second
        if (trial == null || !trial.isRunning(now) || trial.planId != null) {
            Text("There is no running trial to record a switch for.")
            return@Screen
        }
        val current = trial.measuredSetting() ?: settings.firstOrNull { it.id == trial.settingId }
        val currentTitle = current?.title() ?: tr("the setting you were on")
        val selected = settings.firstOrNull { it.id == selectedId && it.id != trial.settingId }

        Text(
            "Use this when you changed your stimulation while this trial runs. The trial is " +
                "split at the moment of the switch, so what was measured before it stays with " +
                "the setting you were on.",
            style = MaterialTheme.typography.bodySmall,
        )
        LabelValue("Trial running on", currentTitle)

        SectionTitle("1. Which setting are you on now?")
        settings.filter { it.id != trial.settingId }.forEach { setting ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { selectedId = setting.id },
            ) {
                RadioButton(selected = selectedId == setting.id, onClick = { selectedId = setting.id })
                Column(Modifier.weight(1f)) {
                    Text(setting.title(), style = MaterialTheme.typography.titleMedium)
                    setting.details().takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall)
                    }
                }
                TextButton(onClick = { onEditSetting(setting.id) }) { Text("Edit") }
            }
        }
        Text(
            "Same program at other values, such as a new amplitude? Open the setting you were " +
                "on, change the values and choose Save as a new setting. It then appears in this list.",
            style = MaterialTheme.typography.bodySmall,
        )
        BigOutlinedButton(onClick = { onEditSetting(trial.settingId) }, modifier = Modifier.fillMaxWidth()) {
            Text("Open the setting I was on")
        }
        BigOutlinedButton(onClick = { onEditSetting(0L) }, modifier = Modifier.fillMaxWidth()) {
            Text("Add a setting")
        }

        SectionTitle("2. When did you switch?")
        TimeField("Time of the switch", minute) { minute = it }
        val at = SwitchTime.resolve(minute, now, zone)
        val start = at + settleHours * 3_600_000L
        val tooEarly = at <= trial.startMillis
        val tooLate = start >= trial.plannedEndMillis
        Text(Fmt.dateTime(at), style = MaterialTheme.typography.bodySmall)
        if (tooEarly) {
            Text(
                "That is before this trial started measuring (${Fmt.dateTime(trial.startMillis)}). Choose a later time.",
                color = MaterialTheme.colorScheme.error,
            )
        }

        SectionTitle("3. Settling-in time")
        Text(
            "Time after the switch that is left out, to let the new setting settle. Choose None " +
                "for a small change.",
            style = MaterialTheme.typography.bodySmall,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0, 2, 24, 48, 72).forEach { option ->
                FilterChip(
                    selected = settleHours == option,
                    onClick = { settleHours = option },
                    label = { Text(if (option == 0) "None" else "$option h") },
                )
            }
        }
        if (tooLate && !tooEarly) {
            Text(
                "With this settling-in time nothing is left to measure before the trial ends.",
                color = MaterialTheme.colorScheme.error,
            )
        }

        if (selected != null && !tooEarly && !tooLate) {
            Text(
                if (settleHours == 0) {
                    "Measurements up to ${Fmt.dateTime(at)} stay with ${currentTitle}. From then on they count for ${selected.title()}."
                } else {
                    "Measurements up to ${Fmt.dateTime(at)} stay with ${currentTitle}. After settling in, from ${Fmt.dateTime(start)}, they count for ${selected.title()}."
                },
            )
            LabelValue("Trial ends", Fmt.dateTime(trial.plannedEndMillis))
        }
        BigButton(
            enabled = selected != null && !tooEarly && !tooLate && !switching,
            onClick = {
                switching = true
                scope.launch {
                    app.trials.switchSetting(trial, selected!!.id, at, settleHours * 3_600_000L)
                    onBack()
                }
            },
        ) { Text("Record the switch") }
    }
}

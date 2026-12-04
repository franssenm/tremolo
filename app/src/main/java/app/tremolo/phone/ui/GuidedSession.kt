@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.tremolo.phone.ui

import android.media.AudioManager
import android.media.ToneGenerator
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Labels of guided recordings start with this, which keeps them apart from the free ones. */
const val GUIDED_LABEL_PREFIX = "Guided: "

/** One thing to do while the watch records. [name] is stored with the recording. */
private class GuidedTask(val name: String, val instruction: String)

/**
 * Tasks in the spirit of the clinical tremor scales: rest, postures, movements, and everyday
 * rhythms that are not tremor. The last group matters as much as the others: it shows whether
 * the analysis keeps quiet when it should.
 */
private val GUIDED_TASKS = listOf(
    GuidedTask("Hand resting in lap", "Sit down. Rest the hand with the watch in your lap, relaxed, and look away from it."),
    GuidedTask("Arm hanging", "Stand up. Let the arm with the watch hang relaxed by your side."),
    GuidedTask("Arms held out", "Hold both arms straight out in front of you, palms down."),
    GuidedTask("Elbows bent, hands at chest", "Lift your elbows sideways and hold your hands in front of your chest, fingertips almost touching."),
    GuidedTask("Position that brings it out most", "Hold the arm in the position in which your tremor or pulling is usually worst."),
    GuidedTask("Finger to nose", "Touch your nose, then stretch the arm out fully. Repeat slowly for the whole recording."),
    GuidedTask("Pouring", "Pour water from one cup into another and back, with the hand wearing the watch."),
    GuidedTask("Drinking", "Lift a cup of water to your mouth and put it down again. Repeat."),
    GuidedTask("Spoon", "Bring a spoon from a bowl to your mouth and back. Repeat."),
    GuidedTask("Writing", "Write a sentence or draw a large spiral with the hand wearing the watch."),
    GuidedTask("Typing", "Type on a keyboard as you normally do."),
    GuidedTask("Holding the phone", "Hold this phone in the hand wearing the watch, as if you were reading it."),
    GuidedTask("Brushing teeth", "Brush your teeth, or make that movement, with the hand wearing the watch."),
    GuidedTask("Stirring", "Stir in a cup or a pan with the hand wearing the watch."),
    GuidedTask("Walking", "Walk around at your normal pace with your arms loose."),
    GuidedTask("Waving or shaking hands", "Wave, or shake hands with someone, for the whole recording."),
)

private val RATING_NAMES = listOf("0 None", "1 Slight", "2 Mild", "3 Moderate", "4 Severe")

private const val LEAD_IN_SECONDS = 5

/** A little longer than the watch records, to cover the time the request takes to arrive. */
private const val RECORDING_SECONDS = 22

private enum class GuidedStep { INTRO, READY, COUNTDOWN, RECORDING, SCORE, DONE }

/**
 * Takes the wearer through a fixed set of tasks. Each is recorded by the watch and then
 * scored by the wearer, which gives recordings of which it is known what happened in them.
 * What the analysis made of a recording is deliberately not shown here: seeing it would
 * colour the next score.
 */
@Composable
fun GuidedSessionScreen(onBack: () -> Unit) {
    val app = app()
    val scope = rememberCoroutineScope()
    val ratedTotal by app.dao.ratedWindowCount().collectAsStateWithLifecycle(0)
    var step by remember { mutableStateOf(GuidedStep.INTRO) }
    var index by rememberSaveable { mutableStateOf(0) }
    var secondsLeft by remember { mutableStateOf(0) }
    var requestedAt by remember { mutableStateOf(0L) }
    var rating by remember { mutableStateOf<Int?>(null) }
    var jerky by remember { mutableStateOf<Boolean?>(null) }
    var message by remember { mutableStateOf("") }
    var savedThisSession by remember { mutableStateOf(0) }

    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 90) }.getOrNull() }
    val view = LocalView.current
    DisposableEffect(Unit) {
        // Hands are busy during a task: the screen must not go dark in the middle of it.
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = false
            tone?.release()
        }
    }

    fun next() {
        rating = null
        jerky = null
        message = ""
        if (index + 1 < GUIDED_TASKS.size) {
            index++
            step = GuidedStep.READY
        } else {
            step = GuidedStep.DONE
        }
    }

    fun record(task: GuidedTask) {
        scope.launch {
            message = ""
            step = GuidedStep.COUNTDOWN
            for (s in LEAD_IN_SECONDS downTo 1) {
                secondsLeft = s
                delay(1000)
            }
            requestedAt = System.currentTimeMillis()
            if (!app.wear.captureNow(GUIDED_LABEL_PREFIX + task.name)) {
                message = "The watch is not reachable right now. Check that it is on and nearby."
                step = GuidedStep.READY
                return@launch
            }
            tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 200)
            step = GuidedStep.RECORDING
            for (s in RECORDING_SECONDS downTo 1) {
                secondsLeft = s
                delay(1000)
            }
            tone?.startTone(ToneGenerator.TONE_PROP_BEEP2, 400)
            step = GuidedStep.SCORE
        }
    }

    /** The recording may still be on its way from the watch, so the score waits for it. */
    fun save(task: GuidedTask, score: Int, wasJerky: Boolean?) {
        val label = GUIDED_LABEL_PREFIX + task.name
        val since = requestedAt - 5_000
        app.appScope.launch {
            repeat(300) {
                val window = app.dao.labelledWindowSince(label, since)
                if (window != null) {
                    app.dao.setLabelRating(window.windowId, score, wasJerky)
                    return@launch
                }
                delay(2_000)
            }
        }
        savedThisSession++
        next()
    }

    Screen(title = "Guided session", onBack = onBack) {
        val task = GUIDED_TASKS[index]
        when (step) {
            GuidedStep.INTRO -> {
                Text(
                    "You do ${GUIDED_TASKS.size} short tasks. The watch records each for 20 seconds, and " +
                        "afterwards you say how strong the tremor was. It takes about fifteen minutes.",
                )
                Text(
                    "Have ready: two cups with some water, a spoon and a bowl, pen and paper, a " +
                        "keyboard and a toothbrush. Skip any task you cannot do.",
                )
                Text(
                    "Some tasks are everyday movements without tremor. Score those honestly too: " +
                        "they show whether the analysis keeps quiet when it should.",
                    style = MaterialTheme.typography.bodySmall,
                )
                LabelValue("Scored recordings so far", ratedTotal.toString())
                if (index > 0) {
                    BigButton(onClick = { step = GuidedStep.READY }, modifier = Modifier.fillMaxWidth()) {
                        Text("Continue with task ${index + 1}")
                    }
                    BigOutlinedButton(
                        onClick = {
                            index = 0
                            step = GuidedStep.READY
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Start from the first task") }
                } else {
                    BigButton(onClick = { step = GuidedStep.READY }, modifier = Modifier.fillMaxWidth()) { Text("Begin") }
                }
            }

            GuidedStep.READY -> {
                Text("Task ${index + 1} of ${GUIDED_TASKS.size}", style = MaterialTheme.typography.labelLarge)
                Text(task.name, style = MaterialTheme.typography.headlineSmall)
                Text(task.instruction)
                Text(
                    "After you tap Record you have $LEAD_IN_SECONDS seconds to get into position. " +
                        "One beep: recording starts. Two beeps: it is done.",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (message.isNotEmpty()) Text(message, color = MaterialTheme.colorScheme.error)
                BigButton(onClick = { record(task) }, modifier = Modifier.fillMaxWidth()) { Text("Record") }
                TextButton(onClick = { next() }, modifier = Modifier.heightIn(min = TouchTarget)) { Text("Skip this task") }
            }

            GuidedStep.COUNTDOWN -> {
                Text(task.name, style = MaterialTheme.typography.headlineSmall)
                Text(task.instruction)
                Text("Get into position: $secondsLeft", style = MaterialTheme.typography.headlineMedium)
            }

            GuidedStep.RECORDING -> {
                Text(task.name, style = MaterialTheme.typography.headlineSmall)
                Text(task.instruction)
                Text("Recording: $secondsLeft", style = MaterialTheme.typography.headlineMedium)
                LinearProgressIndicator(
                    progress = { 1f - secondsLeft.toFloat() / RECORDING_SECONDS },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            GuidedStep.SCORE -> {
                Text(task.name, style = MaterialTheme.typography.headlineSmall)
                SectionTitle("How strong was the tremor in that hand?")
                Text(
                    "Slight: barely visible. Mild: clearly visible. Moderate: it got in the way. " +
                        "Severe: the task was hardly possible.",
                    style = MaterialTheme.typography.bodySmall,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RATING_NAMES.forEachIndexed { score, name ->
                        FilterChip(
                            selected = rating == score,
                            onClick = { rating = score },
                            label = { Text(name) },
                            modifier = Modifier.heightIn(min = TouchTarget),
                        )
                    }
                }
                if ((rating ?: 0) > 0) {
                    SectionTitle("Was it jerky or irregular?")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(true to "Yes", false to "No").forEach { (value, name) ->
                            FilterChip(
                                selected = jerky == value,
                                onClick = { jerky = value },
                                label = { Text(name) },
                                modifier = Modifier.heightIn(min = TouchTarget),
                            )
                        }
                    }
                }
                BigButton(
                    enabled = rating != null,
                    onClick = { save(task, rating!!, jerky.takeIf { rating!! > 0 }) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Save and go on") }
                BigOutlinedButton(
                    onClick = {
                        rating = null
                        jerky = null
                        step = GuidedStep.READY
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("It went wrong, record again") }
            }

            GuidedStep.DONE -> {
                Text("Session finished", style = MaterialTheme.typography.headlineSmall)
                Text("You scored $savedThisSession recordings this time. Thank you: every session makes the check of the analysis firmer.")
                Text(
                    "Sessions on different days, and on different DBS settings, are worth more than one long one.",
                    style = MaterialTheme.typography.bodySmall,
                )
                BigButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Done") }
            }
        }
    }
}

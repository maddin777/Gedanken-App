package de.martin.gedanken.probe

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Bildschirm der Sprachprobe. Texte stehen bewusst hier und nicht in strings.xml, er wird wieder entfernt. */
@Composable
fun ProbeScreen(controller: ProbeController, micGranted: Boolean, airplaneMode: Boolean, onRequestMic: () -> Unit) {
    // Zeigt nach einem Versuch das Ergebnis, bis der Nutzer weitergeht.
    var shown by remember { mutableStateOf<Int?>(null) }
    val counted = countedResults(controller.events)
    val sentence = PROBE_SENTENCES.find { it.number == shown } ?: PROBE_SENTENCES.find { it.number !in counted }

    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Sprachprobe", style = MaterialTheme.typography.headlineMedium)
            when {
                !micGranted -> {
                    Text("Die Probe braucht das Mikrofon. Gespeichert wird nur Text, kein Ton.")
                    BigButton("Mikrofon erlauben", onClick = onRequestMic)
                }
                controller.model != ModelState.READY -> ModelStatus(controller)
                sentence == null -> Done(counted)
                else -> {
                    if (!controller.listening) {
                        Text(
                            if (airplaneMode) "Sprachmodell da, Flugmodus an."
                            else "Sprachmodell da. Jetzt bitte den Flugmodus einschalten, WLAN aus.",
                            color = if (airplaneMode) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                        )
                    }
                    SentenceStep(
                        controller = controller,
                        sentence = sentence,
                        result = counted[sentence.number],
                        canStart = airplaneMode,
                        onStart = {
                            shown = sentence.number
                            controller.start(sentence)
                        },
                        onNext = { shown = null },
                    )
                }
            }
        }
    }
}

@Composable
private fun ModelStatus(controller: ProbeController) {
    Text(
        when (controller.model) {
            ModelState.CHECKING -> "Prüfe das deutsche Sprachmodell ..."
            ModelState.MISSING -> "Das deutsche Sprachmodell fehlt noch. Zum Laden muss das Handy online sein."
            ModelState.DOWNLOADING -> "Das deutsche Sprachmodell wird geladen ..."
            else -> "Mit der Spracherkennung stimmt etwas nicht."
        },
    )
    if (controller.modelDetail.isNotEmpty()) Text(controller.modelDetail)
    if (controller.model == ModelState.MISSING) {
        BigButton("Sprachmodell laden", onClick = controller::downloadModel)
    }
    OutlinedButton(onClick = controller::checkModel, modifier = Modifier.fillMaxWidth()) { Text("Neu prüfen") }
}

@Composable
private fun SentenceStep(
    controller: ProbeController,
    sentence: ProbeSentence,
    result: ProbeResult?,
    canStart: Boolean,
    onStart: () -> Unit,
    onNext: () -> Unit,
) {
    Text("Satz ${sentence.number} von ${PROBE_SENTENCES.size}", style = MaterialTheme.typography.titleMedium)
    Text(sentence.text, style = MaterialTheme.typography.headlineSmall)
    if (sentence.afterPause != null) {
        Text("3 Sekunden schweigen", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleLarge)
        Text(sentence.afterPause, style = MaterialTheme.typography.headlineSmall)
    }

    when {
        controller.listening -> {
            Text(
                when {
                    controller.finishing -> "Moment ..."
                    controller.ready -> "Ich höre zu. ${seconds()} s"
                    else -> "Mikrofon startet ..."
                },
                style = MaterialTheme.typography.titleLarge,
            )
            BigButton("Fertig", enabled = !controller.finishing, onClick = controller::finish)
            val attempt = controller.events.last().attempt
            Text(recognizedText(controller.events.filter { it.attempt == attempt }))
        }
        result != null -> {
            Text("Erkannt:", style = MaterialTheme.typography.titleMedium)
            Text(result.text.ifEmpty { "(nichts)" }, style = MaterialTheme.typography.titleLarge)
            if (result.errors.isNotEmpty()) Text("Meldung: ${result.errors.joinToString()}")
            BigButton("Weiter", onClick = onNext)
            OutlinedButton(onClick = { controller.markMisspoken(result) }, modifier = Modifier.fillMaxWidth()) {
                Text("Ich habe mich versprochen, nochmal")
            }
        }
        else -> BigButton("Aufnehmen", enabled = canStart, onClick = onStart)
    }
}

/** Laufende Sekunden seit "bereit", damit sich 3 Sekunden Pause abschätzen lassen. */
@Composable
private fun seconds(): Int {
    var value by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            value++
        }
    }
    return value
}

@Composable
private fun Done(counted: Map<Int, ProbeResult>) {
    Text("Alle ${PROBE_SENTENCES.size} Sätze sind gespeichert. Danke!", style = MaterialTheme.typography.titleLarge)
    Text("Jetzt den Flugmodus wieder ausschalten und in der Sitzung Bescheid geben.")
    PROBE_SENTENCES.forEach { Text("${it.number}. ${counted[it.number]?.text.orEmpty().ifEmpty { "(nichts)" }}") }
}

@Composable
private fun BigButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)) {
        Text(label, style = MaterialTheme.typography.titleLarge)
    }
}

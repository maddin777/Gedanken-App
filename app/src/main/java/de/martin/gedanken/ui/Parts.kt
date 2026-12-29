package de.martin.gedanken.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import de.martin.gedanken.R

@Composable
fun BigButton(@StringRes label: Int, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp)) {
        Text(stringResource(label), style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
fun SmallButton(@StringRes label: Int, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
    }
}

/**
 * Textfeld mit eigenem Stand. Liefe jeder Buchstabe erst über den Ablauf zurück, könnten bei schnellem Tippen
 * Zeichen verschwinden. [initial] zählt daher nur beim Öffnen.
 */
@Composable
fun DraftField(initial: String, onChange: (String) -> Unit, focused: Boolean, modifier: Modifier = Modifier) {
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(initial.length))) }
    val focus = remember { FocusRequester() }
    if (focused) LaunchedEffect(Unit) { focus.requestFocus() }
    OutlinedTextField(
        value = value,
        onValueChange = {
            value = it
            onChange(it.text)
        },
        placeholder = { Text(stringResource(R.string.capture_type_hint)) },
        textStyle = MaterialTheme.typography.titleLarge,
        modifier = modifier.focusRequester(focus),
    )
}

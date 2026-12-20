package io.github.danlopez.rogertoggle.wear

import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import io.github.danlopez.rogertoggle.wear.data.PhoneCommands
import io.github.danlopez.rogertoggle.wear.data.WearState
import io.github.danlopez.rogertoggle.wear.data.WearStateManager

class WearMainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { WearAppScreen() }
    }
}

/** The stored state, kept current as the phone publishes changes. */
@Composable
private fun rememberWearState(context: Context): WearState {
    var state by remember { mutableStateOf(WearStateManager.read(context)) }
    DisposableEffect(context) {
        val prefs = WearStateManager.prefs(context)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            state = WearStateManager.read(context)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return state
}

@Composable
fun WearAppScreen() {
    val context = LocalContext.current.applicationContext
    val state = rememberWearState(context)

    LaunchedEffect(Unit) { PhoneCommands.refreshState(context) }

    fun send(path: String) = PhoneCommands.sendAsync(context, path)

    MaterialTheme {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = state.headline,
                style = MaterialTheme.typography.titleMedium,
                color = if (state.ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
            )
            if (state.ready) {
                Text(
                    text = if (state.muted) "Mic muted" else "Mic live",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state.muted) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(10.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ModeButton(
                    label = "Pointing",
                    selected = state.ready && state.target == WearState.TARGET_POINTING,
                    onClick = { send(PhoneCommands.SET_POINTING) },
                    modifier = Modifier.weight(1f)
                )
                ModeButton(
                    label = "Auto",
                    selected = state.ready && state.target == WearState.TARGET_AUTOMATIC,
                    onClick = { send(PhoneCommands.SET_AUTOMATIC) },
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(6.dp))

            val muted = state.ready && state.muted
            Button(
                onClick = { send(PhoneCommands.TOGGLE_MUTE) },
                colors = if (muted) {
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                } else {
                    ButtonDefaults.filledTonalButtonColors()
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (muted) "Unmute" else "Mute")
            }
        }
    }
}

@Composable
private fun ModeButton(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    if (selected) {
        Button(onClick = onClick, modifier = modifier) { Text(label, maxLines = 1) }
    } else {
        FilledTonalButton(onClick = onClick, modifier = modifier) { Text(label, maxLines = 1) }
    }
}

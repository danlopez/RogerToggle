package io.github.danlopez.rogertoggle.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.danlopez.rogertoggle.ble.Link
import io.github.danlopez.rogertoggle.ble.RogerCommand
import io.github.danlopez.rogertoggle.ble.RogerProtocol.Target
import io.github.danlopez.rogertoggle.ble.RogerState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(viewModel: DashboardViewModel, modifier: Modifier = Modifier) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val log by viewModel.log.collectAsStateWithLifecycle()
    val keepConnected by viewModel.keepConnected.collectAsStateWithLifecycle()
    val pointingOnConnect by viewModel.pointingOnConnect.collectAsStateWithLifecycle()
    val hasPermissions by viewModel.hasPermissions.collectAsStateWithLifecycle()

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { viewModel.refreshPermissions() }

    // Re-check on every return to the app: permissions can change in Settings.
    LifecycleResumeEffect(Unit) {
        viewModel.refreshPermissions()
        onPauseOrDispose { }
    }
    LaunchedEffect(Unit) {
        permissionLauncher.launch(
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.POST_NOTIFICATIONS
            )
        )
    }

    val controls: @Composable () -> Unit = {
        if (!hasPermissions) {
            PermissionCard(
                onGrant = {
                    permissionLauncher.launch(
                        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
                    )
                }
            )
        }
        StatusCard(
            state = state,
            keepConnected = keepConnected,
            onConnect = viewModel::connect,
            onDisconnect = viewModel::disconnect
        )
        ControlsCard(state = state, onCommand = viewModel::send)
        SettingCard(
            title = "Pointing mode on connect",
            description = if (pointingOnConnect) "Switches to Pointing each time the Roger connects"
            else "Leaves the Roger in whatever mode it is in",
            checked = pointingOnConnect,
            onCheckedChange = viewModel::setPointingOnConnect
        )
    }

    Scaffold(
        topBar = { CenterAlignedTopAppBar(title = { Text("RogerToggle", fontWeight = FontWeight.Bold) }) },
        modifier = modifier
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (maxWidth > 600.dp) {
                // Unfolded: controls on the left, protocol log on the right.
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) { controls() }
                    LogCard(
                        log = log,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    controls()
                    LogCard(
                        log = log,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(320.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionCard(onGrant: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .padding(16.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Bluetooth permission is needed to reach the Roger.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(12.dp))
            Button(onClick = onGrant) { Text("Grant") }
        }
    }
}

@Composable
private fun StatusCard(
    state: RogerState,
    keepConnected: Boolean,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit
) {
    val status = state.status
    val (linkText, linkColor) = when (state.link) {
        Link.READY -> "Connected" to MaterialTheme.colorScheme.primary
        Link.CONNECTING -> "Waiting for Roger" to MaterialTheme.colorScheme.tertiary
        Link.DISCONNECTED -> "Disconnected" to MaterialTheme.colorScheme.outline
    }
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(linkColor)
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(linkText, style = MaterialTheme.typography.titleMedium, color = linkColor)
                    state.deviceName?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (keepConnected && state.link != Link.DISCONNECTED) {
                    OutlinedButton(onClick = onDisconnect) { Text("Disconnect") }
                } else {
                    Button(onClick = onConnect) { Text("Connect") }
                }
            }

            state.error?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }

            if (status != null) {
                Text(
                    text = status.modeLabel,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                val detail = buildList {
                    if (status.auto) add("currently ${status.micMode.label.lowercase()}")
                    add(if (status.micMuted) "mic muted" else "mic live")
                }.joinToString(" · ")
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (status.micMuted) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    text = "Mode unknown until the Roger connects",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ControlsCard(state: RogerState, onCommand: (RogerCommand) -> Unit) {
    val status = state.status
    val muted = status?.micMuted == true
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ModeButton(
                    label = "Pointing",
                    selected = status?.target == Target.POINTING,
                    onClick = { onCommand(RogerCommand.SetMode(Target.POINTING)) },
                    modifier = Modifier.weight(1f)
                )
                ModeButton(
                    label = "Automatic",
                    selected = status?.target == Target.AUTOMATIC,
                    onClick = { onCommand(RogerCommand.SetMode(Target.AUTOMATIC)) },
                    modifier = Modifier.weight(1f)
                )
            }
            Button(
                onClick = { onCommand(RogerCommand.SetMuted(!muted)) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (muted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Icon(if (muted) Icons.Rounded.MicOff else Icons.Rounded.Mic, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (muted) "Unmute mic" else "Mute mic")
            }
            if (state.link != Link.READY) {
                Text(
                    text = "Not connected. A tap is sent as soon as the Roger connects, if that happens within a few seconds.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ModeButton(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    if (selected) {
        Button(onClick = onClick, modifier = modifier.height(52.dp)) { Text(label) }
    } else {
        FilledTonalButton(onClick = onClick, modifier = modifier.height(52.dp)) { Text(label) }
    }
}

@Composable
private fun SettingCard(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .padding(16.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

@Composable
private fun LogCard(log: List<String>, modifier: Modifier = Modifier) {
    val scroll = rememberScrollState()
    LaunchedEffect(log.size) { scroll.scrollTo(scroll.maxValue) }
    OutlinedCard(modifier = modifier) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("Protocol log", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll)
            ) {
                Text(
                    text = if (log.isEmpty()) "Nothing yet." else log.joinToString("\n"),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

package com.libra420t.rebootui

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ShizukuManager.init(this)

        setContent {
            RebootUiTheme {
                RebootUiScreen()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        ShizukuManager.refreshState(this)
    }
}

@Composable
fun RebootUiTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val darkTheme = isSystemInDarkTheme()
    val colorScheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = colorScheme, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RebootUiScreen() {
    val context = LocalContext.current
    val uiState by ShizukuManager.state.collectAsState()
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var requireConfirm by remember { mutableStateOf(AppPrefs.requireConfirmation(context)) }
    var showConfirmDialog by remember { mutableStateOf(false) }
    var isRestarting by remember { mutableStateOf(false) }

    fun triggerRestart() {
        scope.launch {
            isRestarting = true
            val result = ShizukuManager.executeRestart(context)
            isRestarting = false
            result.onFailure { err ->
                snackbarHostState.showSnackbar(err.message ?: "SystemUI restart failed")
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "RebootUI",
                        fontWeight = FontWeight.SemiBold
                    )
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            StatusCard(
                uiState = uiState,
                onRequestPermission = { ShizukuManager.requestPermission() },
                onOpenShizuku = { launchShizukuApp(context) }
            )

            Button(
                onClick = {
                    if (requireConfirm) showConfirmDialog = true else triggerRestart()
                },
                enabled = uiState.status == ShizukuStatus.READY && !isRestarting,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null)
                Spacer(Modifier.width(10.dp))
                Text(
                    text = if (isRestarting) "Restarting SystemUI..." else "Restart SystemUI",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Require confirmation",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Prompt before restarting from the main screen",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = requireConfirm,
                            onCheckedChange = {
                                requireConfirm = it
                                AppPrefs.setRequireConfirmation(context, it)
                            }
                        )
                    }

                    OutlinedButton(
                        onClick = { pinQuickRestartShortcut(context) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Pin One-Tap Home Screen Shortcut")
                    }
                }
            }

            Text(
                text = "Quick Triggers: Add the \"RebootUI\" tile from your Quick Settings editor, or long-press the RebootUI app icon for instant restarts.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.weight(1f))

            Text(
                text = "v${BuildConfig.VERSION_NAME} • Apache 2.0 • Zero tracking",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
        }
    }

    if (showConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showConfirmDialog = false },
            title = { Text("Restart SystemUI?") },
            text = {
                Text("Your status bar, navigation bar, and wallpaper will briefly reload and return to the lock screen.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showConfirmDialog = false
                        triggerRestart()
                    }
                ) {
                    Text("Restart")
                }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun StatusCard(
    uiState: ShizukuUiState,
    onRequestPermission: () -> Unit,
    onOpenShizuku: () -> Unit
) {
    val isReady = uiState.status == ShizukuStatus.READY
    val containerColor = if (isReady) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.errorContainer
    }

    val (title, subtitle) = when (uiState.status) {
        ShizukuStatus.READY -> "Shizuku Connected" to "Ready to restart SystemUI."
        ShizukuStatus.PERMISSION_DENIED -> "Authorization Needed" to "Grant RebootUI permission in Shizuku."
        ShizukuStatus.NOT_RUNNING -> "Shizuku Not Running" to "Start the Shizuku service via Wireless Debugging or root."
        ShizukuStatus.NOT_INSTALLED -> "Shizuku Not Installed" to "Install Shizuku to use RebootUI."
    }

    val modeLabel = when (uiState.privilegeMode) {
        PrivilegeMode.ROOT -> "Root • UID 0"
        PrivilegeMode.ADB_SHELL -> "ADB Shell • UID 2000"
        PrivilegeMode.UNKNOWN -> "No Privilege Binder"
    }

    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(containerColor = containerColor)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (isReady) Icons.Default.CheckCircle else Icons.Default.Warning,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall)
                }
            }

            AssistChip(
                onClick = {},
                enabled = false,
                label = { Text(modeLabel) }
            )

            when (uiState.status) {
                ShizukuStatus.PERMISSION_DENIED -> {
                    Button(onClick = onRequestPermission) {
                        Text("Grant Shizuku Permission")
                    }
                }
                ShizukuStatus.NOT_RUNNING -> {
                    OutlinedButton(onClick = onOpenShizuku) {
                        Text("Open Shizuku")
                    }
                }
                else -> Unit
            }
        }
    }
}

private fun launchShizukuApp(context: Context) {
    val intent = context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
    if (intent != null) {
        context.startActivity(intent)
    } else {
        Toast.makeText(context, "Shizuku app not found", Toast.LENGTH_SHORT).show()
    }
}

private fun pinQuickRestartShortcut(context: Context) {
    val shortcutManager = context.getSystemService(ShortcutManager::class.java)
    if (shortcutManager == null || !shortcutManager.isRequestPinShortcutSupported) {
        Toast.makeText(context, "Launcher does not support pinned shortcuts", Toast.LENGTH_SHORT).show()
        return
    }

    val intent = Intent(context, QuickRestartActivity::class.java).apply {
        action = "com.libra420t.rebootui.ACTION_QUICK_RESTART"
    }

    val shortcut = ShortcutInfo.Builder(context, "pinned_rebootui_trigger")
        .setShortLabel("Restart UI")
        .setLongLabel("Restart SystemUI Now")
        .setIcon(Icon.createWithResource(context, R.drawable.ic_restart_tile))
        .setIntent(intent)
        .build()

    shortcutManager.requestPinShortcut(shortcut, null)
}
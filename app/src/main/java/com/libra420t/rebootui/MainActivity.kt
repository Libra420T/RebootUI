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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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

private const val PINNED_SHORTCUT_ID = "pinned_rebootui_trigger"

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ShizukuManager.init(this)
        refreshPinnedShortcutIcon(this)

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
    var showKeepAliveConfirm by remember { mutableStateOf(false) }
    var keepAliveReport by remember { mutableStateOf<KeepAliveReport?>(null) }
    var isRestarting by remember { mutableStateOf(false) }
    var isApplyingFix by remember { mutableStateOf(false) }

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

    fun runKeepAliveFix() {
        scope.launch {
            isApplyingFix = true
            val result = ShizukuManager.applyKeepAliveFix(context)
            isApplyingFix = false
            result
                .onSuccess { report -> keepAliveReport = report }
                .onFailure { err ->
                    snackbarHostState.showSnackbar(err.message ?: "Keep-Alive Fix failed")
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            StatusCard(
                uiState = uiState,
                onRequestPermission = { ShizukuManager.requestPermission() },
                onOpenShizuku = { launchShizukuApp(context) }
            )

            if (uiState.droppedAfterRestart) {
                DropDetectedCard(
                    isShizukuReady = uiState.status == ShizukuStatus.READY,
                    isApplyingFix = isApplyingFix,
                    onOpenShizuku = { launchShizukuApp(context) },
                    onApplyFix = { showKeepAliveConfirm = true },
                    onDismiss = { ShizukuManager.dismissDropNotice(context) }
                )
            }

            Button(
                onClick = {
                    if (requireConfirm) showConfirmDialog = true else triggerRestart()
                },
                enabled = uiState.status == ShizukuStatus.READY && !isRestarting && !isApplyingFix,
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

                    HorizontalDivider()

                    OutlinedButton(
                        onClick = { pinQuickRestartShortcut(context) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Pin One-Tap Home Screen Shortcut")
                    }

                    OutlinedButton(
                        onClick = { showKeepAliveConfirm = true },
                        enabled = uiState.status == ShizukuStatus.READY &&
                            !uiState.keepAliveApplied &&
                            !isApplyingFix &&
                            !isRestarting,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = if (uiState.keepAliveApplied) Icons.Default.CheckCircle else Icons.Default.Build,
                            contentDescription = null
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            when {
                                isApplyingFix -> "Applying Keep-Alive Fix..."
                                uiState.keepAliveApplied -> "Keep-Alive Fix Applied"
                                else -> "Apply Shizuku Keep-Alive Fix"
                            }
                        )
                    }

                    Text(
                        text = if (uiState.keepAliveApplied) {
                            "Keep-Alive Fix is active. It will re-enable automatically if Shizuku ever drops after a restart."
                        } else {
                            "Optional workaround for devices where locking the screen stops Shizuku (such as One UI / Android 16+)."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Text(
                text = "Quick Triggers: Add the \"RebootUI\" tile from your Quick Settings editor, or long-press the RebootUI app icon for instant restarts.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(8.dp))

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

    if (showKeepAliveConfirm) {
        AlertDialog(
            onDismissRequest = { showKeepAliveConfirm = false },
            title = { Text("Apply Shizuku Keep-Alive Fix?") },
            text = {
                Text(
                    "RebootUI will attempt three system tweaks via Shizuku:\n\n" +
                        "• Enable USB debugging (adb_enabled = 1)\n" +
                        "• Set default unlocked USB mode to Charging / No data transfer (prevents USB resets on lock)\n" +
                        "• Exempt Shizuku from Doze battery restrictions\n\n" +
                        "When plugging into a PC later, select File Transfer from the USB notification if needed."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showKeepAliveConfirm = false
                        runKeepAliveFix()
                    }
                ) {
                    Text("Apply")
                }
            },
            dismissButton = {
                TextButton(onClick = { showKeepAliveConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    keepAliveReport?.let { report ->
        AlertDialog(
            onDismissRequest = { keepAliveReport = null },
            title = {
                Text(
                    if (report.allSucceeded) "Keep-Alive Fix Applied"
                    else "Keep-Alive Fix Results"
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    report.steps.forEach { step ->
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (step.success) Icons.Default.CheckCircle else Icons.Default.Warning,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = if (step.success) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.error
                                }
                            )
                            Column {
                                Text(
                                    text = step.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = step.detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (!report.allSucceeded) {
                        Text(
                            text = "Some firmware restricts shell changes. If Shizuku still stops after restarts, toggle USB Debugging / Default USB Configuration manually or enable Shizuku's Watchdog.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { keepAliveReport = null }) {
                    Text("Done")
                }
            }
        )
    }
}

@Composable
private fun DropDetectedCard(
    isShizukuReady: Boolean,
    isApplyingFix: Boolean,
    onOpenShizuku: () -> Unit,
    onApplyFix: () -> Unit,
    onDismiss: () -> Unit
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Shizuku stopped after restart",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Dismiss",
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Text(
                text = if (isShizukuReady) {
                    "Shizuku disconnected right after your last SystemUI restart. Tap below to apply the Keep-Alive Fix so it is less likely to drop on screen lock."
                } else {
                    "Your system likely stopped ADB/Shizuku when SystemUI locked the screen. Start Shizuku again, then return here to run the one-tap Keep-Alive Fix."
                },
                style = MaterialTheme.typography.bodySmall
            )

            if (isShizukuReady) {
                Button(
                    onClick = onApplyFix,
                    enabled = !isApplyingFix
                ) {
                    Text(if (isApplyingFix) "Applying..." else "Apply Keep-Alive Fix")
                }
            } else {
                OutlinedButton(onClick = onOpenShizuku) {
                    Text("Open Shizuku")
                }
            }
        }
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

private fun buildPinnedShortcut(context: Context): ShortcutInfo {
    val intent = Intent(context, QuickRestartActivity::class.java).apply {
        action = "com.libra420t.rebootui.ACTION_QUICK_RESTART"
    }
    return ShortcutInfo.Builder(context, PINNED_SHORTCUT_ID)
        .setShortLabel("Restart UI")
        .setLongLabel("Restart SystemUI Now")
        .setIcon(Icon.createWithResource(context, R.mipmap.ic_launcher))
        .setIntent(intent)
        .build()
}

private fun refreshPinnedShortcutIcon(context: Context) {
    val shortcutManager = context.getSystemService(ShortcutManager::class.java) ?: return
    val alreadyPinned = shortcutManager.pinnedShortcuts.any { it.id == PINNED_SHORTCUT_ID }
    if (alreadyPinned) {
        runCatching {
            shortcutManager.updateShortcuts(listOf(buildPinnedShortcut(context)))
        }
    }
}

private fun pinQuickRestartShortcut(context: Context) {
    val shortcutManager = context.getSystemService(ShortcutManager::class.java)
    if (shortcutManager == null || !shortcutManager.isRequestPinShortcutSupported) {
        Toast.makeText(context, "Launcher does not support pinned shortcuts", Toast.LENGTH_SHORT).show()
        return
    }

    val shortcut = buildPinnedShortcut(context)
    val alreadyPinned = shortcutManager.pinnedShortcuts.any { it.id == PINNED_SHORTCUT_ID }
    if (alreadyPinned) {
        shortcutManager.updateShortcuts(listOf(shortcut))
        Toast.makeText(context, "Home screen shortcut icon updated", Toast.LENGTH_SHORT).show()
    } else {
        shortcutManager.requestPinShortcut(shortcut, null)
    }
}
package com.tempchat.app

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.core.app.ActivityCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tempchat.app.bluetooth.BluetoothAvailability
import com.tempchat.app.bluetooth.BluetoothPermissionHelper
import com.tempchat.app.session.ConnectionStatus
import com.tempchat.app.session.SessionRole
import com.tempchat.app.ui.home.HomeScreen
import com.tempchat.app.ui.session.ConnectedSessionScreen
import com.tempchat.app.ui.session.SessionSetupScreen
import com.tempchat.app.ui.theme.TempChatTheme

class MainActivity : ComponentActivity() {

    private var requestedRoleForPermissions: SessionRole = SessionRole.NONE

    private val app: TempChatApp
        get() = application as TempChatApp

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val role = requestedRoleForPermissions
        requestedRoleForPermissions = SessionRole.NONE
        if (role == SessionRole.NONE) return@registerForActivityResult

        val granted = results.values.all { it } &&
            BluetoothPermissionHelper.hasAllPermissions(this, role)

        val permanentlyDenied = !granted && results.entries.any { (permission, isGranted) ->
            !isGranted && !ActivityCompat.shouldShowRequestPermissionRationale(this, permission)
        }
        app.sessionManager.onPermissionsResult(
            role = role,
            granted = granted,
            permanentlyDenied = permanentlyDenied,
        )
    }

    private val enableBluetoothLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val state = app.sessionManager.uiState.value
        val enabled = app.bluetoothController.checkAvailability() == BluetoothAvailability.READY
        val hasPermissions = BluetoothPermissionHelper.hasAllPermissions(this, state.activeRole)
        app.sessionManager.onBluetoothEnableResult(
            role = state.activeRole,
            enabled = enabled,
            hasRequiredPermissions = hasPermissions,
        )
    }

    private val discoverableLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        // System dialog handles discoverability result directly.
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            TempChatTheme {
                val uiState by app.sessionManager.uiState.collectAsStateWithLifecycle()

                when (uiState.connectionStatus) {
                    ConnectionStatus.IDLE -> HomeScreen(
                        uiState = uiState,
                        onCreateSessionClick = { launchRoleStart(SessionRole.HOST) },
                        onJoinSessionClick = { launchRoleStart(SessionRole.PARTICIPANT) },
                        onRetryCleanupClick = { app.sessionManager.runStartupCleanup() },
                        onConfirmPermissionRationale = { role ->
                            app.sessionManager.clearPendingPermissionPrompt()
                            requestBluetoothPermissions(role)
                        },
                        onDismissPermissionRationale = {
                            app.sessionManager.dismissPermissionRationale()
                        },
                        onEnableBluetoothClick = { requestEnableBluetooth() },
                        onOpenSettingsClick = { openAppSettings() },
                        onDismissNoticeClick = { app.sessionManager.dismissNotice() },
                    )

                    ConnectionStatus.WAITING,
                    ConnectionStatus.SEARCHING,
                    ConnectionStatus.CONNECTING -> SessionSetupScreen(
                        uiState = uiState,
                        onMakeDiscoverableClick = { requestDiscoverable() },
                        onStartScanClick = { app.sessionManager.startDeviceDiscovery() },
                        onStopScanClick = { app.sessionManager.stopDeviceDiscovery() },
                        onDeviceClick = { device -> app.sessionManager.connectToDevice(device) },
                        onCancelClick = { app.sessionManager.cancelSetupOrDiscovery() },
                    )

                    ConnectionStatus.CONNECTED,
                    ConnectionStatus.DISCONNECTED,
                    ConnectionStatus.ENDED -> ConnectedSessionScreen(
                        uiState = uiState,
                        onSendTextClick = { text -> app.sessionManager.sendTextMessage(text) },
                        onEndSessionConfirmed = { app.sessionManager.endSession() },
                        onBackHomeClick = { app.sessionManager.returnToHome() },
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) {
            app.sessionManager.endSession()
        }
    }

    private fun launchRoleStart(role: SessionRole) {
        val hasPermissions = BluetoothPermissionHelper.hasAllPermissions(this, role)
        app.sessionManager.startRoleEntry(role = role, hasRequiredPermissions = hasPermissions)
    }

    private fun requestBluetoothPermissions(role: SessionRole) {
        val permissions = BluetoothPermissionHelper.requiredPermissions(role)
        if (permissions.isEmpty()) {
            app.sessionManager.onPermissionsResult(role = role, granted = true, permanentlyDenied = false)
            return
        }
        requestedRoleForPermissions = role
        permissionLauncher.launch(permissions.toTypedArray())
    }

    private fun requestEnableBluetooth() {
        val intent = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)
        enableBluetoothLauncher.launch(intent)
    }

    private fun requestDiscoverable() {
        val intent = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
            putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120)
        }
        discoverableLauncher.launch(intent)
    }

    private fun openAppSettings() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", packageName, null),
        )
        startActivity(intent)
    }
}

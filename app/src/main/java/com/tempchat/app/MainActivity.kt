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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.ActivityCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.tempchat.app.bluetooth.BluetoothAvailability
import com.tempchat.app.bluetooth.BluetoothPermissionHelper
import com.tempchat.app.protocol.AttachmentMetadata
import com.tempchat.app.session.ConnectionStatus
import com.tempchat.app.session.SessionRole
import com.tempchat.app.transfer.AttachmentFileHelper
import com.tempchat.app.transfer.PreparedAttachmentResult
import com.tempchat.app.ui.home.HomeScreen
import com.tempchat.app.ui.session.ConnectedSessionScreen
import com.tempchat.app.ui.session.SessionSetupScreen
import com.tempchat.app.ui.theme.TempChatTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private var requestedRoleForPermissions: SessionRole = SessionRole.NONE
    private var pendingOutgoingFile by mutableStateOf<PendingOutgoingFile?>(null)

    private data class PendingOutgoingFile(
        val metadata: AttachmentMetadata,
        val uri: Uri,
    )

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

    private val openDocumentLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                AttachmentFileHelper.inspectDocumentUri(contentResolver, uri)
            }
            when (result) {
                is PreparedAttachmentResult.Ready -> {
                    pendingOutgoingFile = PendingOutgoingFile(result.metadata, result.uri)
                }

                is PreparedAttachmentResult.Invalid -> {
                    app.sessionManager.reportUiError(result.message)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            TempChatTheme {
                val uiState by app.sessionManager.uiState.collectAsStateWithLifecycle()

                when (uiState.connectionStatus) {
                    ConnectionStatus.IDLE -> {
                        pendingOutgoingFile = null
                        HomeScreen(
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
                    }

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
                    ConnectionStatus.ENDED -> {
                        if (uiState.connectionStatus != ConnectionStatus.CONNECTED) {
                            pendingOutgoingFile = null
                        }
                        ConnectedSessionScreen(
                            uiState = uiState,
                            pendingAttachmentPreview = pendingOutgoingFile?.metadata,
                            onConfirmSendAttachment = {
                                val selected = pendingOutgoingFile ?: return@ConnectedSessionScreen
                                pendingOutgoingFile = null
                                app.sessionManager.sendAttachment(selected.metadata) { destFile ->
                                    AttachmentFileHelper.copyUriToTempFile(
                                        contentResolver = contentResolver,
                                        uri = selected.uri,
                                        destinationFile = destFile,
                                        expectedSizeBytes = selected.metadata.sizeBytes,
                                    )
                                }
                            },
                            onDismissAttachmentPreview = { pendingOutgoingFile = null },
                            onPickFileClick = { openDocumentLauncher.launch(arrayOf("*/*")) },
                            onSendTextClick = { text -> app.sessionManager.sendTextMessage(text) },
                            onAcceptAttachment = { id -> app.sessionManager.acceptIncomingAttachment(id) },
                            onRejectAttachment = { id -> app.sessionManager.rejectIncomingAttachment(id) },
                            onCancelTransfer = { id -> app.sessionManager.cancelAttachmentTransfer(id) },
                            onEndSessionConfirmed = { app.sessionManager.endSession() },
                            onBackHomeClick = { app.sessionManager.returnToHome() },
                        )
                    }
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

package com.tempchat.app

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.tempchat.app.bluetooth.BluetoothAvailability
import com.tempchat.app.bluetooth.BluetoothPermissionHelper
import com.tempchat.app.media.PhotoMediaHelper
import com.tempchat.app.media.VoiceRecordingStopResult
import com.tempchat.app.protocol.AttachmentKind
import com.tempchat.app.protocol.AttachmentMetadata
import com.tempchat.app.session.ConnectionStatus
import com.tempchat.app.session.SessionRole
import com.tempchat.app.transfer.AttachmentFileHelper
import com.tempchat.app.transfer.PreparedAttachmentResult
import com.tempchat.app.ui.camera.CapturedPhotoPreview
import com.tempchat.app.ui.camera.InAppCameraScreen
import com.tempchat.app.ui.home.HomeScreen
import com.tempchat.app.ui.home.LandingScreen
import com.tempchat.app.ui.session.ConnectedSessionScreen
import com.tempchat.app.ui.session.SessionSetupScreen
import com.tempchat.app.ui.session.VoiceNotePreviewUi
import com.tempchat.app.ui.theme.TempChatTheme
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private var requestedRoleForPermissions: SessionRole = SessionRole.NONE
    private var pendingSaveAttachmentId: String? = null
    private var pendingOutgoingFile by mutableStateOf<PendingOutgoingFile?>(null)
    private var pendingVoiceNote by mutableStateOf<VoiceNotePreviewUi?>(null)
    private var isRecordingVoiceNote by mutableStateOf(false)
    private var recordingElapsedMillis by mutableLongStateOf(0L)
    private var showMicRationaleDialog by mutableStateOf(false)
    private var showCameraRationaleDialog by mutableStateOf(false)
    private var mediaPermissionPermanentlyDenied by mutableStateOf(false)
    private var showCameraScreen by mutableStateOf(false)
    private var showSessionHub by mutableStateOf(false)
    private var isDarkTheme by mutableStateOf(false)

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

    private val recordAudioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            mediaPermissionPermanentlyDenied = false
            beginVoiceRecording()
        } else {
            val permanentlyDenied = !ActivityCompat.shouldShowRequestPermissionRationale(
                this,
                Manifest.permission.RECORD_AUDIO,
            )
            mediaPermissionPermanentlyDenied = permanentlyDenied
            app.sessionManager.reportUiError(
                getString(
                    if (permanentlyDenied) {
                        R.string.mic_permanently_denied_message
                    } else {
                        R.string.mic_denied_message
                    }
                )
            )
        }
    }

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            mediaPermissionPermanentlyDenied = false
            showCameraScreen = true
        } else {
            val permanentlyDenied = !ActivityCompat.shouldShowRequestPermissionRationale(
                this,
                Manifest.permission.CAMERA,
            )
            mediaPermissionPermanentlyDenied = permanentlyDenied
            app.sessionManager.reportUiError(
                getString(
                    if (permanentlyDenied) {
                        R.string.camera_permanently_denied_message
                    } else {
                        R.string.camera_denied_message
                    }
                )
            )
        }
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

    private val createDocumentLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        val attachmentId = pendingSaveAttachmentId
        pendingSaveAttachmentId = null
        if (uri == null || attachmentId == null) return@registerForActivityResult
        app.sessionManager.exportAttachment(attachmentId) { sourceFile ->
            AttachmentFileHelper.exportTempFileToUri(contentResolver, sourceFile, uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        isDarkTheme = loadSavedDarkThemePreference()

        setContent {
            TempChatTheme(darkTheme = isDarkTheme) {
                val uiState by app.sessionManager.uiState.collectAsStateWithLifecycle()
                val playbackState by app.voiceNotePlayer.playbackState.collectAsStateWithLifecycle()

                LaunchedEffect(isRecordingVoiceNote) {
                    if (isRecordingVoiceNote) {
                        recordingElapsedMillis = 0L
                        val start = System.currentTimeMillis()
                        while (isActive && isRecordingVoiceNote) {
                            recordingElapsedMillis = System.currentTimeMillis() - start
                            delay(250L)
                        }
                    }
                }

                LaunchedEffect(uiState.connectionStatus) {
                    if (uiState.connectionStatus != ConnectionStatus.CONNECTED) {
                        cleanupLocalMediaUiState()
                    }
                }

                when (uiState.connectionStatus) {
                    ConnectionStatus.IDLE -> {
                        if (!showSessionHub) {
                            LandingScreen(
                                uiState = uiState,
                                isDarkTheme = isDarkTheme,
                                onToggleTheme = { toggleAppTheme() },
                                onStartChatClick = {
                                    app.sessionManager.dismissPreviousSessionNotice()
                                    showSessionHub = true
                                },
                                onRetryCleanupClick = { app.sessionManager.runStartupCleanup() },
                                onDismissPreviousSessionNotice = {
                                    app.sessionManager.dismissPreviousSessionNotice()
                                },
                            )
                        } else {
                            BackHandler(enabled = true) {
                                showSessionHub = false
                            }
                            HomeScreen(
                                uiState = uiState,
                                isDarkTheme = isDarkTheme,
                                onToggleTheme = { toggleAppTheme() },
                                onBackToLandingClick = { showSessionHub = false },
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
                        if (showCameraScreen && uiState.connectionStatus == ConnectionStatus.CONNECTED) {
                            InAppCameraScreen(
                                storageCleaner = app.tempStorageManager,
                                onSendPhoto = { captured ->
                                    showCameraScreen = false
                                    sendCapturedPhoto(captured)
                                },
                                onCloseCamera = {
                                    showCameraScreen = false
                                },
                            )
                        } else {
                            ConnectedSessionScreen(
                                uiState = uiState,
                                playbackState = playbackState,
                                isRecordingVoiceNote = isRecordingVoiceNote,
                                recordingElapsedMillis = recordingElapsedMillis,
                                showMicRationaleDialog = showMicRationaleDialog,
                                showCameraRationaleDialog = showCameraRationaleDialog,
                                mediaPermissionPermanentlyDenied = mediaPermissionPermanentlyDenied,
                                pendingVoiceNotePreview = pendingVoiceNote,
                                pendingAttachmentPreview = pendingOutgoingFile?.metadata,
                                onConfirmMicRationale = {
                                    showMicRationaleDialog = false
                                    recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                },
                                onDismissMicRationale = { showMicRationaleDialog = false },
                                onConfirmCameraRationale = {
                                    showCameraRationaleDialog = false
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                },
                                onDismissCameraRationale = { showCameraRationaleDialog = false },
                                onOpenSettingsClick = { openAppSettings() },
                                onStartVoiceRecordClick = { handleVoiceRecordButtonClick() },
                                onStopVoiceRecordClick = { stopVoiceRecordingForPreview() },
                                onCancelVoiceRecordClick = { cancelVoiceRecording() },
                                onOpenCameraClick = { handleOpenCameraButtonClick() },
                                onToggleVoicePlayClick = { itemId, path, fallbackDuration ->
                                    app.voiceNotePlayer.togglePlayback(itemId, path, fallbackDuration)
                                },
                                onConfirmSendVoiceNote = { confirmSendVoiceNote() },
                                onDiscardVoiceNotePreview = { discardPendingVoiceNote() },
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
                                onSaveAttachmentToDevice = { item ->
                                    pendingSaveAttachmentId = item.id
                                    createDocumentLauncher.launch(item.metadata.fileName)
                                },
                                onEndSessionConfirmed = {
                                    cleanupLocalMediaUiState()
                                    app.sessionManager.endSession()
                                },
                                onBackHomeClick = {
                                    cleanupLocalMediaUiState()
                                    showSessionHub = false
                                    app.sessionManager.returnToHome()
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) {
            cleanupLocalMediaUiState()
            app.sessionManager.endSession()
        }
    }

    private fun handleVoiceRecordButtonClick() {
        if (!app.voiceNoteRecorder.hasMicrophoneHardware()) {
            app.sessionManager.reportUiError("Perangkat ini tidak memiliki mikrofon yang tersedia.")
            return
        }
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED

        if (granted) {
            mediaPermissionPermanentlyDenied = false
            beginVoiceRecording()
        } else {
            showMicRationaleDialog = true
        }
    }

    private fun handleOpenCameraButtonClick() {
        if (!PhotoMediaHelper.hasCameraHardware(this)) {
            app.sessionManager.reportUiError(getString(R.string.camera_unavailable_message))
            return
        }
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED

        if (granted) {
            mediaPermissionPermanentlyDenied = false
            app.voiceNotePlayer.stop()
            showCameraScreen = true
        } else {
            showCameraRationaleDialog = true
        }
    }

    private fun sendCapturedPhoto(captured: CapturedPhotoPreview) {
        val sourceFile = File(captured.filePath)
        val metadata = AttachmentMetadata(
            id = UUID.randomUUID().toString(),
            fileName = "foto_${System.currentTimeMillis()}.jpg",
            mimeType = "image/jpeg",
            sizeBytes = captured.sizeBytes,
            kind = AttachmentKind.PHOTO,
        )
        app.sessionManager.sendAttachment(metadata) { destFile ->
            FileInputStream(sourceFile).use { input ->
                FileOutputStream(destFile).use { output ->
                    input.copyTo(output)
                }
            }
            app.tempStorageManager.deleteTempFile(sourceFile.absolutePath)
        }
    }

    private fun beginVoiceRecording() {
        app.voiceNotePlayer.stop()
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                app.voiceNoteRecorder.startRecording()
            }
            result.fold(
                onSuccess = {
                    isRecordingVoiceNote = true
                },
                onFailure = { error ->
                    isRecordingVoiceNote = false
                    app.sessionManager.reportUiError(
                        error.message ?: "Gagal memulai perekaman suara."
                    )
                },
            )
        }
    }

    private fun stopVoiceRecordingForPreview() {
        isRecordingVoiceNote = false
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                app.voiceNoteRecorder.stopRecording()
            }
            when (result) {
                is VoiceRecordingStopResult.Recorded -> {
                    pendingVoiceNote = VoiceNotePreviewUi(
                        filePath = result.file.absolutePath,
                        durationMillis = result.durationMillis,
                        sizeBytes = result.sizeBytes,
                    )
                }

                is VoiceRecordingStopResult.Invalid -> {
                    app.sessionManager.reportUiError(result.message)
                }
            }
        }
    }

    private fun cancelVoiceRecording() {
        isRecordingVoiceNote = false
        lifecycleScope.launch {
            app.voiceNoteRecorder.cancelRecording()
        }
    }

    private fun discardPendingVoiceNote() {
        app.voiceNotePlayer.stop()
        val preview = pendingVoiceNote ?: return
        pendingVoiceNote = null
        lifecycleScope.launch(Dispatchers.IO) {
            app.tempStorageManager.deleteTempFile(preview.filePath)
        }
    }

    private fun confirmSendVoiceNote() {
        app.voiceNotePlayer.stop()
        val preview = pendingVoiceNote ?: return
        pendingVoiceNote = null
        val sourceFile = File(preview.filePath)
        val metadata = AttachmentMetadata(
            id = UUID.randomUUID().toString(),
            fileName = "voice_note_${System.currentTimeMillis()}.m4a",
            mimeType = "audio/mp4",
            sizeBytes = preview.sizeBytes,
            kind = AttachmentKind.VOICE_NOTE,
            durationMillis = preview.durationMillis,
        )
        app.sessionManager.sendAttachment(metadata) { destFile ->
            FileInputStream(sourceFile).use { input ->
                FileOutputStream(destFile).use { output ->
                    input.copyTo(output)
                }
            }
            app.tempStorageManager.deleteTempFile(sourceFile.absolutePath)
        }
    }

    private fun cleanupLocalMediaUiState() {
        app.voiceNotePlayer.stop()
        showCameraScreen = false
        showCameraRationaleDialog = false
        showMicRationaleDialog = false
        pendingSaveAttachmentId = null
        if (isRecordingVoiceNote) {
            isRecordingVoiceNote = false
            lifecycleScope.launch(Dispatchers.IO) {
                app.voiceNoteRecorder.cancelRecording()
            }
        }
        val preview = pendingVoiceNote
        if (preview != null) {
            pendingVoiceNote = null
            lifecycleScope.launch(Dispatchers.IO) {
                app.tempStorageManager.deleteTempFile(preview.filePath)
            }
        }
        pendingOutgoingFile = null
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

    private fun loadSavedDarkThemePreference(): Boolean {
        val prefs = getSharedPreferences(THEME_PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.contains(KEY_DARK_THEME)) {
            return prefs.getBoolean(KEY_DARK_THEME, false)
        }
        val nightMask = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return nightMask == Configuration.UI_MODE_NIGHT_YES
    }

    private fun toggleAppTheme() {
        val next = !isDarkTheme
        isDarkTheme = next
        getSharedPreferences(THEME_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DARK_THEME, next)
            .apply()
    }

    companion object {
        private const val THEME_PREFS_NAME = "tempchat_ui_prefs"
        private const val KEY_DARK_THEME = "dark_theme_enabled"
    }
}

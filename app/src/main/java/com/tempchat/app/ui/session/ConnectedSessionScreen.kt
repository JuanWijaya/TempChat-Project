package com.tempchat.app.ui.session

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tempchat.app.R
import com.tempchat.app.media.PhotoMediaHelper
import com.tempchat.app.media.VoiceNoteRecorder
import com.tempchat.app.media.VoicePlaybackState
import com.tempchat.app.protocol.AttachmentKind
import com.tempchat.app.protocol.AttachmentMetadata
import com.tempchat.app.session.AttachmentMessageItem
import com.tempchat.app.session.AttachmentTransferStatus
import com.tempchat.app.session.ConnectionStatus
import com.tempchat.app.session.ExportStatus
import com.tempchat.app.session.MessageDeliveryStatus
import com.tempchat.app.session.MessageSender
import com.tempchat.app.session.SessionUiState
import com.tempchat.app.session.TextMessageItem
import com.tempchat.app.transfer.AttachmentFileHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class VoiceNotePreviewUi(
    val filePath: String,
    val durationMillis: Long,
    val sizeBytes: Long,
)

private data class PhotoViewerTarget(
    val filePath: String,
    val title: String,
)

@Composable
fun ConnectedSessionScreen(
    uiState: SessionUiState,
    playbackState: VoicePlaybackState,
    isRecordingVoiceNote: Boolean,
    recordingElapsedMillis: Long,
    showMicRationaleDialog: Boolean,
    showCameraRationaleDialog: Boolean,
    mediaPermissionPermanentlyDenied: Boolean,
    pendingVoiceNotePreview: VoiceNotePreviewUi?,
    pendingAttachmentPreview: AttachmentMetadata?,
    onConfirmMicRationale: () -> Unit,
    onDismissMicRationale: () -> Unit,
    onConfirmCameraRationale: () -> Unit,
    onDismissCameraRationale: () -> Unit,
    onOpenSettingsClick: () -> Unit,
    onStartVoiceRecordClick: () -> Unit,
    onStopVoiceRecordClick: () -> Unit,
    onCancelVoiceRecordClick: () -> Unit,
    onOpenCameraClick: () -> Unit,
    onToggleVoicePlayClick: (itemId: String, filePath: String, fallbackDurationMillis: Long) -> Unit,
    onConfirmSendVoiceNote: () -> Unit,
    onDiscardVoiceNotePreview: () -> Unit,
    onConfirmSendAttachment: () -> Unit,
    onDismissAttachmentPreview: () -> Unit,
    onPickFileClick: () -> Unit,
    onSendTextClick: (String) -> Unit,
    onAcceptAttachment: (String) -> Unit,
    onRejectAttachment: (String) -> Unit,
    onCancelTransfer: (String) -> Unit,
    onSaveAttachmentToDevice: (AttachmentMessageItem) -> Unit,
    onEndSessionConfirmed: () -> Unit,
    onBackHomeClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showEndConfirmDialog by rememberSaveable { mutableStateOf(false) }
    var draftMessage by rememberSaveable { mutableStateOf("") }
    var activePhotoViewer by rememberSaveable { mutableStateOf<String?>(null) }
    var activePhotoViewerTitle by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(uiState.timelineItems.size) {
        if (uiState.timelineItems.isNotEmpty()) {
            listState.animateScrollToItem(uiState.timelineItems.lastIndex)
        }
    }

    LaunchedEffect(uiState.connectionStatus) {
        if (uiState.connectionStatus != ConnectionStatus.CONNECTED) {
            activePhotoViewer = null
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SessionHeaderBar(
                    uiState = uiState,
                    onEndSessionClick = { showEndConfirmDialog = true },
                )

                when (uiState.connectionStatus) {
                    ConnectionStatus.CONNECTED -> {
                        val peerDisplayName = uiState.connectedPeerName
                            .orEmpty()
                            .ifBlank { "Perangkat Bluetooth" }

                        val errorBannerText = uiState.statusMessage ?: playbackState.errorMessage
                        if (!errorBannerText.isNullOrBlank()) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.errorContainer,
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = errorBannerText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                    )
                                    if (mediaPermissionPermanentlyDenied) {
                                        TextButton(
                                            onClick = onOpenSettingsClick,
                                            modifier = Modifier.heightIn(min = 44.dp),
                                        ) {
                                            Text(
                                                text = stringResource(R.string.action_open_settings),
                                                color = MaterialTheme.colorScheme.onErrorContainer,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (uiState.timelineItems.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                contentAlignment = Alignment.Center,
                            ) {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = MaterialTheme.shapes.large,
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(20.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = stringResource(
                                                R.string.chat_empty_title,
                                                peerDisplayName,
                                            ),
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = stringResource(R.string.chat_empty_body),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        } else {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                contentPadding = PaddingValues(vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(
                                    items = uiState.timelineItems,
                                    key = { it.id },
                                ) { item ->
                                    when (item) {
                                        is TextMessageItem -> ChatMessageBubble(
                                            message = item,
                                            peerName = peerDisplayName,
                                        )

                                        is AttachmentMessageItem -> AttachmentCardBubble(
                                            item = item,
                                            peerName = peerDisplayName,
                                            canAcceptNewTransfer = !uiState.hasActiveIncomingTransfer,
                                            playbackState = playbackState,
                                            onToggleVoicePlay = { path ->
                                                onToggleVoicePlayClick(
                                                    item.id,
                                                    path,
                                                    item.metadata.durationMillis ?: 0L,
                                                )
                                            },
                                            onOpenPhoto = { path ->
                                                activePhotoViewer = path
                                                activePhotoViewerTitle = item.metadata.fileName
                                            },
                                            onAccept = { onAcceptAttachment(item.id) },
                                            onReject = { onRejectAttachment(item.id) },
                                            onCancel = { onCancelTransfer(item.id) },
                                            onSaveToDevice = { onSaveAttachmentToDevice(item) },
                                        )
                                    }
                                }
                            }
                        }

                        if (isRecordingVoiceNote) {
                            VoiceRecordingBar(
                                elapsedMillis = recordingElapsedMillis,
                                onCancelRecording = onCancelVoiceRecordClick,
                                onStopRecording = onStopVoiceRecordClick,
                            )
                        } else {
                            ChatComposerBar(
                                draftText = draftMessage,
                                mediaAttachEnabled = !uiState.isStagingAttachment && pendingVoiceNotePreview == null,
                                onDraftChange = { draftMessage = it },
                                onPickFileClick = onPickFileClick,
                                onRecordVoiceNoteClick = onStartVoiceRecordClick,
                                onOpenCameraClick = onOpenCameraClick,
                                onSend = {
                                    val trimmed = draftMessage.trim()
                                    if (trimmed.isNotEmpty()) {
                                        onSendTextClick(trimmed)
                                        draftMessage = ""
                                    }
                                },
                            )
                        }
                    }

                    ConnectionStatus.DISCONNECTED, ConnectionStatus.ENDED -> {
                        val noticeText = when {
                            !uiState.statusMessage.isNullOrBlank() -> uiState.statusMessage
                            uiState.connectionStatus == ConnectionStatus.DISCONNECTED ->
                                stringResource(R.string.disconnected_notice)
                            else -> stringResource(R.string.ended_notice)
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                Text(
                                    text = noticeText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Button(
                                    onClick = onBackHomeClick,
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.action_back_home),
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                }
                            }
                        }
                    }

                    else -> Unit
                }
            }
        }
    }

    if (showMicRationaleDialog) {
        PermissionExplanationDialog(
            title = stringResource(R.string.mic_rationale_title),
            body = stringResource(R.string.mic_rationale_body),
            onConfirm = onConfirmMicRationale,
            onDismiss = onDismissMicRationale,
        )
    }

    if (showCameraRationaleDialog) {
        PermissionExplanationDialog(
            title = stringResource(R.string.camera_rationale_title),
            body = stringResource(R.string.camera_rationale_body),
            onConfirm = onConfirmCameraRationale,
            onDismiss = onDismissCameraRationale,
        )
    }

    if (pendingVoiceNotePreview != null) {
        VoiceNotePreviewDialog(
            preview = pendingVoiceNotePreview,
            playbackState = playbackState,
            onTogglePlay = {
                onToggleVoicePlayClick(
                    PREVIEW_PLAYBACK_ID,
                    pendingVoiceNotePreview.filePath,
                    pendingVoiceNotePreview.durationMillis,
                )
            },
            onSend = onConfirmSendVoiceNote,
            onDiscard = onDiscardVoiceNotePreview,
        )
    }

    if (pendingAttachmentPreview != null) {
        AttachmentPreSendDialog(
            metadata = pendingAttachmentPreview,
            onConfirmSend = onConfirmSendAttachment,
            onDismiss = onDismissAttachmentPreview,
        )
    }

    val viewerPath = activePhotoViewer
    if (viewerPath != null) {
        PhotoFullViewerDialog(
            target = PhotoViewerTarget(viewerPath, activePhotoViewerTitle),
            onDismiss = { activePhotoViewer = null },
        )
    }

    if (showEndConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showEndConfirmDialog = false },
            title = {
                Text(
                    text = stringResource(R.string.end_session_confirm_title),
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.end_session_confirm_body),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            dismissButton = {
                TextButton(
                    onClick = { showEndConfirmDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showEndConfirmDialog = false
                        onEndSessionConfirmed()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(text = stringResource(R.string.action_confirm_yes))
                }
            },
        )
    }
}

@Composable
private fun SessionHeaderBar(
    uiState: SessionUiState,
    onEndSessionClick: () -> Unit,
) {
    val statusText = when (uiState.connectionStatus) {
        ConnectionStatus.CONNECTED -> stringResource(R.string.status_connected)
        ConnectionStatus.DISCONNECTED -> stringResource(R.string.status_disconnected)
        ConnectionStatus.ENDED -> stringResource(R.string.status_ended)
        else -> ""
    }
    val dotColor = when (uiState.connectionStatus) {
        ConnectionStatus.CONNECTED -> MaterialTheme.colorScheme.primary
        ConnectionStatus.DISCONNECTED -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val peer = uiState.connectedPeerName
                    if (uiState.connectionStatus == ConnectionStatus.CONNECTED && !peer.isNullOrBlank()) {
                        Text(
                            text = peer,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (uiState.connectionStatus == ConnectionStatus.CONNECTED) {
                OutlinedButton(
                    onClick = onEndSessionClick,
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                    modifier = Modifier.heightIn(min = 44.dp),
                ) {
                    Text(
                        text = stringResource(R.string.action_end_session),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatMessageBubble(
    message: TextMessageItem,
    peerName: String,
) {
    val isLocal = message.sender == MessageSender.LOCAL
    val bubbleShape = if (isLocal) {
        RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp, bottomStart = 14.dp, bottomEnd = 4.dp)
    } else {
        RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp, bottomStart = 4.dp, bottomEnd = 14.dp)
    }
    val containerColor = if (isLocal) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surface
    }
    val contentColor = if (isLocal) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val borderStroke = if (isLocal) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline)

    val senderLabel = if (isLocal) {
        stringResource(R.string.chat_sender_local)
    } else {
        peerName
    }
    val deliverySuffix = when (message.deliveryStatus) {
        MessageDeliveryStatus.SENDING -> " · ${stringResource(R.string.chat_status_sending)}"
        MessageDeliveryStatus.FAILED -> " · ${stringResource(R.string.chat_status_failed)}"
        MessageDeliveryStatus.SENT -> ""
    }
    val timeText = formatMessageTime(message.timestampMillis) + deliverySuffix

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isLocal) Arrangement.End else Arrangement.Start,
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 300.dp),
            shape = bubbleShape,
            color = containerColor,
            border = borderStroke,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = senderLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isLocal) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = contentColor,
                )
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (message.deliveryStatus == MessageDeliveryStatus.FAILED) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

@Composable
private fun AttachmentCardBubble(
    item: AttachmentMessageItem,
    peerName: String,
    canAcceptNewTransfer: Boolean,
    playbackState: VoicePlaybackState,
    onToggleVoicePlay: (String) -> Unit,
    onOpenPhoto: (String) -> Unit,
    onAccept: () -> Unit,
    onReject: () -> Unit,
    onCancel: () -> Unit,
    onSaveToDevice: () -> Unit,
) {
    val isLocal = item.sender == MessageSender.LOCAL
    val senderLabel = if (isLocal) stringResource(R.string.chat_sender_local) else peerName
    val kindLabel = when (item.metadata.kind) {
        AttachmentKind.FILE -> "File"
        AttachmentKind.VOICE_NOTE -> "Voice note"
        AttachmentKind.PHOTO -> "Foto"
    }
    val sizeText = AttachmentFileHelper.formatByteSize(item.metadata.sizeBytes)
    val durationLabel = item.metadata.durationMillis?.let {
        " · Durasi ${VoiceNoteRecorder.formatDuration(it)}"
    }.orEmpty()

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isLocal) Arrangement.End else Arrangement.Start,
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 320.dp),
            shape = MaterialTheme.shapes.large,
            color = if (isLocal) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surface
            },
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "$kindLabel · $senderLabel",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )

                Text(
                    text = item.metadata.fileName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                Text(
                    text = "$sizeText$durationLabel · ${item.metadata.mimeType}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                when (item.transferStatus) {
                    AttachmentTransferStatus.STAGING -> {
                        Text(
                            text = stringResource(R.string.attachment_status_staging),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }

                    AttachmentTransferStatus.WAITING_ACCEPT -> {
                        Text(
                            text = stringResource(R.string.attachment_status_waiting_accept),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(
                            onClick = onCancel,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.heightIn(min = 44.dp),
                        ) {
                            Text(text = stringResource(R.string.action_cancel_transfer))
                        }
                    }

                    AttachmentTransferStatus.AWAITING_DECISION -> {
                        Text(
                            text = stringResource(R.string.attachment_status_incoming_offer),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = onReject,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp),
                            ) {
                                Text(text = stringResource(R.string.action_reject_transfer))
                            }
                            Button(
                                onClick = onAccept,
                                enabled = canAcceptNewTransfer,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp),
                            ) {
                                Text(text = stringResource(R.string.action_accept_transfer))
                            }
                        }
                    }

                    AttachmentTransferStatus.TRANSFERRING -> {
                        val total = item.metadata.sizeBytes.coerceAtLeast(1L)
                        val fraction = (item.bytesTransferred.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        val percent = (fraction * 100f).toInt()
                        val transferredText = AttachmentFileHelper.formatByteSize(item.bytesTransferred)
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = "$transferredText / $sizeText ($percent%)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(
                            onClick = onCancel,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.heightIn(min = 44.dp),
                        ) {
                            Text(text = stringResource(R.string.action_cancel_transfer))
                        }
                    }

                    AttachmentTransferStatus.COMPLETED -> {
                        val tempPath = item.localTempFilePath
                        if (item.metadata.kind == AttachmentKind.VOICE_NOTE && !tempPath.isNullOrBlank()) {
                            VoicePlaybackInlineControl(
                                itemId = item.id,
                                fallbackDurationMillis = item.metadata.durationMillis ?: 0L,
                                playbackState = playbackState,
                                onTogglePlay = { onToggleVoicePlay(tempPath) },
                            )
                        } else if (item.metadata.kind == AttachmentKind.PHOTO && !tempPath.isNullOrBlank()) {
                            PhotoInlineThumbnail(
                                filePath = tempPath,
                                fileName = item.metadata.fileName,
                                onClick = { onOpenPhoto(tempPath) },
                            )
                        }
                        Text(
                            text = "${stringResource(R.string.attachment_status_completed)} · ${formatMessageTime(item.timestampMillis)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )

                        if (!isLocal && !tempPath.isNullOrBlank()) {
                            ExportAttachmentSection(
                                exportStatus = item.exportStatus,
                                exportError = item.exportError,
                                onSaveToDevice = onSaveToDevice,
                            )
                        }
                    }

                    AttachmentTransferStatus.REJECTED -> {
                        Text(
                            text = stringResource(R.string.attachment_status_rejected),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    AttachmentTransferStatus.CANCELLED -> {
                        Text(
                            text = stringResource(R.string.attachment_status_cancelled),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    AttachmentTransferStatus.FAILED -> {
                        Text(
                            text = item.errorReason ?: stringResource(R.string.attachment_status_failed),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExportAttachmentSection(
    exportStatus: ExportStatus,
    exportError: String?,
    onSaveToDevice: () -> Unit,
) {
    when (exportStatus) {
        ExportStatus.NOT_SAVED -> {
            OutlinedButton(
                onClick = onSaveToDevice,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp),
            ) {
                Text(text = stringResource(R.string.action_save_to_device))
            }
        }

        ExportStatus.SAVING -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                )
                Text(
                    text = stringResource(R.string.export_saving),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        ExportStatus.SAVED -> {
            Text(
                text = stringResource(R.string.export_saved_notice),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        ExportStatus.FAILED -> {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = exportError ?: "Gagal menyimpan salinan ke perangkat.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                OutlinedButton(
                    onClick = onSaveToDevice,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp),
                ) {
                    Text(text = stringResource(R.string.action_retry_save))
                }
            }
        }
    }
}

@Composable
private fun PhotoInlineThumbnail(
    filePath: String,
    fileName: String,
    onClick: () -> Unit,
) {
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = filePath) {
        value = withContext(Dispatchers.IO) {
            PhotoMediaHelper.decodeSampledBitmap(filePath, 640)
        }
    }
    val loaded = bitmap
    if (loaded != null) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Image(
                bitmap = loaded.asImageBitmap(),
                contentDescription = fileName,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp, max = 210.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .clickable(role = Role.Button, onClick = onClick),
            )
            Text(
                text = stringResource(R.string.photo_tap_to_view),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    } else {
        Text(
            text = stringResource(R.string.photo_unreadable),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PhotoFullViewerDialog(
    target: PhotoViewerTarget,
    onDismiss: () -> Unit,
) {
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = target.filePath) {
        value = withContext(Dispatchers.IO) {
            PhotoMediaHelper.decodeSampledBitmap(target.filePath, 1600)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = target.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 44.dp),
                ) {
                    Text(
                        text = stringResource(R.string.action_close),
                        color = Color.White,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                val loaded = bitmap
                if (loaded != null) {
                    Image(
                        bitmap = loaded.asImageBitmap(),
                        contentDescription = target.title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Text(
                        text = stringResource(R.string.photo_unreadable),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White,
                    )
                }
            }
        }
    }
}

@Composable
private fun VoicePlaybackInlineControl(
    itemId: String,
    fallbackDurationMillis: Long,
    playbackState: VoicePlaybackState,
    onTogglePlay: () -> Unit,
) {
    val isThisActive = playbackState.activeItemId == itemId
    val isThisPlaying = isThisActive && playbackState.isPlaying
    val total = if (isThisActive && playbackState.durationMillis > 0L) {
        playbackState.durationMillis
    } else {
        fallbackDurationMillis
    }
    val position = if (isThisActive) playbackState.positionMillis else 0L
    val progress = if (total > 0L) (position.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = onTogglePlay,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.heightIn(min = 44.dp),
            ) {
                Text(
                    text = if (isThisPlaying) {
                        stringResource(R.string.action_pause)
                    } else {
                        stringResource(R.string.action_play)
                    },
                )
            }
            Text(
                text = "${VoiceNoteRecorder.formatDuration(position)} / ${VoiceNoteRecorder.formatDuration(total)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun VoiceRecordingBar(
    elapsedMillis: Long,
    onCancelRecording: () -> Unit,
    onStopRecording: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.error),
                )
                Text(
                    text = stringResource(
                        R.string.vn_recording_label,
                        VoiceNoteRecorder.formatDuration(elapsedMillis),
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onCancelRecording,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Text(text = stringResource(R.string.action_cancel))
                }
                Button(
                    onClick = onStopRecording,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Text(text = stringResource(R.string.action_stop_vn))
                }
            }
        }
    }
}

@Composable
private fun ChatComposerBar(
    draftText: String,
    mediaAttachEnabled: Boolean,
    onDraftChange: (String) -> Unit,
    onPickFileClick: () -> Unit,
    onRecordVoiceNoteClick: () -> Unit,
    onOpenCameraClick: () -> Unit,
    onSend: () -> Unit,
) {
    val canSend = draftText.isNotBlank()
    val attachFileDescription = stringResource(R.string.action_attach_file)
    val recordVnDescription = stringResource(R.string.action_record_vn)
    val openCameraDescription = stringResource(R.string.action_open_camera)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = draftText,
                onValueChange = onDraftChange,
                modifier = Modifier.weight(1f),
                placeholder = {
                    Text(
                        text = stringResource(R.string.chat_input_placeholder),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                },
                maxLines = 4,
                shape = MaterialTheme.shapes.medium,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = {
                        if (canSend) onSend()
                    },
                ),
            )

            Button(
                onClick = onSend,
                enabled = canSend,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.heightIn(min = 52.dp),
            ) {
                Text(
                    text = stringResource(R.string.action_send),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onPickFileClick,
                enabled = mediaAttachEnabled,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .semantics { contentDescription = attachFileDescription },
            ) {
                Text(
                    text = attachFileDescription,
                    style = MaterialTheme.typography.labelMedium,
                )
            }

            OutlinedButton(
                onClick = onRecordVoiceNoteClick,
                enabled = mediaAttachEnabled,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .semantics { contentDescription = recordVnDescription },
            ) {
                Text(
                    text = recordVnDescription,
                    style = MaterialTheme.typography.labelMedium,
                )
            }

            OutlinedButton(
                onClick = onOpenCameraClick,
                enabled = mediaAttachEnabled,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .semantics { contentDescription = openCameraDescription },
            ) {
                Text(
                    text = openCameraDescription,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

@Composable
private fun PermissionExplanationDialog(
    title: String,
    body: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
            )
        },
        text = {
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(text = stringResource(R.string.action_cancel))
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(text = stringResource(R.string.action_continue))
            }
        },
    )
}

@Composable
private fun VoiceNotePreviewDialog(
    preview: VoiceNotePreviewUi,
    playbackState: VoicePlaybackState,
    onTogglePlay: () -> Unit,
    onSend: () -> Unit,
    onDiscard: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDiscard,
        title = {
            Text(
                text = stringResource(R.string.vn_preview_title),
                style = MaterialTheme.typography.titleMedium,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Durasi: ${VoiceNoteRecorder.formatDuration(preview.durationMillis)} · Ukuran: ${AttachmentFileHelper.formatByteSize(preview.sizeBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                VoicePlaybackInlineControl(
                    itemId = PREVIEW_PLAYBACK_ID,
                    fallbackDurationMillis = preview.durationMillis,
                    playbackState = playbackState,
                    onTogglePlay = onTogglePlay,
                )
                Text(
                    text = stringResource(R.string.vn_preview_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDiscard,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(text = stringResource(R.string.action_discard))
            }
        },
        confirmButton = {
            Button(
                onClick = onSend,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(text = stringResource(R.string.action_send))
            }
        },
    )
}

@Composable
private fun AttachmentPreSendDialog(
    metadata: AttachmentMetadata,
    onConfirmSend: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.attachment_preview_title),
                style = MaterialTheme.typography.titleMedium,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Nama: ${metadata.fileName}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "Jenis: ${metadata.mimeType}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Ukuran: ${AttachmentFileHelper.formatByteSize(metadata.sizeBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.attachment_preview_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(text = stringResource(R.string.action_cancel))
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmSend,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(text = stringResource(R.string.action_send))
            }
        },
    )
}

private fun formatMessageTime(timestampMillis: Long): String {
    val formatter = SimpleDateFormat("HH:mm", Locale.getDefault())
    return formatter.format(Date(timestampMillis))
}

private const val PREVIEW_PLAYBACK_ID = "preview_voice_note"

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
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
import com.tempchat.app.session.SessionMode
import com.tempchat.app.session.SessionRole
import com.tempchat.app.session.SessionUiState
import com.tempchat.app.session.SystemMessageItem
import com.tempchat.app.session.TextMessageItem
import com.tempchat.app.transfer.AttachmentFileHelper
import com.tempchat.app.ui.components.AudioGlyph
import com.tempchat.app.ui.components.CameraGlyph
import com.tempchat.app.ui.components.CircleIconButton
import com.tempchat.app.ui.components.ContactGlyph
import com.tempchat.app.ui.components.FileGlyph
import com.tempchat.app.ui.components.GalleryGlyph
import com.tempchat.app.ui.components.MicGlyph
import com.tempchat.app.ui.components.PauseGlyph
import com.tempchat.app.ui.components.PlayGlyph
import com.tempchat.app.ui.components.PlusGlyph
import com.tempchat.app.ui.components.SendGlyph
import com.tempchat.app.ui.components.SmileGlyph
import com.tempchat.app.ui.components.TempChatBackdrop
import com.tempchat.app.ui.components.ThemeToggleButton
import com.tempchat.app.ui.components.VoiceWaveformBars
import com.tempchat.app.ui.theme.TempChatThemeTokens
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
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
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
    onPickGalleryClick: () -> Unit = onPickFileClick,
    onPickContactClick: () -> Unit = onPickFileClick,
    onPickAudioClick: () -> Unit = onPickFileClick,
    onPickDocumentClick: () -> Unit = onPickFileClick,
    onSendTextClick: (String) -> Unit,
    onDownloadAttachment: (String) -> Unit,
    onCancelTransfer: (String) -> Unit,
    onSaveAttachmentToDevice: (AttachmentMessageItem) -> Unit,
    onEndSessionConfirmed: () -> Unit,
    onBackHomeClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showEndConfirmDialog by rememberSaveable { mutableStateOf(false) }
    var showGroupMembersDialog by rememberSaveable { mutableStateOf(false) }
    var showAttachmentMenu by rememberSaveable { mutableStateOf(false) }
    var showEmojiPicker by rememberSaveable { mutableStateOf(false) }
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
            showAttachmentMenu = false
            showEmojiPicker = false
            showGroupMembersDialog = false
        }
    }

    TempChatBackdrop(modifier = modifier) {
        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
            containerColor = Color.Transparent,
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
                        isDarkTheme = isDarkTheme,
                        onToggleTheme = onToggleTheme,
                        onShowGroupMembersClick = { showGroupMembersDialog = true },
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
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.errorContainer,
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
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
                                        shadowElevation = 2.dp,
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(22.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Text(
                                                text = if (uiState.isGroupSession) {
                                                    stringResource(
                                                        R.string.chat_empty_group_title,
                                                        uiState.groupMembers.size.coerceAtLeast(1),
                                                    )
                                                } else {
                                                    stringResource(
                                                        R.string.chat_empty_title,
                                                        peerDisplayName,
                                                    )
                                                },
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
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    items(
                                        items = uiState.timelineItems,
                                        key = { it.id },
                                    ) { item ->
                                        when (item) {
                                            is SystemMessageItem -> SystemNoticePill(item = item)

                                            is TextMessageItem -> ChatMessageBubble(
                                                message = item,
                                                peerName = item.senderName?.takeIf { it.isNotBlank() }
                                                    ?: peerDisplayName,
                                                isGroup = uiState.isGroupSession,
                                            )

                                            is AttachmentMessageItem -> AttachmentCardBubble(
                                                item = item,
                                                peerName = item.senderName?.takeIf { it.isNotBlank() }
                                                    ?: peerDisplayName,
                                                isGroup = uiState.isGroupSession,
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
                                                onDownload = { onDownloadAttachment(item.id) },
                                                onCancel = { onCancelTransfer(item.id) },
                                                onSaveToDevice = { onSaveAttachmentToDevice(item) },
                                            )
                                        }
                                    }
                                }
                            }

                            if (showAttachmentMenu && !isRecordingVoiceNote) {
                                AttachmentCategorySheet(
                                    enabled = !uiState.isStagingAttachment && pendingVoiceNotePreview == null,
                                    onPickGalleryClick = {
                                        showAttachmentMenu = false
                                        onPickGalleryClick()
                                    },
                                    onOpenCameraClick = {
                                        showAttachmentMenu = false
                                        onOpenCameraClick()
                                    },
                                    onPickContactClick = {
                                        showAttachmentMenu = false
                                        onPickContactClick()
                                    },
                                    onPickAudioClick = {
                                        showAttachmentMenu = false
                                        onPickAudioClick()
                                    },
                                    onPickDocumentClick = {
                                        showAttachmentMenu = false
                                        onPickDocumentClick()
                                    },
                                    onDismiss = { showAttachmentMenu = false },
                                )
                            }

                            if (showEmojiPicker && !isRecordingVoiceNote) {
                                EmojiPickerPalette(
                                    onSelectEmoji = { emoji ->
                                        draftMessage += emoji
                                    },
                                    onBackspace = {
                                        if (draftMessage.isNotEmpty()) {
                                            val lastCodePoint = draftMessage.codePointBefore(draftMessage.length)
                                            val charCount = Character.charCount(lastCodePoint)
                                            draftMessage = draftMessage.dropLast(charCount)
                                        }
                                    },
                                    onClose = { showEmojiPicker = false },
                                )
                            }

                            if (isRecordingVoiceNote) {
                                VoiceRecordingBar(
                                    elapsedMillis = recordingElapsedMillis,
                                    onCancelRecording = onCancelVoiceRecordClick,
                                    onStopRecording = onStopVoiceRecordClick,
                                )
                            } else {
                                FloatingPillComposerBar(
                                    draftText = draftMessage,
                                    mediaAttachEnabled = !uiState.isStagingAttachment && pendingVoiceNotePreview == null,
                                    attachmentMenuOpen = showAttachmentMenu,
                                    emojiPickerOpen = showEmojiPicker,
                                    onDraftChange = { draftMessage = it },
                                    onToggleAttachmentMenu = {
                                        showAttachmentMenu = !showAttachmentMenu
                                        if (showAttachmentMenu) showEmojiPicker = false
                                    },
                                    onToggleEmojiPicker = {
                                        showEmojiPicker = !showEmojiPicker
                                        if (showEmojiPicker) showAttachmentMenu = false
                                    },
                                    onOpenCameraClick = {
                                        showAttachmentMenu = false
                                        showEmojiPicker = false
                                        onOpenCameraClick()
                                    },
                                    onRecordVoiceNoteClick = {
                                        showAttachmentMenu = false
                                        showEmojiPicker = false
                                        onStartVoiceRecordClick()
                                    },
                                    onSend = {
                                        val trimmed = draftMessage.trim()
                                        if (trimmed.isNotEmpty()) {
                                            showAttachmentMenu = false
                                            showEmojiPicker = false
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
                                shadowElevation = 3.dp,
                            ) {
                                Column(
                                    modifier = Modifier.padding(22.dp),
                                    verticalArrangement = Arrangement.spacedBy(16.dp),
                                ) {
                                    Text(
                                        text = noticeText,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Button(
                                        onClick = onBackHomeClick,
                                        shape = RoundedCornerShape(28.dp),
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

    if (showGroupMembersDialog && uiState.isGroupSession) {
        GroupMembersDialog(
            members = uiState.groupMembers,
            localPeerId = uiState.localPeerId,
            onDismiss = { showGroupMembersDialog = false },
        )
    }

    if (showEndConfirmDialog) {
        val isGroupParticipant = uiState.isGroupSession && uiState.activeRole == SessionRole.PARTICIPANT
        val isGroupHost = uiState.isGroupHost
        val confirmTitle = when {
            isGroupParticipant -> stringResource(R.string.leave_group_confirm_title)
            isGroupHost -> stringResource(R.string.dissolve_group_confirm_title)
            else -> stringResource(R.string.end_session_confirm_title)
        }
        val confirmBody = when {
            isGroupParticipant -> stringResource(R.string.leave_group_confirm_body)
            isGroupHost -> stringResource(R.string.dissolve_group_confirm_body)
            else -> stringResource(R.string.end_session_confirm_body)
        }
        val confirmYesLabel = when {
            isGroupParticipant -> stringResource(R.string.action_leave_group)
            else -> stringResource(R.string.action_confirm_yes)
        }

        AlertDialog(
            onDismissRequest = { showEndConfirmDialog = false },
            title = {
                Text(
                    text = confirmTitle,
                    style = MaterialTheme.typography.titleMedium,
                )
            },
            text = {
                Text(
                    text = confirmBody,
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
                    Text(text = confirmYesLabel)
                }
            },
        )
    }
}

@Composable
private fun GroupMembersDialog(
    members: List<com.tempchat.app.session.GroupMember>,
    localPeerId: String,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.group_members_dialog_title, members.size),
                style = MaterialTheme.typography.titleMedium,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                members.forEach { member ->
                    val badges = buildList {
                        if (member.isHost) add(stringResource(R.string.group_host_badge))
                        if (member.id == localPeerId) add(stringResource(R.string.group_you_badge))
                    }
                    val suffix = if (badges.isNotEmpty()) " (${badges.joinToString(" · ")})" else ""
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    ) {
                        Text(
                            text = "${member.name}$suffix",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.action_close))
            }
        },
    )
}

@Composable
private fun SessionHeaderBar(
    uiState: SessionUiState,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onShowGroupMembersClick: () -> Unit,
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

    val endButtonLabel = when {
        uiState.isGroupSession && uiState.activeRole == SessionRole.PARTICIPANT ->
            stringResource(R.string.action_leave_group)
        uiState.isGroupHost ->
            stringResource(R.string.action_dissolve_group)
        else ->
            stringResource(R.string.action_end_session)
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .then(
                        if (uiState.isGroupSession && uiState.connectionStatus == ConnectionStatus.CONNECTED) {
                            Modifier.clickable(role = Role.Button, onClick = onShowGroupMembersClick)
                        } else {
                            Modifier
                        }
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
                Column(modifier = Modifier.weight(1f)) {
                    val peer = uiState.connectedPeerName
                    Text(
                        text = if (uiState.connectionStatus == ConnectionStatus.CONNECTED && !peer.isNullOrBlank()) {
                            peer
                        } else {
                            statusText
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (uiState.connectionStatus == ConnectionStatus.CONNECTED) {
                        Text(
                            text = if (uiState.isGroupSession) {
                                "$statusText · Ketuk untuk anggota"
                            } else {
                                statusText
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ThemeToggleButton(
                    isDarkTheme = isDarkTheme,
                    onToggle = onToggleTheme,
                )

                if (uiState.connectionStatus == ConnectionStatus.CONNECTED) {
                    OutlinedButton(
                        onClick = onEndSessionClick,
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.7f)),
                        modifier = Modifier.heightIn(min = 44.dp),
                    ) {
                        Text(
                            text = endButtonLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SystemNoticePill(item: SystemMessageItem) {
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
        ) {
            Text(
                text = item.text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun ChatMessageBubble(
    message: TextMessageItem,
    peerName: String,
    isGroup: Boolean,
) {
    val isLocal = message.sender == MessageSender.LOCAL
    val bubbleShape = if (isLocal) {
        RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp)
    } else {
        RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 6.dp, bottomEnd = 20.dp)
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

    val senderLabel = if (isLocal) {
        stringResource(R.string.chat_sender_local)
    } else {
        peerName
    }
    val senderColor = when {
        isLocal -> MaterialTheme.colorScheme.primary
        isGroup -> groupSenderAccentColor(message.senderId ?: peerName)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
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
            shadowElevation = if (isLocal) 0.dp else 2.dp,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = senderLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = senderColor,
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
    isGroup: Boolean,
    playbackState: VoicePlaybackState,
    onToggleVoicePlay: (String) -> Unit,
    onOpenPhoto: (String) -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onSaveToDevice: () -> Unit,
) {
    val isLocal = item.sender == MessageSender.LOCAL
    val senderLabel = if (isLocal) stringResource(R.string.chat_sender_local) else peerName
    val senderAccent = when {
        isLocal -> MaterialTheme.colorScheme.primary
        isGroup -> groupSenderAccentColor(item.senderId ?: peerName)
        else -> MaterialTheme.colorScheme.primary
    }
    val isContact = item.metadata.fileName.endsWith(".vcf", ignoreCase = true) ||
            item.metadata.mimeType.contains("vcard")
    val kindLabel = when {
        isContact -> stringResource(R.string.category_contact)
        item.metadata.kind == AttachmentKind.FILE -> "File"
        item.metadata.kind == AttachmentKind.VOICE_NOTE -> "Voice note"
        item.metadata.kind == AttachmentKind.PHOTO -> "Foto"
        else -> "File"
    }
    val sizeText = AttachmentFileHelper.formatByteSize(item.metadata.sizeBytes)
    val durationLabel = item.metadata.durationMillis?.let {
        " · ${VoiceNoteRecorder.formatDuration(it)}"
    }.orEmpty()

    // Completed voice notes use the signature dark obsidian waveform card from the reference.
    val completedTempPath = item.localTempFilePath
    if (item.metadata.kind == AttachmentKind.VOICE_NOTE &&
        item.transferStatus == AttachmentTransferStatus.COMPLETED &&
        !completedTempPath.isNullOrBlank()
    ) {
        CompletedVoiceNoteCard(
            item = item,
            tempPath = completedTempPath,
            senderLabel = senderLabel,
            isLocal = isLocal,
            playbackState = playbackState,
            onTogglePlay = { onToggleVoicePlay(completedTempPath) },
            onSaveToDevice = onSaveToDevice,
        )
        return
    }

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
            shadowElevation = if (isLocal) 0.dp else 2.dp,
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "$kindLabel · $senderLabel",
                    style = MaterialTheme.typography.labelMedium,
                    color = senderAccent,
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
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier.heightIn(min = 44.dp),
                        ) {
                            Text(text = stringResource(R.string.action_cancel_transfer))
                        }
                    }

                    AttachmentTransferStatus.READY_TO_DOWNLOAD -> {
                        Text(
                            text = stringResource(R.string.attachment_status_ready_download),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            onClick = onDownload,
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                        ) {
                            Text(text = stringResource(R.string.action_download_attachment))
                        }
                    }

                    AttachmentTransferStatus.QUEUED_DOWNLOAD -> {
                        Text(
                            text = stringResource(R.string.attachment_status_queued_download),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(
                            onClick = onCancel,
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier.heightIn(min = 44.dp),
                        ) {
                            Text(text = stringResource(R.string.action_cancel_transfer))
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
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier.heightIn(min = 44.dp),
                        ) {
                            Text(text = stringResource(R.string.action_cancel_transfer))
                        }
                    }

                    AttachmentTransferStatus.COMPLETED -> {
                        if (item.metadata.kind == AttachmentKind.PHOTO && !completedTempPath.isNullOrBlank()) {
                            PhotoInlineThumbnail(
                                filePath = completedTempPath,
                                fileName = item.metadata.fileName,
                                onClick = { onOpenPhoto(completedTempPath) },
                            )
                        }
                        Text(
                            text = "${stringResource(R.string.attachment_status_completed)} · ${formatMessageTime(item.timestampMillis)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )

                        if (!isLocal && !completedTempPath.isNullOrBlank()) {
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
private fun CompletedVoiceNoteCard(
    item: AttachmentMessageItem,
    tempPath: String,
    senderLabel: String,
    isLocal: Boolean,
    playbackState: VoicePlaybackState,
    onTogglePlay: () -> Unit,
    onSaveToDevice: () -> Unit,
) {
    val extended = TempChatThemeTokens.extended
    val isThisActive = playbackState.activeItemId == item.id
    val isThisPlaying = isThisActive && playbackState.isPlaying
    val total = if (isThisActive && playbackState.durationMillis > 0L) {
        playbackState.durationMillis
    } else {
        item.metadata.durationMillis ?: 0L
    }
    val position = if (isThisActive) playbackState.positionMillis else 0L
    val progress = if (total > 0L) (position.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
    val playDescription = stringResource(if (isThisPlaying) R.string.action_pause else R.string.action_play)

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isLocal) Arrangement.End else Arrangement.Start,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 310.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = extended.obsidianSurface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                shadowElevation = 3.dp,
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        VoiceWaveformBars(
                            progress = progress,
                            activeColor = extended.onObsidianSurface,
                            inactiveColor = extended.obsidianMuted,
                            modifier = Modifier.weight(1f),
                        )

                        Text(
                            text = VoiceNoteRecorder.formatDuration(if (isThisActive) position else total),
                            style = MaterialTheme.typography.labelLarge,
                            color = extended.onObsidianSurface,
                        )

                        Surface(
                            onClick = onTogglePlay,
                            shape = CircleShape,
                            color = extended.onObsidianSurface,
                            modifier = Modifier
                                .size(44.dp)
                                .semantics { contentDescription = playDescription },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (isThisPlaying) {
                                    PauseGlyph(color = extended.obsidianSurface)
                                } else {
                                    PlayGlyph(color = extended.obsidianSurface)
                                }
                            }
                        }
                    }

                    Text(
                        text = "$senderLabel · ${formatMessageTime(item.timestampMillis)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = extended.obsidianMuted,
                    )
                }
            }

            if (!isLocal && tempPath.isNotBlank()) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 1.dp,
                ) {
                    Box(modifier = Modifier.padding(10.dp)) {
                        ExportAttachmentSection(
                            exportStatus = item.exportStatus,
                            exportError = item.exportError,
                            onSaveToDevice = onSaveToDevice,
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
                shape = RoundedCornerShape(20.dp),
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
                    shape = RoundedCornerShape(20.dp),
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
                    .clip(RoundedCornerShape(16.dp))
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

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = onTogglePlay,
                shape = RoundedCornerShape(20.dp),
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
        VoiceWaveformBars(
            progress = progress,
            activeColor = MaterialTheme.colorScheme.primary,
            inactiveColor = MaterialTheme.colorScheme.outline,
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
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
        shadowElevation = 3.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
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
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Text(text = stringResource(R.string.action_cancel))
                }
                Button(
                    onClick = onStopRecording,
                    shape = RoundedCornerShape(22.dp),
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
private fun AttachmentCategorySheet(
    enabled: Boolean,
    onPickGalleryClick: () -> Unit,
    onOpenCameraClick: () -> Unit,
    onPickContactClick: () -> Unit,
    onPickAudioClick: () -> Unit,
    onPickDocumentClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    val extended = TempChatThemeTokens.extended
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 4.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.action_attach_menu),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 6.dp),
                )
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 36.dp),
                ) {
                    Text(text = stringResource(R.string.action_close))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AttachmentPillItem(
                    label = stringResource(R.string.category_gallery),
                    iconColor = Color(0xFF3B82F6),
                    lightBg = Color(0xFFDBEAFE),
                    enabled = enabled,
                    onClick = onPickGalleryClick,
                ) {
                    GalleryGlyph(color = Color(0xFF3B82F6), modifier = Modifier.size(22.dp))
                }
                AttachmentPillItem(
                    label = stringResource(R.string.category_camera),
                    iconColor = Color(0xFFE11D48),
                    lightBg = Color(0xFFFFE4E6),
                    enabled = enabled,
                    onClick = onOpenCameraClick,
                ) {
                    CameraGlyph(color = Color(0xFFE11D48), modifier = Modifier.size(22.dp))
                }
                AttachmentPillItem(
                    label = stringResource(R.string.category_contact),
                    iconColor = Color(0xFF0284C7),
                    lightBg = Color(0xFFE0F2FE),
                    enabled = enabled,
                    onClick = onPickContactClick,
                ) {
                    ContactGlyph(color = Color(0xFF0284C7), modifier = Modifier.size(22.dp))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AttachmentPillItem(
                    label = stringResource(R.string.category_audio),
                    iconColor = Color(0xFF7C3AED),
                    lightBg = Color(0xFFEDE9FE),
                    enabled = enabled,
                    onClick = onPickAudioClick,
                    modifier = Modifier.padding(horizontal = 16.dp),
                ) {
                    AudioGlyph(color = Color(0xFF7C3AED), modifier = Modifier.size(22.dp))
                }
                AttachmentPillItem(
                    label = stringResource(R.string.category_document),
                    iconColor = Color(0xFF9333EA),
                    lightBg = Color(0xFFF3E8FF),
                    enabled = enabled,
                    onClick = onPickDocumentClick,
                    modifier = Modifier.padding(horizontal = 16.dp),
                ) {
                    FileGlyph(color = Color(0xFF9333EA), modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}

@Composable
private fun AttachmentPillItem(
    label: String,
    iconColor: Color,
    lightBg: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
) {
    val extended = TempChatThemeTokens.extended
    val containerColor = if (extended.obsidianSurface.red < 0.2f) {
        iconColor.copy(alpha = 0.22f)
    } else {
        lightBg
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = containerColor,
            border = BorderStroke(1.dp, iconColor.copy(alpha = 0.4f)),
            modifier = Modifier.size(width = 66.dp, height = 44.dp),
            shadowElevation = 1.dp,
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                icon()
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun EmojiPickerPalette(
    onSelectEmoji: (String) -> Unit,
    onBackspace: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val emojis = remember {
        listOf(
            "😀", "😃", "😄", "😁", "😆", "😅", "🤣", "😂",
            "🙂", "🙃", "😉", "😊", "😇", "🥰", "😍", "🤩",
            "😘", "😋", "😛", "😜", "🤪", "😝", "🤗", "🤭",
            "🤫", "🤔", "🤐", "🤨", "😐", "😏", "😒", "🙄",
            "😬", "😔", "😪", "🤤", "😴", "😷", "🤒", "🤕",
            "🤢", "🤮", "🥵", "🥶", "🥴", "😵", "🤯", "🥳",
            "😎", "🤓", "🧐", "🥺", "😭", "😤", "😡", "🤬",
            "👍", "👎", "👊", "✊", "👏", "🙌", "🙏", "💪",
            "✌️", "🤞", "🤟", "🤘", "🤙", "❤️", "🧡", "💛",
            "💚", "💙", "💜", "🖤", "🤍", "💔", "❣️", "🔥",
            "✨", "⭐", "🌟", "💥", "💯", "🎉", "🎊", "🎈",
            "🎂", "☕", "🍕", "🍔", "🍟", "🚀", "📱", "📷"
        )
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 4.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.action_pick_emoji),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    TextButton(
                        onClick = onBackspace,
                        modifier = Modifier.heightIn(min = 36.dp),
                    ) {
                        Text(text = "⌫ Hapus", style = MaterialTheme.typography.labelMedium)
                    }
                    TextButton(
                        onClick = onClose,
                        modifier = Modifier.heightIn(min = 36.dp),
                    ) {
                        Text(text = stringResource(R.string.action_close))
                    }
                }
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(8),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp),
                contentPadding = PaddingValues(bottom = 6.dp),
            ) {
                items(emojis) { emoji ->
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .clickable { onSelectEmoji(emoji) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = emoji,
                            style = MaterialTheme.typography.titleLarge,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FloatingPillComposerBar(
    draftText: String,
    mediaAttachEnabled: Boolean,
    attachmentMenuOpen: Boolean,
    emojiPickerOpen: Boolean,
    onDraftChange: (String) -> Unit,
    onToggleAttachmentMenu: () -> Unit,
    onToggleEmojiPicker: () -> Unit,
    onOpenCameraClick: () -> Unit,
    onRecordVoiceNoteClick: () -> Unit,
    onSend: () -> Unit,
) {
    val hasText = draftText.isNotBlank()
    val attachDescription = stringResource(R.string.action_attach_menu)
    val emojiDescription = stringResource(R.string.action_pick_emoji)
    val cameraDescription = stringResource(R.string.action_open_camera)
    val sendDescription = stringResource(R.string.action_send)
    val recordVnDescription = stringResource(R.string.action_record_vn)
    val extended = TempChatThemeTokens.extended

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            CircleIconButton(
                contentDescription = attachDescription,
                onClick = onToggleAttachmentMenu,
                enabled = mediaAttachEnabled,
                containerColor = if (attachmentMenuOpen) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    extended.softIconSurface
                },
                borderColor = Color.Transparent,
                size = 40.dp,
            ) {
                PlusGlyph(color = MaterialTheme.colorScheme.primary)
            }

            CircleIconButton(
                contentDescription = emojiDescription,
                onClick = onToggleEmojiPicker,
                containerColor = if (emojiPickerOpen) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    extended.softIconSurface
                },
                borderColor = Color.Transparent,
                size = 40.dp,
            ) {
                SmileGlyph(color = MaterialTheme.colorScheme.primary)
            }

            TextField(
                value = draftText,
                onValueChange = onDraftChange,
                modifier = Modifier.weight(1f),
                placeholder = {
                    Text(
                        text = stringResource(R.string.chat_input_placeholder),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                maxLines = 4,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = {
                        if (hasText) onSend()
                    },
                ),
            )

            CircleIconButton(
                contentDescription = cameraDescription,
                onClick = onOpenCameraClick,
                enabled = mediaAttachEnabled,
                containerColor = extended.softIconSurface,
                borderColor = Color.Transparent,
                size = 40.dp,
            ) {
                CameraGlyph(color = MaterialTheme.colorScheme.primary)
            }

            if (hasText) {
                CircleIconButton(
                    contentDescription = sendDescription,
                    onClick = onSend,
                    containerColor = MaterialTheme.colorScheme.primary,
                    borderColor = Color.Transparent,
                    size = 42.dp,
                ) {
                    SendGlyph(color = MaterialTheme.colorScheme.onPrimary)
                }
            } else {
                CircleIconButton(
                    contentDescription = recordVnDescription,
                    onClick = onRecordVoiceNoteClick,
                    enabled = mediaAttachEnabled,
                    containerColor = MaterialTheme.colorScheme.primary,
                    borderColor = Color.Transparent,
                    size = 42.dp,
                ) {
                    MicGlyph(color = MaterialTheme.colorScheme.onPrimary)
                }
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

private fun groupSenderAccentColor(key: String): Color {
    val palette = listOf(
        Color(0xFF7B5CE6),
        Color(0xFF00897B),
        Color(0xFFD84315),
        Color(0xFF1E88E5),
        Color(0xFFC2185B),
        Color(0xFF6D4C41),
    )
    val idx = (key.hashCode() and Int.MAX_VALUE) % palette.size
    return palette[idx]
}

private fun formatMessageTime(timestampMillis: Long): String {
    val formatter = SimpleDateFormat("HH:mm", Locale.getDefault())
    return formatter.format(Date(timestampMillis))
}

private const val PREVIEW_PLAYBACK_ID = "preview_voice_note"

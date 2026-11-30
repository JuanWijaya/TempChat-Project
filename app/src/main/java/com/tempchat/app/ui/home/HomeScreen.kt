package com.tempchat.app.ui.home

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.tempchat.app.R
import com.tempchat.app.session.CleanupStatus
import com.tempchat.app.session.ConnectionStatus
import com.tempchat.app.session.SessionRole
import com.tempchat.app.session.SessionUiState
import com.tempchat.app.ui.theme.TempChatTheme

@Composable
fun HomeScreen(
    uiState: SessionUiState,
    onCreateSessionClick: () -> Unit,
    onJoinSessionClick: () -> Unit,
    onRetryCleanupClick: () -> Unit,
    onDismissPreviousSessionNotice: () -> Unit,
    onConfirmPermissionRationale: (SessionRole) -> Unit,
    onDismissPermissionRationale: () -> Unit,
    onEnableBluetoothClick: () -> Unit,
    onOpenSettingsClick: () -> Unit,
    onDismissNoticeClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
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
                    .widthIn(max = 540.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 28.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = stringResource(R.string.home_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (uiState.previousSessionEndedNotice) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.previous_session_ended_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Text(
                                text = stringResource(R.string.previous_session_ended_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            TextButton(
                                onClick = onDismissPreviousSessionNotice,
                                modifier = Modifier.heightIn(min = 44.dp),
                            ) {
                                Text(text = stringResource(R.string.action_close))
                            }
                        }
                    }
                }

                SessionEntryCard(
                    uiState = uiState,
                    onCreateSessionClick = onCreateSessionClick,
                    onJoinSessionClick = onJoinSessionClick,
                    onRetryCleanupClick = onRetryCleanupClick,
                    onEnableBluetoothClick = onEnableBluetoothClick,
                    onOpenSettingsClick = onOpenSettingsClick,
                    onDismissNoticeClick = onDismissNoticeClick,
                )

                StorageBoundaryNotice()
            }
        }
    }

    val pendingRole = uiState.pendingPermissionRole
    if (pendingRole != null && pendingRole != SessionRole.NONE) {
        PermissionRationaleDialog(
            role = pendingRole,
            onContinue = { onConfirmPermissionRationale(pendingRole) },
            onDismiss = onDismissPermissionRationale,
        )
    }
}

@Composable
private fun SessionEntryCard(
    uiState: SessionUiState,
    onCreateSessionClick: () -> Unit,
    onJoinSessionClick: () -> Unit,
    onRetryCleanupClick: () -> Unit,
    onEnableBluetoothClick: () -> Unit,
    onOpenSettingsClick: () -> Unit,
    onDismissNoticeClick: () -> Unit,
) {
    val buttonsEnabled = !uiState.bluetoothUnsupported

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
            SessionStatusRow(
                connectionStatus = uiState.connectionStatus,
                cleanupStatus = uiState.cleanupStatus,
            )

            if (uiState.cleanupStatus == CleanupStatus.FAILED) {
                ErrorNoticeBox(
                    message = stringResource(R.string.status_cleanup_failed),
                    actionLabel = stringResource(R.string.action_retry_cleanup),
                    onActionClick = onRetryCleanupClick,
                )
            }

            if (!uiState.statusMessage.isNullOrBlank()) {
                val actionLabel = when {
                    uiState.bluetoothDisabledPrompt -> stringResource(R.string.action_enable_bluetooth)
                    uiState.permissionDeniedPermanently -> stringResource(R.string.action_open_settings)
                    else -> stringResource(R.string.action_close)
                }
                val actionClick = when {
                    uiState.bluetoothDisabledPrompt -> onEnableBluetoothClick
                    uiState.permissionDeniedPermanently -> onOpenSettingsClick
                    else -> onDismissNoticeClick
                }
                ErrorNoticeBox(
                    message = uiState.statusMessage,
                    actionLabel = actionLabel,
                    onActionClick = actionClick,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = onCreateSessionClick,
                    enabled = buttonsEnabled,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp),
                ) {
                    Text(
                        text = stringResource(R.string.action_create_session),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }

                OutlinedButton(
                    onClick = onJoinSessionClick,
                    enabled = buttonsEnabled,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp),
                ) {
                    Text(
                        text = stringResource(R.string.action_join_session),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (buttonsEnabled) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ErrorNoticeBox(
    message: String,
    actionLabel: String,
    onActionClick: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            TextButton(
                onClick = onActionClick,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    text = actionLabel,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
    }
}

@Composable
private fun SessionStatusRow(
    connectionStatus: ConnectionStatus,
    cleanupStatus: CleanupStatus,
) {
    val statusText = when (cleanupStatus) {
        CleanupStatus.CLEANING -> stringResource(R.string.status_cleaning)
        CleanupStatus.FAILED -> stringResource(R.string.status_cleanup_failed)
        CleanupStatus.IDLE, CleanupStatus.CLEAN -> when (connectionStatus) {
            ConnectionStatus.IDLE -> stringResource(R.string.status_idle)
            ConnectionStatus.SEARCHING -> stringResource(R.string.status_searching)
            ConnectionStatus.WAITING -> stringResource(R.string.status_waiting)
            ConnectionStatus.CONNECTING -> stringResource(R.string.status_connecting)
            ConnectionStatus.CONNECTED -> stringResource(R.string.status_connected)
            ConnectionStatus.DISCONNECTED -> stringResource(R.string.status_disconnected)
            ConnectionStatus.ENDED -> stringResource(R.string.status_ended)
        }
    }

    val dotColor = when {
        cleanupStatus == CleanupStatus.FAILED -> MaterialTheme.colorScheme.error
        connectionStatus == ConnectionStatus.CONNECTED -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(R.string.status_label),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Surface(
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surfaceVariant,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (cleanupStatus == CleanupStatus.CLEANING) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        if (cleanupStatus == CleanupStatus.CLEAN) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.status_cleanup_ok),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StorageBoundaryNotice() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(R.string.boundary_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(R.string.boundary_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PermissionRationaleDialog(
    role: SessionRole,
    onContinue: () -> Unit,
    onDismiss: () -> Unit,
) {
    val bodyRes = when (role) {
        SessionRole.HOST -> R.string.permission_rationale_host
        SessionRole.PARTICIPANT -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            R.string.permission_rationale_participant_api31
        } else {
            R.string.permission_rationale_participant_legacy
        }

        SessionRole.NONE -> return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.permission_rationale_title),
                style = MaterialTheme.typography.titleMedium,
            )
        },
        text = {
            Text(
                text = stringResource(bodyRes),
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
                onClick = onContinue,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(text = stringResource(R.string.action_continue))
            }
        },
    )
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenLightPreview() {
    TempChatTheme(darkTheme = false) {
        HomeScreen(
            uiState = SessionUiState(cleanupStatus = CleanupStatus.CLEAN),
            onCreateSessionClick = {},
            onJoinSessionClick = {},
            onRetryCleanupClick = {},
            onDismissPreviousSessionNotice = {},
            onConfirmPermissionRationale = {},
            onDismissPermissionRationale = {},
            onEnableBluetoothClick = {},
            onOpenSettingsClick = {},
            onDismissNoticeClick = {},
        )
    }
}

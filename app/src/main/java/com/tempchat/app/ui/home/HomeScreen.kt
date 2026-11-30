package com.tempchat.app.ui.home

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.tempchat.app.ui.components.BluetoothGlyph
import com.tempchat.app.ui.components.ForwardArrowGlyph
import com.tempchat.app.ui.components.GroupGlyph
import com.tempchat.app.ui.components.TempChatBackdrop
import com.tempchat.app.ui.components.ThemeToggleButton
import com.tempchat.app.ui.components.TopNavigationHeader
import com.tempchat.app.ui.theme.TempChatTheme
import com.tempchat.app.ui.theme.TempChatThemeTokens

@Composable
fun HomeScreen(
    uiState: SessionUiState,
    isDarkTheme: Boolean,
    displayName: String = "",
    onDisplayNameChange: (String) -> Unit = {},
    onToggleTheme: () -> Unit,
    onBackToLandingClick: () -> Unit,
    onCreateSessionClick: () -> Unit,
    onJoinSessionClick: () -> Unit,
    onCreateGroupSessionClick: () -> Unit = {},
    onJoinGroupSessionClick: () -> Unit = {},
    onRetryCleanupClick: () -> Unit,
    onConfirmPermissionRationale: (SessionRole) -> Unit,
    onDismissPermissionRationale: () -> Unit,
    onEnableBluetoothClick: () -> Unit,
    onOpenSettingsClick: () -> Unit,
    onDismissNoticeClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val buttonsEnabled = !uiState.bluetoothUnsupported

    TempChatBackdrop(modifier = modifier) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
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
                        .widthIn(max = 560.dp)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    TopNavigationHeader(
                        title = stringResource(R.string.session_hub_title),
                        onBackClick = onBackToLandingClick,
                        trailingContent = {
                            ThemeToggleButton(
                                isDarkTheme = isDarkTheme,
                                onToggle = onToggleTheme,
                            )
                        },
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(R.string.session_hub_headline),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            text = stringResource(R.string.session_hub_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    SessionStatusPill(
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

                    Text(
                        text = stringResource(R.string.session_section_one_to_one),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )

                    RoleActionCard(
                        title = stringResource(R.string.action_create_session),
                        description = stringResource(R.string.role_host_description),
                        emphasized = true,
                        enabled = buttonsEnabled,
                        onClick = onCreateSessionClick,
                    )

                    RoleActionCard(
                        title = stringResource(R.string.action_join_session),
                        description = stringResource(R.string.role_participant_description),
                        emphasized = false,
                        enabled = buttonsEnabled,
                        onClick = onJoinSessionClick,
                    )

                    Text(
                        text = stringResource(R.string.session_section_group),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(top = 6.dp),
                    )

                    OutlinedTextField(
                        value = displayName,
                        onValueChange = { if (it.length <= 32) onDisplayNameChange(it) },
                        label = { Text(text = stringResource(R.string.group_display_name_label)) },
                        placeholder = { Text(text = stringResource(R.string.group_display_name_hint)) },
                        singleLine = true,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    RoleActionCard(
                        title = stringResource(R.string.action_create_group_session),
                        description = stringResource(R.string.role_group_host_description),
                        emphasized = true,
                        enabled = buttonsEnabled,
                        isGroup = true,
                        onClick = onCreateGroupSessionClick,
                    )

                    RoleActionCard(
                        title = stringResource(R.string.action_join_group_session),
                        description = stringResource(R.string.role_group_participant_description),
                        emphasized = false,
                        enabled = buttonsEnabled,
                        isGroup = true,
                        onClick = onJoinGroupSessionClick,
                    )
                }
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
private fun RoleActionCard(
    title: String,
    description: String,
    emphasized: Boolean,
    enabled: Boolean,
    isGroup: Boolean = false,
    onClick: () -> Unit,
) {
    val extended = TempChatThemeTokens.extended
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = if (emphasized) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
        } else {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
        },
        shadowElevation = if (emphasized) 3.dp else 1.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = if (emphasized) {
                    MaterialTheme.colorScheme.primary
                } else {
                    extended.softIconSurface
                },
                modifier = Modifier.size(48.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    val iconTint = if (emphasized) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                    if (isGroup) {
                        GroupGlyph(color = iconTint)
                    } else {
                        BluetoothGlyph(color = iconTint)
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (enabled) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            ForwardArrowGlyph(
                color = if (enabled) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}

@Composable
private fun SessionStatusPill(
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
        else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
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
}

@Composable
private fun ErrorNoticeBox(
    message: String,
    actionLabel: String,
    onActionClick: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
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
            isDarkTheme = false,
            onToggleTheme = {},
            onBackToLandingClick = {},
            onCreateSessionClick = {},
            onJoinSessionClick = {},
            onRetryCleanupClick = {},
            onConfirmPermissionRationale = {},
            onDismissPermissionRationale = {},
            onEnableBluetoothClick = {},
            onOpenSettingsClick = {},
            onDismissNoticeClick = {},
        )
    }
}

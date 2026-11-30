package com.tempchat.app.ui.session

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.tempchat.app.R
import com.tempchat.app.bluetooth.BluetoothDeviceItem
import com.tempchat.app.bluetooth.MAX_GROUP_PARTICIPANTS
import com.tempchat.app.session.ConnectionStatus
import com.tempchat.app.session.SessionRole
import com.tempchat.app.session.SessionUiState
import com.tempchat.app.ui.components.BluetoothGlyph
import com.tempchat.app.ui.components.ForwardArrowGlyph
import com.tempchat.app.ui.components.GroupGlyph
import com.tempchat.app.ui.components.TempChatBackdrop
import com.tempchat.app.ui.components.TopNavigationHeader
import com.tempchat.app.ui.theme.TempChatThemeTokens

@Composable
fun SessionSetupScreen(
    uiState: SessionUiState,
    onMakeDiscoverableClick: () -> Unit,
    onEnterGroupRoomClick: () -> Unit = {},
    onStartScanClick: () -> Unit,
    onStopScanClick: () -> Unit,
    onDeviceClick: (BluetoothDeviceItem) -> Unit,
    onCancelClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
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
                    when (uiState.activeRole) {
                        SessionRole.HOST -> HostWaitingContent(
                            uiState = uiState,
                            onMakeDiscoverableClick = onMakeDiscoverableClick,
                            onEnterGroupRoomClick = onEnterGroupRoomClick,
                            onCancelClick = onCancelClick,
                        )

                        SessionRole.PARTICIPANT, SessionRole.NONE -> ParticipantPickerContent(
                            uiState = uiState,
                            onStartScanClick = onStartScanClick,
                            onStopScanClick = onStopScanClick,
                            onDeviceClick = onDeviceClick,
                            onCancelClick = onCancelClick,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HostWaitingContent(
    uiState: SessionUiState,
    onMakeDiscoverableClick: () -> Unit,
    onEnterGroupRoomClick: () -> Unit,
    onCancelClick: () -> Unit,
) {
    val isGroup = uiState.isGroupSession
    val joinedPeers = uiState.groupMembers.filter { !it.isHost }

    TopNavigationHeader(
        title = stringResource(
            if (isGroup) R.string.host_group_waiting_title else R.string.host_waiting_title
        ),
        onBackClick = onCancelClick,
        backDescription = stringResource(R.string.action_cancel),
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Text(
            text = stringResource(R.string.status_waiting),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // Concentric calm signal rings anchored in the center like Screen 2 of the reference.
        Box(
            modifier = Modifier.size(190.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.size(190.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
            ) {}
            Surface(
                modifier = Modifier.size(142.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
            ) {}
            Surface(
                modifier = Modifier.size(94.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 6.dp,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (isGroup) {
                        GroupGlyph(
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp),
                        )
                    } else {
                        BluetoothGlyph(
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                }
            }
        }

        if (isGroup) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 2.dp,
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(
                            R.string.group_members_joined_title,
                            joinedPeers.size,
                            MAX_GROUP_PARTICIPANTS,
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (joinedPeers.isEmpty()) {
                        Text(
                            text = stringResource(R.string.group_members_waiting_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        joinedPeers.forEachIndexed { idx, member ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = "${idx + 1}. ${member.name}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 2.dp,
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(
                        if (isGroup) R.string.host_group_waiting_body else R.string.host_waiting_body
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                if (isGroup) {
                    Button(
                        onClick = onEnterGroupRoomClick,
                        enabled = uiState.canEnterGroupRoom,
                        shape = RoundedCornerShape(28.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.action_enter_group_room),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                    OutlinedButton(
                        onClick = onMakeDiscoverableClick,
                        shape = RoundedCornerShape(28.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.action_make_discoverable),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                } else {
                    Button(
                        onClick = onMakeDiscoverableClick,
                        shape = RoundedCornerShape(28.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.action_make_discoverable),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }

                OutlinedButton(
                    onClick = onCancelClick,
                    shape = RoundedCornerShape(28.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp),
                ) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun ParticipantPickerContent(
    uiState: SessionUiState,
    onStartScanClick: () -> Unit,
    onStopScanClick: () -> Unit,
    onDeviceClick: (BluetoothDeviceItem) -> Unit,
    onCancelClick: () -> Unit,
) {
    val isConnecting = uiState.connectionStatus == ConnectionStatus.CONNECTING

    TopNavigationHeader(
        title = stringResource(
            if (uiState.isGroupSession) R.string.group_join_picker_title else R.string.join_picker_title
        ),
        onBackClick = onCancelClick,
        backDescription = stringResource(R.string.action_cancel),
    )

    if (isConnecting) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    text = stringResource(
                        R.string.join_connecting_to,
                        uiState.connectingPeerName.orEmpty().ifBlank { "perangkat" },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }

    if (!uiState.statusMessage.isNullOrBlank()) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.errorContainer,
        ) {
            Text(
                text = uiState.statusMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(14.dp),
            )
        }
    }

    Button(
        onClick = if (uiState.isScanning) onStopScanClick else onStartScanClick,
        enabled = !isConnecting,
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (uiState.isScanning) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Text(
                    text = stringResource(R.string.action_stop_scan),
                    style = MaterialTheme.typography.labelLarge,
                )
            } else {
                Text(
                    text = stringResource(R.string.action_scan_devices),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }

    DeviceSectionCard(
        title = stringResource(R.string.join_paired_section),
        devices = uiState.bondedDevices,
        emptyMessage = stringResource(R.string.join_empty_paired),
        enabled = !isConnecting,
        onDeviceClick = onDeviceClick,
    )

    DeviceSectionCard(
        title = stringResource(R.string.join_discovered_section),
        devices = uiState.discoveredDevices.filter { discovered ->
            uiState.bondedDevices.none { it.address == discovered.address }
        },
        emptyMessage = stringResource(R.string.join_empty_discovered),
        enabled = !isConnecting,
        onDeviceClick = onDeviceClick,
    )

    Spacer(modifier = Modifier.height(4.dp))
}

@Composable
private fun DeviceSectionCard(
    title: String,
    devices: List<BluetoothDeviceItem>,
    emptyMessage: String,
    enabled: Boolean,
    onDeviceClick: (BluetoothDeviceItem) -> Unit,
) {
    val extended = TempChatThemeTokens.extended

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 2.dp,
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )

            if (devices.isEmpty()) {
                Text(
                    text = emptyMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                devices.forEach { device ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clickable(
                                enabled = enabled,
                                role = Role.Button,
                                onClick = { onDeviceClick(device) },
                            ),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = extended.softIconSurface,
                                modifier = Modifier.size(38.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    BluetoothGlyph(
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = device.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (enabled) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                                Text(
                                    text = if (device.isBonded) "Perangkat ter-pairing" else "Perangkat baru",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            ForwardArrowGlyph(color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}

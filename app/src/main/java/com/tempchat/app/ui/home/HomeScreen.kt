package com.tempchat.app.ui.home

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
    onDismissRolePreview: () -> Unit,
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

                SessionEntryCard(
                    connectionStatus = uiState.connectionStatus,
                    cleanupStatus = uiState.cleanupStatus,
                    onCreateSessionClick = onCreateSessionClick,
                    onJoinSessionClick = onJoinSessionClick,
                    onRetryCleanupClick = onRetryCleanupClick,
                )

                StorageBoundaryNotice()
            }
        }
    }

    val previewRole = uiState.previewRoleDialog
    if (previewRole != null && previewRole != SessionRole.NONE) {
        Phase1RoleDialog(
            role = previewRole,
            onDismiss = onDismissRolePreview,
        )
    }
}

@Composable
private fun SessionEntryCard(
    connectionStatus: ConnectionStatus,
    cleanupStatus: CleanupStatus,
    onCreateSessionClick: () -> Unit,
    onJoinSessionClick: () -> Unit,
    onRetryCleanupClick: () -> Unit,
) {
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
                connectionStatus = connectionStatus,
                cleanupStatus = cleanupStatus,
            )

            if (cleanupStatus == CleanupStatus.FAILED) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.status_cleanup_failed),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        TextButton(
                            onClick = onRetryCleanupClick,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(text = stringResource(R.string.action_retry_cleanup))
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = onCreateSessionClick,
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
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp),
                ) {
                    Text(
                        text = stringResource(R.string.action_join_session),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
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
            ConnectionStatus.SEARCHING -> "Mencari perangkat"
            ConnectionStatus.WAITING -> "Menunggu perangkat lain"
            ConnectionStatus.CONNECTING -> "Menghubungkan"
            ConnectionStatus.CONNECTED -> "Tersambung"
            ConnectionStatus.DISCONNECTED -> "Terputus"
            ConnectionStatus.ENDED -> "Sesi berakhir"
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
private fun Phase1RoleDialog(
    role: SessionRole,
    onDismiss: () -> Unit,
) {
    val titleRes = when (role) {
        SessionRole.HOST -> R.string.phase1_dialog_title_create
        SessionRole.PARTICIPANT -> R.string.phase1_dialog_title_join
        SessionRole.NONE -> return
    }
    val roleLabel = when (role) {
        SessionRole.HOST -> stringResource(R.string.role_host)
        SessionRole.PARTICIPANT -> stringResource(R.string.role_participant)
        SessionRole.NONE -> ""
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(titleRes),
                style = MaterialTheme.typography.titleMedium,
            )
        },
        text = {
            Text(
                text = stringResource(R.string.phase1_dialog_body, roleLabel),
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(text = stringResource(R.string.action_close))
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
            onDismissRolePreview = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenDarkPreview() {
    TempChatTheme(darkTheme = true) {
        HomeScreen(
            uiState = SessionUiState(cleanupStatus = CleanupStatus.CLEAN),
            onCreateSessionClick = {},
            onJoinSessionClick = {},
            onRetryCleanupClick = {},
            onDismissRolePreview = {},
        )
    }
}

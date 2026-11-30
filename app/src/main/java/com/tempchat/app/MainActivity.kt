package com.tempchat.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tempchat.app.session.SessionRole
import com.tempchat.app.ui.home.HomeScreen
import com.tempchat.app.ui.theme.TempChatTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val sessionManager = (application as TempChatApp).sessionManager

        setContent {
            TempChatTheme {
                val uiState by sessionManager.uiState.collectAsStateWithLifecycle()
                HomeScreen(
                    uiState = uiState,
                    onCreateSessionClick = {
                        sessionManager.openPhase1RolePreview(SessionRole.HOST)
                    },
                    onJoinSessionClick = {
                        sessionManager.openPhase1RolePreview(SessionRole.PARTICIPANT)
                    },
                    onRetryCleanupClick = {
                        sessionManager.runStartupCleanup()
                    },
                    onDismissRolePreview = {
                        sessionManager.dismissPhase1RolePreview()
                    },
                )
            }
        }
    }
}

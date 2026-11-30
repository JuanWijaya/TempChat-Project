package com.tempchat.app.session

import com.tempchat.app.storage.CleanupResult
import com.tempchat.app.storage.TempStorageCleaner
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Single lifecycle owner for the active TempChat session and temporary storage cleanup.
 */
class SessionManager(
    private val storageCleaner: TempStorageCleaner,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

    private val _uiState = MutableStateFlow(SessionUiState())
    val uiState: StateFlow<SessionUiState> = _uiState.asStateFlow()

    fun runStartupCleanup() {
        _uiState.update { it.copy(cleanupStatus = CleanupStatus.CLEANING, failedCleanupCount = 0) }
        scope.launch {
            when (val result = storageCleaner.cleanupSessionData()) {
                CleanupResult.Success -> {
                    _uiState.update {
                        it.copy(
                            cleanupStatus = CleanupStatus.CLEAN,
                            failedCleanupCount = 0,
                        )
                    }
                }

                is CleanupResult.PartialFailure -> {
                    _uiState.update {
                        it.copy(
                            cleanupStatus = CleanupStatus.FAILED,
                            failedCleanupCount = result.failedCount,
                        )
                    }
                }
            }
        }
    }

    fun openPhase1RolePreview(role: SessionRole) {
        if (role == SessionRole.NONE) return
        _uiState.update { it.copy(previewRoleDialog = role) }
    }

    fun dismissPhase1RolePreview() {
        _uiState.update { it.copy(previewRoleDialog = null) }
    }
}

package org.example.wavrecorder

import java.io.File

sealed interface RecorderUiState {
    data class Idle(val lastSavedFile: File? = null) : RecorderUiState
    data object Recording : RecorderUiState
    data object Stopping : RecorderUiState
    data class Error(val message: String) : RecorderUiState
}


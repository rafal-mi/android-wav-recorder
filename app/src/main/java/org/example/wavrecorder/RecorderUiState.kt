package org.example.wavrecorder

import java.io.File

data class RecorderUiState(
    val isRecording: Boolean = false,
    val isStopping: Boolean = false,
    val savedFile: File? = null,
    val error: String? = null
)


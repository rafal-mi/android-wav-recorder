package org.example.wavrecorder

import android.media.MediaRecorder
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File

class RecorderViewModel : ViewModel() {
    private val recorder = WavAudioRecorder(audioSource = MediaRecorder.AudioSource.MIC)
    val uiState: StateFlow<RecorderUiState> = recorder.uiState

    fun startRecording(outputFile: File) {
        recorder.start(outputFile)
    }

    fun stopRecording() {
        viewModelScope.launch {
            recorder.stop()
        }
    }

    override fun onCleared() {
        super.onCleared()
        recorder.releaseImmediately()
    }
}

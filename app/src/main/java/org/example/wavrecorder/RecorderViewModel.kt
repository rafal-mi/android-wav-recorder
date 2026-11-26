package org.example.wavrecorder

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean

class RecorderViewModel : ViewModel() {
    private val audioSource = MediaRecorder.AudioSource.MIC
    private val sampleRate = 16000
    private val channelConfig = AudioFormat.CHANNEL_IN_MONO
    private val audioFormat = AudioFormat.ENCODING_PCM_16BIT

    private var audioRecord: AudioRecord? = null
    private var readThread: Thread? = null
    private var currentOutputFile: File? = null
    private val isRunning = AtomicBoolean(false)

    private val _uiState = MutableStateFlow<RecorderUiState>(RecorderUiState.Idle())
    val uiState: StateFlow<RecorderUiState> = _uiState.asStateFlow()

    @SuppressLint("MissingPermission")
    fun startRecording(outputFile: File) {
        if (isRunning.get() || _uiState.value is RecorderUiState.Stopping) return

        val bufferSize = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
        if (bufferSize <= 0) {
            _uiState.value = RecorderUiState.Error("Invalid buffer size: $bufferSize")
            return
        }

        val recorder = AudioRecord(audioSource, sampleRate, channelConfig, audioFormat, bufferSize)
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            _uiState.value = RecorderUiState.Error("AudioRecord init failed")
            return
        }

        try {
            recorder.startRecording()
        } catch (e: IllegalStateException) {
            recorder.release()
            _uiState.value = RecorderUiState.Error("Start failed: ${e.message}")
            return
        }

        if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            recorder.release()
            _uiState.value = RecorderUiState.Error("Recorder failed to enter RECORDSTATE_RECORDING")
            return
        }

        audioRecord = recorder
        currentOutputFile = outputFile
        isRunning.set(true)
        _uiState.value = RecorderUiState.Recording

        readThread = Thread {
            var totalBytesWritten = 0L
            try {
                FileOutputStream(outputFile).use { out ->
                    out.write(ByteArray(44))

                    val buffer = ByteArray(bufferSize)
                    while (isRunning.get()) {
                        val read = recorder.read(buffer, 0, buffer.size)
                        if (read > 0) {
                            out.write(buffer, 0, read)
                            totalBytesWritten += read
                        } else if (read < 0) {
                            isRunning.set(false)
                            _uiState.value = RecorderUiState.Error("Read error: $read")
                            break
                        }
                    }
                    out.flush()
                }
                writeWavHeader(outputFile, totalBytesWritten)
            } catch (e: Exception) {
                isRunning.set(false)
                _uiState.value = RecorderUiState.Error("File error: ${e.message}")
            }
        }.apply { start() }
    }

    fun stopRecording() {
        if (!isRunning.getAndSet(false)) return
        val recordedFile = currentOutputFile
        currentOutputFile = null
        _uiState.value = RecorderUiState.Stopping

        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                readThread?.join()
                readThread = null

                audioRecord?.apply {
                    if (recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                        try {
                            stop()
                        } catch (_: IllegalStateException) {}
                    }
                    release()
                }
                audioRecord = null
            }

            if (_uiState.value !is RecorderUiState.Error) {
                _uiState.value = RecorderUiState.Idle(lastSavedFile = recordedFile)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        isRunning.set(false)
        currentOutputFile = null
        audioRecord?.apply {
            if (recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                try {
                    stop()
                } catch (_: IllegalStateException) {}
            }
            release()
        }
        audioRecord = null
    }

    private fun writeWavHeader(file: File, totalAudioLen: Long) {
        val channels = if (channelConfig == AudioFormat.CHANNEL_IN_STEREO) 2 else 1
        val bitsPerSample: Short = if (audioFormat == AudioFormat.ENCODING_PCM_8BIT) 8 else 16
        val byteRate = sampleRate * channels * (bitsPerSample / 8)
        val blockAlign = (channels * (bitsPerSample / 8)).toShort()
        val totalDataLen = totalAudioLen + 36

        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen.toInt())
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1)
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort(blockAlign)
            putShort(bitsPerSample)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(totalAudioLen.toInt())
        }.array()

        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(0)
            raf.write(header)
        }
    }
}

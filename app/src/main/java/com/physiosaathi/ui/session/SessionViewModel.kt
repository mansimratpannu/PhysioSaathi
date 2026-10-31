package com.physiosaathi.ui.session

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.physiosaathi.data.settings.SettingsRepository
import com.physiosaathi.engine.PoseFrame
import com.physiosaathi.engine.PoseIndex
import com.physiosaathi.ui.physioViewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SessionViewModel(private val settings: SettingsRepository) : ViewModel() {

    /** Which camera to use (null while settings are loading). */
    val useFrontCamera: StateFlow<Boolean?> = settings.settings
        .map { it.useFrontCamera }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _pose = MutableStateFlow<PoseFrame?>(null)
    /** Latest body points from the camera (null = nobody in view). */
    val pose: StateFlow<PoseFrame?> = _pose.asStateFlow()

    /** Called by the pose model on a background thread. StateFlow is safe to update from any thread. */
    fun onPose(frame: PoseFrame?) {
        _pose.value = frame
    }

    /** True when shoulders, hips, knees and ankles are all visible. */
    fun isFullBodyVisible(frame: PoseFrame?): Boolean = frame?.allVisible(PoseIndex.FULL_BODY) == true

    /** Switches between front and back camera and remembers the choice. */
    fun switchCamera() = viewModelScope.launch {
        val current = settings.settings.first().useFrontCamera
        settings.setUseFrontCamera(!current)
    }

    companion object {
        val Factory = physioViewModelFactory { SessionViewModel(it.settingsRepository) }
    }
}

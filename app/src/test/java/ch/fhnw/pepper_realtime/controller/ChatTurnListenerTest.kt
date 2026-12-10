package ch.fhnw.pepper_realtime.controller

import android.app.Application
import ch.fhnw.pepper_realtime.R
import ch.fhnw.pepper_realtime.robot.RobotController
import ch.fhnw.pepper_realtime.ui.ChatViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Test
import org.mockito.kotlin.*

class ChatTurnListenerTest {
    @Test fun `thinking stops direct audio even when Azure recognition is not running`() {
        val viewModel = mock<ChatViewModel>()
        val app = mock<Application>()
        whenever(viewModel.getApplication<Application>()).thenReturn(app)
        whenever(app.getString(R.string.status_thinking)).thenReturn("Thinking")
        val audio = mock<AudioInputController>()
        whenever(audio.isSttRunning).thenReturn(false)
        whenever(audio.isCapturing).thenReturn(true)
        ChatTurnListener(viewModel, mock(), audio, mock(), null, null).onEnterThinking()
        verify(audio).stopContinuousRecognition()
        verify(viewModel).setStatusText("Thinking")
    }

    @Test fun `listening stays muted when a media tool holds tool mute`() {
        val viewModel = mock<ChatViewModel>()
        val app = mock<Application>()
        whenever(viewModel.getApplication<Application>()).thenReturn(app)
        whenever(app.getString(R.string.status_muted_tap_to_unmute)).thenReturn("Muted")
        whenever(viewModel.userWantsMicOn).thenReturn(MutableStateFlow(true))

        val robotFocus = mock<RobotFocusManager>()
        val robotController = mock<RobotController>()
        whenever(robotController.isRobotHardwareAvailable()).thenReturn(false)
        whenever(robotFocus.robotController).thenReturn(robotController)

        val audio = mock<AudioInputController>()
        whenever(audio.isToolMuted).thenReturn(true)
        whenever(audio.isMuted).thenReturn(true)

        ChatTurnListener(viewModel, mock(), audio, robotFocus, null, null).onEnterListening()
        verify(audio, never()).unmute()
        verify(audio, never()).startContinuousRecognition()
        verify(audio).stopContinuousRecognition()
    }
}

package com.starreacher.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.starreacher.app.ui.StarReacherApp
import com.starreacher.app.ui.StarReacherTheme
import com.starreacher.app.ui.StarReacherViewModel

class MainActivity : ComponentActivity() {
    private var pendingAction by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingAction = intent?.action
        setContent {
            StarReacherTheme {
                val vm: StarReacherViewModel = viewModel()
                LaunchedEffect(pendingAction) {
                    val action = pendingAction
                    if (action != null) {
                        vm.handleIntentAction(action)
                        pendingAction = null
                    }
                }
                StarReacherApp(vm)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingAction = intent.action
    }

    companion object {
        const val ACTION_CHECKUPS = "com.starreacher.app.action.CHECKUPS"
        const val ACTION_CHECKUP_REASON = "com.starreacher.app.action.CHECKUP_REASON"
        const val ACTION_CHECKUP_SNOOZE = "com.starreacher.app.action.CHECKUP_SNOOZE"
        const val ACTION_DIET = "com.starreacher.app.action.DIET"
    }
}

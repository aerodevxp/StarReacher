package com.starreacher.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.viewmodel.compose.viewModel
import com.starreacher.app.ui.StarReacherApp
import com.starreacher.app.ui.StarReacherTheme
import com.starreacher.app.ui.StarReacherViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            StarReacherTheme {
                val vm: StarReacherViewModel = viewModel()
                StarReacherApp(vm)
            }
        }
    }
}

package com.starreacher.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.viewmodel.compose.viewModel
import com.starreacher.app.ui.StarreacherApp
import com.starreacher.app.ui.StarreacherTheme
import com.starreacher.app.ui.StarreacherViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            StarreacherTheme {
                val vm: StarreacherViewModel = viewModel()
                StarreacherApp(vm)
            }
        }
    }
}

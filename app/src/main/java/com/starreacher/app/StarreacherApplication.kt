package com.starreacher.app

import android.app.Application
import com.starreacher.app.data.AppRepository
import com.starreacher.app.data.WorkoutStore

class StarreacherApplication : Application() {
    val repository: AppRepository by lazy { AppRepository(WorkoutStore(this)) }
}

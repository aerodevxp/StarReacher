package com.starreacher.app

import android.app.Application
import com.starreacher.app.data.AppRepository
import com.starreacher.app.data.WorkoutStore
import com.starreacher.app.notify.Sfx

class StarReacherApplication : Application() {
    val repository: AppRepository by lazy { AppRepository(WorkoutStore(this)) }

    override fun onCreate() {
        super.onCreate()
        Sfx.preload(this)
    }
}

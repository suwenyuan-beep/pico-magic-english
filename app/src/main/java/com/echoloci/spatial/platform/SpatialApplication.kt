package com.echoloci.spatial.platform

import android.app.Application
import com.echoloci.spatial.mainApp
import com.echoloci.spatial.state.EchoLociAppRuntime
import com.pico.spatial.ui.foundation.dsl.launch

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        EchoLociAppRuntime.getOrCreate(this)
        launch(::mainApp)
    }

    override fun onTerminate() {
        EchoLociAppRuntime.getOrCreate(this).dispose()
        super.onTerminate()
    }
}

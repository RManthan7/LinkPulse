package com.linkpulse.app

import android.app.Application
import com.linkpulse.app.data.LinkPulseRepository

class LinkPulseApp : Application() {
    lateinit var repository: LinkPulseRepository
        private set

    override fun onCreate() {
        super.onCreate()
        repository = LinkPulseRepository(applicationContext)
    }
}

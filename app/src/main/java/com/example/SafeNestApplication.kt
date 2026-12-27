package com.example

import android.app.Application
import com.example.service.SupervisionService

class SafeNestApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        SupervisionService.createChannel(this)
    }
}

package com.ferry.transfer

import android.app.Application
import com.ferry.transfer.core.FerryController

class FerryApp : Application() {
    override fun onCreate() {
        super.onCreate()
        FerryController.init(this)
    }
}
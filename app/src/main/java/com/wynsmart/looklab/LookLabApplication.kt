package com.wynsmart.looklab

import android.app.Application
import com.wynsmart.looklab.update.UpdateManager

class LookLabApplication : Application() {
    val updateManager: UpdateManager by lazy { UpdateManager(this) }
}

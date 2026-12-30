package com.wynsmart.looklab

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wynsmart.looklab.ui.LookLabTheme
import com.wynsmart.looklab.ui.UpdateScreen

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val manager = (application as LookLabApplication).updateManager
        manager.checkForUpdate(auto = true)

        setContent {
            val state by manager.state.collectAsStateWithLifecycle()
            LookLabTheme {
                UpdateScreen(
                    state = state,
                    onCheck = { manager.checkForUpdate() },
                    onDownload = { manager.downloadUpdate() },
                    onInstall = { manager.install(this@MainActivity) },
                )
            }
        }
    }
}

package com.wynsmart.looklab

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.wynsmart.looklab.ui.LookLabApp
import com.wynsmart.looklab.ui.LookLabTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val manager = (application as LookLabApplication).updateManager
        manager.checkForUpdate(auto = true)

        setContent {
            LookLabTheme {
                LookLabApp(
                    updateManager = manager,
                )
            }
        }
    }
}

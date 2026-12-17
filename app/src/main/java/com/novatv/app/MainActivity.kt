package com.novatv.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.novatv.app.core.theme.NovaTvTheme
import com.novatv.app.ui.NovaTvApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val appContainer = (application as NovaTvApplication).appContainer

        setContent {
            NovaTvTheme {
                NovaTvApp(appContainer = appContainer)
            }
        }
    }
}

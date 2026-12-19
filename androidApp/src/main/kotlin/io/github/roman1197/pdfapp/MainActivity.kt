package io.github.roman1197.pdfapp

import android.content.Intent
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.roman1197.pdfapp.platform.AndroidPlatformServices
import io.github.roman1197.pdfapp.ui.App

class MainActivity : FragmentActivity() {
    private lateinit var services: AndroidPlatformServices

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        services = AndroidPlatformServices(this)
        if (savedInstanceState == null) services.handleIntent(intent)
        setContent {
            App(services, backHandler = { enabled, onBack -> BackHandler(enabled = enabled, onBack = onBack) })
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        services.handleIntent(intent)
    }
}

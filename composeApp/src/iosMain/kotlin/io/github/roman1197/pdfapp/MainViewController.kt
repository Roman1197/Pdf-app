package io.github.roman1197.pdfapp

import androidx.compose.ui.window.ComposeUIViewController
import io.github.roman1197.pdfapp.platform.IosPlatformServices
import io.github.roman1197.pdfapp.ui.App

private val services = IosPlatformServices()

fun MainViewController() = ComposeUIViewController { App(services) }

package com.qcomtoolbox.calques

import android.content.ClipData
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.qcomtoolbox.calques.editor.EditorScreen
import com.qcomtoolbox.calques.home.HomeScreen
import com.qcomtoolbox.calques.ui.CalquesTheme

class MainActivity : ComponentActivity() {
    private val model: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        if (savedInstanceState == null) model.handle(intent)
        setContent {
            CalquesTheme {
                val snackbar = remember { SnackbarHostState() }
                val editor = model.editor
                val message = model.message ?: editor?.message
                LaunchedEffect(message) {
                    if (message == null) return@LaunchedEffect
                    snackbar.showSnackbar(message)
                    model.message = null
                    editor?.message = null
                }
                LaunchedEffect(model.shareRequest) {
                    val (uri, mime) = model.shareRequest ?: return@LaunchedEffect
                    model.shareRequest = null
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = mime
                        putExtra(Intent.EXTRA_STREAM, uri)
                        clipData = ClipData.newRawUri(null, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(send, null))
                }
                Surface(Modifier.fillMaxSize()) {
                    Box {
                        Crossfade(editor, label = "écran") { state ->
                            if (state == null) HomeScreen(model) else EditorScreen(state, model::close, model::export)
                        }
                        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 88.dp))
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        model.handle(intent)
    }

    override fun onStop() {
        super.onStop()
        model.flush()
    }
}

package dev.riley.jarvis

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.riley.jarvis.app.JarvisApplication
import dev.riley.jarvis.ui.shell.JarvisApp
import dev.riley.jarvis.ui.theme.JarvisTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val graph = (application as JarvisApplication).graph
        setContent { JarvisTheme { JarvisApp(graph) } }
    }
}

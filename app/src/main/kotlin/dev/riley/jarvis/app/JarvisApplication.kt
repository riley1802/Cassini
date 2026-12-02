package dev.riley.jarvis.app

import android.app.Application

class JarvisApplication : Application() {
    val graph: AppGraph by lazy { AppGraph(this) }
}

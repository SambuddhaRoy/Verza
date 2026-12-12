package com.verza

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.allowRgb565
import coil3.request.crossfade
import kotlinx.coroutines.launch

class VerzaApp : Application(), SingletonImageLoader.Factory {
    lateinit var graph: Graph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = Graph(this)
        // The settings file is read once, and the first frame waits on it (MainActivity): read it now, while
        // the activity is still being made.
        graph.scope.launch(kotlinx.coroutines.Dispatchers.IO) { graph.settings.font.get() }
    }

    /**
     * Every picture fades in as it arrives, rather than appearing in one frame. On a low-RAM phone a cover
     * with no transparency is decoded at 16-bit colour, half the memory and half the upload to the GPU.
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context).crossfade(true)
        .allowRgb565(getSystemService(android.app.ActivityManager::class.java).isLowRamDevice).build()
}

/** The app's [Graph], from any context. */
val android.content.Context.graph: Graph get() = (applicationContext as VerzaApp).graph

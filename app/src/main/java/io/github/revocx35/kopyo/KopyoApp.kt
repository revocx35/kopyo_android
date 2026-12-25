package io.github.revocx35.kopyo

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import io.github.revocx35.kopyo.data.AppGraph
import okio.Path.Companion.toOkioPath

class KopyoApp : Application(), SingletonImageLoader.Factory {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        graph.start()
    }

    /** Pictures come from Kopyo too, so they need its session and certificate. */
    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { graph.http })) }
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("art").toOkioPath()).maxSizeBytes(150L * 1024 * 1024).build() }
        .crossfade(true)
        .build()
}

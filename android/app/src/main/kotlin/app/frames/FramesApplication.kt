package app.frames

import android.app.Application
import app.frames.core.OkHttpTransport
import app.frames.design.SignalAppearance
import app.frames.xray.SpotifyAccount
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory

class FramesApplication : Application(), SingletonImageLoader.Factory {
    val store by lazy { SessionStore(this) }
    val model by lazy { AppModel(store) }
    val start by lazy { StartPreferences(this, store) }
    val spotify by lazy { SpotifyAccount(this, store, model.http) }

    override fun onCreate() {
        super.onCreate()
        SignalAppearance.load(this)
    }

    /** Fire-TV-Sticks haben wenig Speicher, dort bleibt der Bildspeicher kleiner. */
    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { OkHttpTransport.shared })) }
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, if (BuildConfig.IS_TV) 0.18 else 0.25).build() }
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("bilder")).maxSizeBytes(if (BuildConfig.IS_TV) 120L shl 20 else 300L shl 20).build() }
        .build()
}

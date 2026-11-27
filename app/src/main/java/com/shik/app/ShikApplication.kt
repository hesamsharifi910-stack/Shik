package com.shik.app

import android.app.Application
import android.content.Context
import android.graphics.drawable.BitmapDrawable
import androidx.core.graphics.drawable.toBitmap
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.DataSource
import coil.decode.VideoFrameDecoder
import coil.disk.DiskCache
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.key.Keyer
import coil.memory.MemoryCache
import coil.request.Options
import com.shik.app.content.AppIconRef

/** Shared Coil loader with generous RAM/disk thumbnail caches, video frames, and lazy app icons. */
class ShikApplication : Application(), ImageLoaderFactory {
    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .components {
                add(AppIconKeyer())
                add(AppIconFetcher.Factory(applicationContext))
                add(VideoFrameDecoder.Factory())
            }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("shik_media_thumbnails"))
                    .maxSizeBytes(80L * 1024L * 1024L)
                    .build()
            }
            .crossfade(false)
            .build()
    }
}

private class AppIconKeyer : Keyer<AppIconRef> {
    override fun key(data: AppIconRef, options: Options): String = "app_icon:${data.packageName}"
}

private class AppIconFetcher(
    private val context: Context,
    private val data: AppIconRef
) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val pm = context.packageManager
        val rawDrawable = pm.getApplicationIcon(data.packageName)
        val bitmap = rawDrawable.toBitmap(width = 96, height = 96)
        return DrawableResult(
            drawable = BitmapDrawable(context.resources, bitmap),
            isSampled = false,
            dataSource = DataSource.DISK
        )
    }

    class Factory(private val context: Context) : Fetcher.Factory<AppIconRef> {
        override fun create(data: AppIconRef, options: Options, imageLoader: ImageLoader): Fetcher =
            AppIconFetcher(context, data)
    }
}

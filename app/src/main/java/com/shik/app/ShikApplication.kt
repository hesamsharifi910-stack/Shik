package com.shik.app

import android.app.Application
import android.content.ContentUris
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.media.MediaMetadataRetriever
import android.net.Uri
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
import com.shik.app.content.AudioCoverRef

/** Shared Coil loader with generous RAM/disk caches, video frames, app icons, and audio album art. */
class ShikApplication : Application(), ImageLoaderFactory {
    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .components {
                add(AppIconKeyer())
                add(AppIconFetcher.Factory(applicationContext))
                add(AudioCoverKeyer())
                add(AudioCoverFetcher.Factory(applicationContext))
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

private class AudioCoverKeyer : Keyer<AudioCoverRef> {
    override fun key(data: AudioCoverRef, options: Options): String =
        "audio_cover:${data.uri ?: data.filePath}:${data.albumId}"
}

private class AudioCoverFetcher(
    private val context: Context,
    private val data: AudioCoverRef
) : Fetcher {
    override suspend fun fetch(): FetchResult? {
        val embedded = extractEmbeddedArt()
        if (embedded != null) {
            return DrawableResult(
                drawable = BitmapDrawable(context.resources, embedded),
                isSampled = true,
                dataSource = DataSource.DISK
            )
        }
        val albumId = data.albumId ?: return null
        if (albumId <= 0L) return null
        val albumArtUri = ContentUris.withAppendedId(
            Uri.parse("content://media/external/audio/albumart"),
            albumId
        )
        val albumBitmap = runCatching {
            context.contentResolver.openInputStream(albumArtUri)?.use { input ->
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                val bytes = input.readBytes()
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 256 && bounds.outHeight / sample > 256) {
                    sample *= 2
                }
                BitmapFactory.decodeByteArray(
                    bytes,
                    0,
                    bytes.size,
                    BitmapFactory.Options().apply { inSampleSize = sample }
                )
            }
        }.getOrNull() ?: return null

        return DrawableResult(
            drawable = BitmapDrawable(context.resources, albumBitmap),
            isSampled = true,
            dataSource = DataSource.DISK
        )
    }

    private fun extractEmbeddedArt(): android.graphics.Bitmap? = runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            when {
                data.uri != null -> retriever.setDataSource(context, data.uri)
                !data.filePath.isNullOrBlank() -> retriever.setDataSource(data.filePath)
                else -> return null
            }
            val bytes = retriever.embeddedPicture ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 256 && bounds.outHeight / sample > 256) {
                sample *= 2
            }
            BitmapFactory.decodeByteArray(
                bytes,
                0,
                bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample }
            )
        } finally {
            runCatching { retriever.release() }
        }
    }.getOrNull()

    class Factory(private val context: Context) : Fetcher.Factory<AudioCoverRef> {
        override fun create(data: AudioCoverRef, options: Options, imageLoader: ImageLoader): Fetcher =
            AudioCoverFetcher(context, data)
    }
}

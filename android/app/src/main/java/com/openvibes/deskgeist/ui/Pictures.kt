package com.openvibes.deskgeist.ui

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.openvibes.deskgeist.Api
import com.openvibes.deskgeist.ApiException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Pictures from the server need the token, so they are fetched here and kept in a small memory cache. */
private object PictureCache {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    fun get(key: String): Bitmap? = cache.get(key)
    fun put(key: String, b: Bitmap) { cache.put(key, b) }
}

private fun decode(bytes: ByteArray, maxSide: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= maxSide || bounds.outHeight / (sample * 2) >= maxSide) sample *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
}

@Composable
fun RemotePicture(path: String, api: Api?, modifier: Modifier = Modifier, description: String, fill: ContentScale = ContentScale.Crop, maxSide: Int = 1400, backdrop: Color = C.s2) {
    val image by produceState<ImageBitmap?>(PictureCache.get(path)?.asImageBitmap(), path) {
        if (value == null && api != null) {
            value = try {
                withContext(Dispatchers.IO) { decode(api.bytes(path), maxSide) }?.also { PictureCache.put(path, it) }?.asImageBitmap()
            } catch (_: ApiException) { null }
        }
    }
    Box(modifier.clip(Radius).background(backdrop)) {
        image?.let { Image(it, description, Modifier.fillMaxSize(), contentScale = fill) }
    }
}

@Composable
fun LocalPicture(uri: Uri, modifier: Modifier = Modifier, side: Dp = 36.dp) {
    val resolver: ContentResolver = LocalContext.current.contentResolver
    val image by produceState<ImageBitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            try { resolver.openInputStream(uri)?.use { decode(it.readBytes(), 160) }?.asImageBitmap() } catch (_: Exception) { null }
        }
    }
    Box(modifier.size(side).clip(Radius).background(C.s2)) {
        image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

/** A thumbnail that opens the whole picture. */
@Composable
fun PictureThumb(path: String, api: Api?, description: String, size: Dp = 120.dp) {
    var open by remember { mutableStateOf(false) }
    RemotePicture(path, api, Modifier.size(size).clickable { open = true }, description, maxSide = 600)
    if (open) Dialog({ open = false }, DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(C.ink.copy(alpha = 0.96f)).clickable { open = false }.padding(12.dp), contentAlignment = Alignment.Center) {
            RemotePicture(path, api, Modifier.fillMaxSize(), description, fill = ContentScale.Fit, maxSide = 2400, backdrop = Color.Transparent)
        }
    }
}

package com.thordeck.app.data

import android.content.ContentValues
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.Display
import com.thordeck.app.service.ThorDeckAccessibilityService
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

data class DisplayTargets(
    val topDisplayId: Int,
    val bottomDisplayId: Int
)

object ScreenshotManager {

    private val shellExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun resolveDisplayTargets(context: Context): DisplayTargets {
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val displays = dm.displays
        val topId = Display.DEFAULT_DISPLAY
        val secondary = displays.firstOrNull { it.displayId != Display.DEFAULT_DISPLAY }
        return DisplayTargets(
            topDisplayId = topId,
            bottomDisplayId = secondary?.displayId ?: 1
        )
    }

    /**
     * Captures the requested display ID as a PNG into public Pictures/Screenshots via MediaStore.
     * Uses AccessibilityService.takeScreenshot(displayId, ...) (API 30+, rootless) when active,
     * with a fallback attempt to shell `screencap -d <displayId> -p` if available.
     */
    fun captureDisplay(
        context: Context,
        displayId: Int,
        displayTag: String,
        onResult: (Result<String>) -> Unit
    ) {
        val service = ThorDeckAccessibilityService.instance
        if (service != null) {
            service.takeDisplayScreenshot(displayId, displayTag, onResult)
            return
        }

        // Fallback: attempt local shell screencap (works if app/environment has shell permission)
        val appContext = context.applicationContext
        shellExecutor.execute {
            val shellAttempt = runCatching {
                val proc = ProcessBuilder("screencap", "-d", displayId.toString(), "-p").start()
                val bytes = proc.inputStream.use { it.readBytes() }
                val exit = proc.waitFor()
                if (exit != 0 || bytes.size < 64) {
                    throw IOException("Enable Thor Deck Accessibility Service to capture D$displayId")
                }
                savePngToGallery(appContext, bytes, displayTag)
            }
            mainHandler.post { onResult(shellAttempt) }
        }
    }

    fun savePngToGallery(
        context: Context,
        pngBytes: ByteArray,
        displayTag: String
    ): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "ThorDeck_${displayTag}_$stamp.png"

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(
                MediaStore.Images.Media.RELATIVE_PATH,
                "${Environment.DIRECTORY_PICTURES}/Screenshots"
            )
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }

        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("MediaStore insert failed")

        try {
            resolver.openOutputStream(uri)?.use { out ->
                out.write(pngBytes)
                out.flush()
            } ?: throw IOException("Unable to open MediaStore output stream")

            val done = ContentValues().apply {
                put(MediaStore.Images.Media.IS_PENDING, 0)
            }
            resolver.update(uri, done, null, null)
            return fileName
        } catch (t: Throwable) {
            resolver.delete(uri, null, null)
            throw t
        }
    }
}

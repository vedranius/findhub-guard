package com.findhubguard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Drawable
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream

/**
 * Utility to load tracker icons from built-in drawables or custom PNG files.
 *
 * Icon references use the format:
 *   "builtin:ic_tracker_camera"  — references a drawable resource
 *   "custom:filename.png"        — references a file in filesDir/icons/
 */
object TrackerIconHelper {

    data class IconOption(@DrawableRes val resId: Int, val key: String, val labelResId: Int)

    val builtInIcons = listOf(
        IconOption(R.drawable.ic_tracker_default, "builtin:ic_tracker_default", R.string.icon_default),
        IconOption(R.drawable.ic_tracker_camera, "builtin:ic_tracker_camera", R.string.icon_camera),
        IconOption(R.drawable.ic_tracker_wallet, "builtin:ic_tracker_wallet", R.string.icon_wallet),
        IconOption(R.drawable.ic_tracker_backpack, "builtin:ic_tracker_backpack", R.string.icon_backpack),
        IconOption(R.drawable.ic_tracker_bag, "builtin:ic_tracker_bag", R.string.icon_bag),
        IconOption(R.drawable.ic_tracker_dog, "builtin:ic_tracker_dog", R.string.icon_dog),
        IconOption(R.drawable.ic_tracker_cat, "builtin:ic_tracker_cat", R.string.icon_cat),
        IconOption(R.drawable.ic_tracker_car, "builtin:ic_tracker_car", R.string.icon_car),
        IconOption(R.drawable.ic_tracker_bicycle, "builtin:ic_tracker_bicycle", R.string.icon_bicycle),
        IconOption(R.drawable.ic_tracker_laptop, "builtin:ic_tracker_laptop", R.string.icon_laptop),
        IconOption(R.drawable.ic_tracker_keys, "builtin:ic_tracker_keys", R.string.icon_keys),
        IconOption(R.drawable.ic_tracker_tag, "builtin:ic_tracker_tag", R.string.icon_tag),
    )

    /** Load a Drawable from an icon reference string. */
    fun loadIcon(ctx: Context, iconRef: String): Drawable? {
        if (iconRef.startsWith("builtin:")) {
            val resName = iconRef.removePrefix("builtin:")
            val resId = ctx.resources.getIdentifier(resName, "drawable", ctx.packageName)
            return if (resId != 0) ContextCompat.getDrawable(ctx, resId) else null
        }
        if (iconRef.startsWith("custom:")) {
            val filename = iconRef.removePrefix("custom:")
            val file = File(ctx.filesDir, "icons/$filename")
            if (file.exists()) {
                val bmp = BitmapFactory.decodeFile(file.absolutePath)
                return if (bmp != null) android.graphics.drawable.BitmapDrawable(ctx.resources, bmp) else null
            }
        }
        return ContextCompat.getDrawable(ctx, R.drawable.ic_tracker_default)
    }

    /** Load a Bitmap from an icon reference string (for ImageView). */
    fun loadBitmap(ctx: Context, iconRef: String): Bitmap? {
        if (iconRef.startsWith("builtin:")) {
            val resName = iconRef.removePrefix("builtin:")
            val resId = ctx.resources.getIdentifier(resName, "drawable", ctx.packageName)
            return if (resId != 0) {
                val d = ContextCompat.getDrawable(ctx, resId)
                if (d is android.graphics.drawable.BitmapDrawable) d.bitmap else null
            } else null
        }
        if (iconRef.startsWith("custom:")) {
            val filename = iconRef.removePrefix("custom:")
            val file = File(ctx.filesDir, "icons/$filename")
            if (file.exists()) return BitmapFactory.decodeFile(file.absolutePath)
        }
        return null
    }

    /** Save a cropped/resized bitmap as a custom icon. Returns the icon reference string. */
    fun saveCustomIcon(ctx: Context, trackerName: String, bitmap: Bitmap): String {
        val dir = File(ctx.filesDir, "icons")
        dir.mkdirs()
        val filename = "custom_${trackerName.replace(Regex("[^a-zA-Z0-9_]"), "_")}_${System.currentTimeMillis()}.png"
        val file = File(dir, filename)
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return "custom:$filename"
    }

    /** Delete a custom icon file. */
    fun deleteCustomIcon(ctx: Context, iconRef: String) {
        if (iconRef.startsWith("custom:")) {
            val filename = iconRef.removePrefix("custom:")
            File(ctx.filesDir, "icons/$filename").delete()
        }
    }
}

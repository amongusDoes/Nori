package frqme.isa.nori.drawer

import frqme.isa.nori.R
import android.os.Process
import android.os.Bundle
import android.graphics.Rect
import android.content.pm.LauncherApps
import android.content.ContextWrapper
import android.app.ActivityOptions
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.compose.ui.graphics.ImageBitmap
import frqme.isa.nori.settings.IconPackStyle
import java.util.Locale

data class AppInfo(
    val label: String,
    val packageName: String,
    val className: String,
    // Pre-rasterized off the main thread so composing the grid never stalls.
    val icon: ImageBitmap,
    /** Wallpaper-tinted icon built from the app's monochrome layer, if it has one. */
    val themedIcon: ImageBitmap? = null,
    /** Icon supplied by the selected third-party icon pack, if it has one. */
    val packIcon: ImageBitmap? = null,
    val isAdaptive: Boolean = false,
    val adaptiveBackground: ImageBitmap? = null,
    val adaptiveForeground: ImageBitmap? = null,
    val category: AppCategory = AppCategory.TOOLS,
) {
    val searchKey: String = "$label $packageName".lowercase(Locale.getDefault())

    fun displayIcon(pack: IconPackStyle, packPackage: String?): ImageBitmap = when {
        packPackage != null -> packIcon ?: icon
        pack == IconPackStyle.THEMED -> themedIcon ?: icon
        else -> icon
    }
}

/**
 * Starts an app through LauncherApps with Hina's own zoom-and-fade transition.
 * Some phone makers ignore icon-reveal transitions for third-party launchers
 * and fall back to a slide from the right, so a custom animation is requested.
 */
fun launchApp(context: Context, app: AppInfo) {
    val component = ComponentName(app.packageName, app.className)
    val origin = LaunchOrigin.recent()
    var bounds: Rect? = null
    if (origin != null) {
        val half = (28 * context.resources.displayMetrics.density).toInt()
        val left = (origin.x - half).toInt()
        val top = (origin.y - half).toInt()
        bounds = Rect(left, top, left + half * 2, top + half * 2)
    }
    val options: Bundle = ActivityOptions
        .makeCustomAnimation(context, R.anim.hina_launch_enter, R.anim.hina_launch_exit)
        .toBundle()
    val launched = runCatching {
        val apps = context.getSystemService(LauncherApps::class.java)
        apps.startMainActivity(component, Process.myUserHandle(), bounds, options)
    }.isSuccess
    if (!launched) {
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        bounds?.let { intent.sourceBounds = it }
        context.startActivity(intent, options)
    }
}

package frqme.isa.nori.drawer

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
 * Starts an app the way a stock launcher does: through LauncherApps, with the
 * new window revealed out of the tapped icon instead of the default
 * slide-in from the right.
 */
fun launchApp(context: Context, app: AppInfo) {
    val component = ComponentName(app.packageName, app.className)
    val activity = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
        .firstOrNull { it is Activity } as? Activity
    val origin = LaunchOrigin.recent()
    var bounds: Rect? = null
    var options: Bundle? = null
    if (activity != null && origin != null) {
        val half = (28 * context.resources.displayMetrics.density).toInt()
        val left = (origin.x - half).toInt()
        val top = (origin.y - half).toInt()
        bounds = Rect(left, top, left + half * 2, top + half * 2)
        options = ActivityOptions
            .makeClipRevealAnimation(activity.window.decorView, left, top, half * 2, half * 2)
            .toBundle()
    }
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

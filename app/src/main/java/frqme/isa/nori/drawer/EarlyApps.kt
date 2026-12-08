package frqme.isa.nori.drawer

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import frqme.isa.nori.settings.IconPackStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Loads only [packages] (the dock's apps), so the dock fills in long before the full app list is
 * ready. A handful of lookups instead of the whole phone.
 */
@Composable
fun rememberEarlyApps(packages: List<String>, iconPx: Int): List<AppInfo> {
    val context = LocalContext.current
    var apps by remember { mutableStateOf(emptyList<AppInfo>()) }
    LaunchedEffect(packages, iconPx) {
        apps = if (packages.isEmpty()) {
            emptyList()
        } else {
            withContext(Dispatchers.IO) { packages.mapNotNull { loadOne(context, it, iconPx.coerceAtLeast(1)) } }
        }
    }
    return apps
}

private fun loadOne(context: Context, packageName: String, px: Int): AppInfo? = runCatching {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(packageName)
    val info = pm.queryIntentActivities(intent, 0).firstOrNull() ?: return null
    AppInfo(
        label = info.loadLabel(pm).toString(),
        packageName = packageName,
        className = info.activityInfo.name,
        icon = rasterize(info.loadIcon(pm), px),
        category = AppCategories.from(packageName, info.activityInfo.applicationInfo),
    )
}.getOrNull()

/**
 * The dock's icons from the last run, a few small PNGs. Read on the first frame, so the dock is
 * never an empty pill while the phone's apps are being listed. Saved as the icons were shown
 * (pack or themed look included) and replaced as soon as the real list arrives.
 */
object DockSnapshot {
    private fun dir(context: Context): File = File(context.filesDir, "dock-snapshot").also { it.mkdirs() }

    fun save(context: Context, apps: List<AppInfo>, packages: List<String>, pack: IconPackStyle, packPackage: String?) {
        runCatching {
            val directory = dir(context)
            val lines = ArrayList<String>()
            for (name in packages) {
                val app = apps.firstOrNull { it.packageName == name } ?: continue
                File(directory, "$name.png").outputStream().use { out ->
                    app.displayIcon(pack, packPackage).asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                lines += "${app.packageName}\t${app.className}\t${app.label.replace('\t', ' ')}"
            }
            File(directory, "index.txt").writeText(lines.joinToString("\n"))
            directory.listFiles { f -> f.extension == "png" && f.nameWithoutExtension !in packages }?.forEach { it.delete() }
        }
    }

    fun load(context: Context): List<AppInfo> = runCatching {
        val directory = dir(context)
        val index = File(directory, "index.txt")
        if (!index.isFile) return emptyList()
        index.readLines().mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size < 3) return@mapNotNull null
            val bitmap = BitmapFactory.decodeFile(File(directory, "${parts[0]}.png").path) ?: return@mapNotNull null
            AppInfo(label = parts[2], packageName = parts[0], className = parts[1], icon = bitmap.asImageBitmap())
        }
    }.getOrDefault(emptyList())
}

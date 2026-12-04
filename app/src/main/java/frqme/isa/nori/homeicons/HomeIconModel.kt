package frqme.isa.nori.homeicons

import androidx.compose.ui.platform.LocalConfiguration
import android.content.res.Configuration
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Home-screen icon grid uses the same cell grid as widgets. */
const val HOME_ICON_COLUMNS = 4
const val HOME_ICON_ROWS = 5
const val HOME_ICON_MAX_SPAN = 2

data class HomeIconItem(
    val id: String = UUID.randomUUID().toString(),
    val packageName: String,
    val column: Int,
    val row: Int,
    val width: Int = 1,
    val height: Int = 1,
    val isFolder: Boolean = false,
    val folderName: String = "Folder",
    val folderPackages: List<String> = emptyList(),
    /** Home page index. Missing values in old saved layouts load as 0. */
    val page: Int = 0,
)

fun HomeIconItem.clamped(): HomeIconItem = copy(
    width = width.coerceIn(1, HOME_ICON_MAX_SPAN).coerceAtMost(HOME_ICON_COLUMNS - column).coerceAtLeast(1),
    height = height.coerceIn(1, HOME_ICON_MAX_SPAN).coerceAtMost(HOME_ICON_ROWS - row).coerceAtLeast(1),
    page = normalizeHomePage(page),
)

internal fun overlaps(a: HomeIconItem, b: HomeIconItem): Boolean =
    a.page == b.page &&
        a.column < b.column + b.width &&
        a.column + a.width > b.column &&
        a.row < b.row + b.height &&
        a.row + a.height > b.row

internal fun fits(item: HomeIconItem, others: List<HomeIconItem>, blocked: Set<Pair<Int, Int>> = emptySet()): Boolean {
    if (item.column < 0 || item.row < 0 ||
        item.column + item.width > HOME_ICON_COLUMNS ||
        item.row + item.height > HOME_ICON_ROWS) return false
    for (r in item.row until item.row + item.height) {
        for (c in item.column until item.column + item.width) {
            if ((c to r) in blocked) return false
        }
    }
    return others.none { it.id != item.id && overlaps(it, item) }
}

fun nextFreeIconPosition(
    items: List<HomeIconItem>,
    blocked: Set<Pair<Int, Int>> = emptySet(),
    page: Int = 0,
): Pair<Int, Int>? {
    val targetPage = normalizeHomePage(page)
    for (row in 0 until HOME_ICON_ROWS) {
        for (column in 0 until HOME_ICON_COLUMNS) {
            val probe = HomeIconItem(packageName = "", column = column, row = row, page = targetPage)
            if (fits(probe, items, blocked)) return column to row
        }
    }
    return null
}

class HomeIconStore(context: Context, private val landscape: Boolean = false) {
    private val prefs = context.getSharedPreferences("nori_home_icons", Context.MODE_PRIVATE)
    private val key = if (landscape) KEY_LANDSCAPE else KEY_PORTRAIT

    init {
        // Portrait and landscape keep separate icon layouts; landscape starts
        // from the existing layout the first time.
        if (!prefs.contains(KEY_LANDSCAPE) && prefs.contains(KEY_PORTRAIT)) {
            prefs.edit().putString(KEY_LANDSCAPE, prefs.getString(KEY_PORTRAIT, null)).apply()
        }
    }

    var saved by mutableStateOf(load())
        private set

    private fun load(): List<HomeIconItem> {
        val raw = prefs.getString(key, null)
            ?: (if (landscape) prefs.getString(KEY_PORTRAIT, null) else null)
            ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val obj = array.optJSONObject(index) ?: return@mapNotNull null
                val isFolder = obj.optBoolean("isFolder", false)
                val pkg = obj.optString("packageName", "")
                if (!isFolder && pkg.isBlank()) return@mapNotNull null
                val folderPkgs = obj.optJSONArray("folderPackages")?.let { arr ->
                    (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }
                } ?: emptyList()
                HomeIconItem(
                    id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                    packageName = pkg,
                    column = obj.optInt("column", 0),
                    row = obj.optInt("row", 0),
                    width = obj.optInt("width", 1),
                    height = obj.optInt("height", 1),
                    isFolder = isFolder,
                    folderName = obj.optString("folderName", "Folder"),
                    folderPackages = folderPkgs,
                    page = obj.optInt("page", 0),
                ).clamped()
            }
        }.getOrDefault(emptyList())
    }

    fun save(items: List<HomeIconItem>) {
        val next = items.map { it.clamped() }
        val array = JSONArray()
        next.forEach { item ->
            val obj = JSONObject()
                .put("id", item.id)
                .put("packageName", item.packageName)
                .put("column", item.column)
                .put("row", item.row)
                .put("width", item.width)
                .put("height", item.height)
                .put("isFolder", item.isFolder)
                .put("page", item.page)
            if (item.isFolder) {
                obj.put("folderName", item.folderName)
                obj.put("folderPackages", JSONArray(item.folderPackages))
            }
            array.put(obj)
        }
        prefs.edit().putString(key, array.toString()).apply()
        saved = next
    }

    private companion object {
        const val KEY_PORTRAIT = "items"
        const val KEY_LANDSCAPE = "items_landscape"
    }
}

@Composable
fun rememberHomeIconStore(): HomeIconStore {
    val context = LocalContext.current
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    return remember(context, landscape) { HomeIconStore(context, landscape) }
}

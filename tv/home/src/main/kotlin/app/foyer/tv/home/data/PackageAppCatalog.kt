package app.foyer.tv.home.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.core.content.ContextCompat
import app.foyer.protocol.ImageKind
import app.foyer.protocol.model.AppInfo
import app.foyer.tv.core.AppCatalog
import app.foyer.tv.core.LauncherConfigStore
import app.foyer.tv.home.image.ImageLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * Every app with a LEANBACK_LAUNCHER or LAUNCHER activity, except Foyer itself.
 * Reloads on package broadcasts; the hidden flag follows the launcher config.
 */
class PackageAppCatalog(
    private val context: Context,
    configStore: LauncherConfigStore,
) : AppCatalog {

    private val pm: PackageManager = context.packageManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val installed = MutableStateFlow<List<AppInfo>?>(null)

    override val apps: StateFlow<List<AppInfo>> =
        combine(installed, configStore.config) { list, config ->
            list.orEmpty().map { it.copy(hidden = it.packageName in config.hiddenPackages) }
        }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** False until the first scan finished; lets the UI tell "loading" from "no apps". */
    val loaded: StateFlow<Boolean> =
        combine(installed, configStore.config) { list, _ -> list != null }
            .stateIn(scope, SharingStarted.Eagerly, false)

    init {
        refresh()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(
            context,
            object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    intent.data?.schemeSpecificPart?.let(ImageLoader::invalidatePackage)
                    refresh()
                }
            },
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    /** Rescans installed apps in the background. Cheap; also called on every home resume. */
    fun refresh() {
        scope.launch { installed.value = scan() }
    }

    private fun scan(): List<AppInfo> {
        val tv = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER), 0,
        )
        val phone = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0,
        )
        val own = context.packageName
        val result = LinkedHashMap<String, AppInfo>()
        for ((list, isTv) in listOf(tv to true, phone to false)) {
            for (ri in list) {
                val ai = ri.activityInfo ?: continue
                val pkg = ai.packageName
                if (pkg == own || result.containsKey(pkg)) continue
                val appInfo = ai.applicationInfo
                val label = ri.loadLabel(pm)?.toString()?.trim().orEmpty().ifEmpty { pkg }
                result[pkg] = AppInfo(
                    packageName = pkg,
                    label = label,
                    isTvApp = isTv,
                    isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                    hidden = false,
                    hasBanner = isTv && (ai.banner != 0 || appInfo.banner != 0),
                )
            }
        }
        return result.values.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
    }

    override fun launch(packageName: String): Boolean {
        val intent = pm.getLeanbackLaunchIntentForPackage(packageName)
            ?: pm.getLaunchIntentForPackage(packageName)
            ?: return false
        return try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: Exception) {
            false
        }
    }

    override suspend fun imagePng(packageName: String, kind: ImageKind, maxWidthPx: Int): ByteArray? =
        withContext(Dispatchers.IO) {
            val banner = kind == ImageKind.banner
            val bmp = ImageLoader.renderAppImage(packageName, banner, maxWidthPx.coerceIn(16, 1920))
                ?: return@withContext null
            ByteArrayOutputStream().use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                bmp.recycle()
                out.toByteArray()
            }
        }
}

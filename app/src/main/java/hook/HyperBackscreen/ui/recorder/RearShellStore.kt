package hook.HyperBackscreen.ui.recorder

import android.content.Context
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Log
import hook.HyperBackscreen.bridge.PrefsBridge
import hook.HyperBackscreen.common.Constants
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/** 一份可用的外壳：几何信息与外壳图片文件。 */
internal class RearShellAsset(val geometry: RearShellGeometry, val image: File)

/** 一次录屏要套的外壳：资源 id、样式与背壳颜色代码。 */
internal data class RearShellRequest(val resourceId: Long, val style: RearShellStyle, val color: String)

/**
 * 背屏带壳录屏用的外壳资源，与系统背屏带壳截图是同一套资源包（每个包含完整、上半部两种外壳）。
 * 系统同样按资源 id 从小米公开资源接口按需下载，只缓存本机颜色那一份；这里按 id 下载选中的颜色，
 * 按接口给出的 SHA-1 校验后缓存在模块目录，之后离线可用。
 */
internal object RearShellStore {
    private const val TAG = Constants.LOG_TAG + ":RearShell"
    private const val INFO_URL = "https://i.mi.com/gallery/public/resource/download?id="
    private val FILES = RearShellStyle.entries.flatMap { listOf(it.filePrefix + "shell.png", it.filePrefix + "shell.json") }
    private val lock = Any()

    val device: String get() = Build.DEVICE

    /** 本机背壳颜色代码，与系统截图 App 读的属性相同。 */
    fun deviceColor(): String? = systemProperty("wallpaper.color.flag") ?: systemProperty("vendor.wallpaper.color.flag")

    /** 按当前设置得到要套的外壳；没开带壳或本机型没有外壳资源时为 null。 */
    fun request(context: Context): RearShellRequest? {
        if (!PrefsBridge.readRearRecordShell(context)) return null
        val color = RearShellCatalog.resolveColor(device, PrefsBridge.readRearRecordShellColor(context), deviceColor())
            ?: return null
        val resourceId = RearShellCatalog.resourceId(device, color) ?: return null
        return RearShellRequest(resourceId, RearShellStyle.fromPref(PrefsBridge.readRearRecordShellStyle(context)), color)
    }

    fun isReady(context: Context, resourceId: Long): Boolean = usable(directory(context, resourceId))

    /** 确保外壳包已在模块缓存里，返回缓存目录；拿不到时抛出异常。 */
    fun prepare(context: Context, resourceId: Long): File = synchronized(lock) {
        val dir = directory(context, resourceId)
        if (usable(dir)) return dir
        val staging = File(dir.parentFile, "$resourceId.staging")
        staging.deleteRecursively()
        check(staging.mkdirs()) { "cannot create $staging" }
        try {
            download(resourceId, staging)
            check(usable(staging)) { "shell resource $resourceId is incomplete" }
            dir.deleteRecursively()
            check(staging.renameTo(dir)) { "cannot move shell resource into $dir" }
            Log.i(TAG, "Shell resource $resourceId downloaded")
            dir
        } finally {
            staging.deleteRecursively()
        }
    }

    fun load(context: Context, resourceId: Long, style: RearShellStyle): RearShellAsset {
        val dir = prepare(context, resourceId)
        val geometry = RearShellGeometry.parse(File(dir, style.filePrefix + "shell.json").readText())
        return RearShellAsset(geometry, File(dir, style.filePrefix + "shell.png"))
    }

    private fun directory(context: Context, resourceId: Long) = File(File(context.filesDir, "rear-shell"), resourceId.toString())

    private fun usable(dir: File): Boolean = runCatching {
        RearShellStyle.entries.all { style ->
            RearShellGeometry.parse(File(dir, style.filePrefix + "shell.json").readText())
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(File(dir, style.filePrefix + "shell.png").path, bounds)
            bounds.outWidth > 0 && bounds.outHeight > 0
        }
    }.getOrDefault(false)

    private fun download(resourceId: Long, staging: File) {
        val info = Json.parseToJsonElement(httpGet(INFO_URL + resourceId).decodeToString()).jsonObject
        check(info["code"]?.jsonPrimitive?.int == 0) { "resource info rejected: $info" }
        val data = checkNotNull(info["data"]).jsonObject
        val url = checkNotNull(data["url"]).jsonPrimitive.content
        val sha1 = checkNotNull(data["sha1Base16"]).jsonPrimitive.content
        check(url.startsWith("https://")) { "unexpected download url" }
        val archive = httpGet(url)
        val digest = MessageDigest.getInstance("SHA-1").digest(archive).joinToString("") { "%02x".format(it) }
        check(digest.equals(sha1, ignoreCase = true)) { "shell archive sha1 mismatch" }
        // 只取认识的四个文件，包里其它条目和路径一概不写。
        ZipInputStream(archive.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name.substringAfterLast('/')
                if (!entry.isDirectory && name in FILES) File(staging, name).outputStream().use { zip.copyTo(it) }
            }
        }
    }

    private fun httpGet(url: String): ByteArray {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            check(connection.responseCode == HttpURLConnection.HTTP_OK) { "HTTP ${connection.responseCode}" }
            return connection.inputStream.use { input ->
                val bytes = input.readNBytes(MAX_BYTES + 1)
                check(bytes.size <= MAX_BYTES) { "response too large" }
                bytes
            }
        } finally {
            connection.disconnect()
        }
    }

    private const val MAX_BYTES = 16 shl 20

    private fun systemProperty(key: String): String? = try {
        val clazz = Class.forName("android.os.SystemProperties")
        (clazz.getMethod("get", String::class.java, String::class.java).invoke(null, key, "") as? String)
            ?.takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }
}

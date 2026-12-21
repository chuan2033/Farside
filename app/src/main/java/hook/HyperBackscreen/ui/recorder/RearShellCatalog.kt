package hook.HyperBackscreen.ui.recorder

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.roundToInt

/** 带壳样式：完整机身，或只露出上半部、上方留黑的半身。文件前缀与系统截图的外壳包一致。 */
internal enum class RearShellStyle(val prefValue: String, val filePrefix: String) {
    FULL("full", "full_"),
    HALF("half", "half_");

    companion object {
        fun fromPref(value: String?): RearShellStyle = entries.firstOrNull { it.prefValue == value } ?: FULL
    }
}

/**
 * 系统截图 App 的背屏带壳截图使用的外壳资源。每种机型、每种背壳颜色对应一个小米公开资源 id，
 * 键与系统一致：`Build.DEVICE` + 背壳颜色代码（系统属性 `wallpaper.color.flag`）。
 */
internal object RearShellCatalog {
    /** 颜色代码按系统外壳包的命名：BK 黑、WH 白、PU 紫、LG 绿。 */
    private val resourceIds: Map<String, Map<String, Long>> = mapOf(
        "pandora" to linkedMapOf(
            "BK" to 24994890488217856L,
            "WH" to 25005738663542848L,
            "PU" to 25005736619999360L,
            "LG" to 25005735444545792L,
        ),
        "popsicle" to linkedMapOf(
            "BK" to 25000238622966048L,
            "WH" to 25000242116493312L,
            "PU" to 25000241377443904L,
            "LG" to 25000240442638464L,
        ),
    )

    fun colors(device: String): List<String> = resourceIds[device]?.keys?.toList().orEmpty()

    fun resourceId(device: String, color: String): Long? = resourceIds[device]?.get(color)

    /** 偏好里存的颜色有效就用它；否则取本机背壳颜色；本机颜色也不在表里时取第一种。 */
    fun resolveColor(device: String, stored: String, deviceColor: String?): String? {
        val colors = colors(device)
        return when {
            stored in colors -> stored
            deviceColor in colors -> deviceColor
            else -> colors.firstOrNull()
        }
    }
}

/** 外壳包里 `*_shell.json` 的几何信息：背屏内容区尺寸，以及内容区到外壳四边的距离。 */
internal data class RearShellGeometry(
    val contentWidth: Float,
    val contentHeight: Float,
    val leftMargin: Float,
    val topMargin: Float,
    val rightMargin: Float,
    val bottomMargin: Float,
) {
    val shellWidth get() = contentWidth + leftMargin + rightMargin
    val shellHeight get() = contentHeight + topMargin + bottomMargin

    val isValid get() = contentWidth > 0f && contentHeight > 0f &&
        leftMargin >= 0f && topMargin >= 0f && rightMargin >= 0f && bottomMargin >= 0f

    /**
     * 按视频尺寸排版：输出尺寸取外壳尺寸（编码器要求偶数），视频铺满内容区宽度。
     * 视频比内容区矮时贴底，上方留黑，和系统带壳截图的处理一致；比内容区高时压进内容区。
     */
    fun layout(videoWidth: Int, videoHeight: Int, scale: Float = 1f): RearShellLayout {
        require(isValid && videoWidth > 0 && videoHeight > 0 && scale > 0f)
        val width = even(shellWidth * scale)
        val height = even(shellHeight * scale)
        val sx = width / shellWidth
        val sy = height / shellHeight
        val content = ShellRect(leftMargin * sx, topMargin * sy,
            (leftMargin + contentWidth) * sx, (topMargin + contentHeight) * sy)
        val fittedHeight = content.width * videoHeight / videoWidth
        val video = if (fittedHeight < content.height) {
            content.copy(top = content.bottom - fittedHeight)
        } else content
        return RearShellLayout(width, height, content, video)
    }

    private fun even(value: Float) = (value.roundToInt() / 2 * 2).coerceAtLeast(2)

    companion object {
        /** 系统外壳包把宽度字段写作 `with`。 */
        fun parse(text: String): RearShellGeometry {
            val json = Json.parseToJsonElement(text).jsonObject
            fun field(name: String) = checkNotNull(json[name]) { "missing $name" }.jsonPrimitive.float
            return RearShellGeometry(
                contentWidth = field("with"),
                contentHeight = field("height"),
                leftMargin = field("leftMargin"),
                topMargin = field("topMargin"),
                rightMargin = field("rightMargin"),
                bottomMargin = field("bottomMargin"),
            ).also { check(it.isValid) { "invalid shell geometry $it" } }
        }
    }
}

internal data class ShellRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
}

/** 输出视频的像素尺寸、背屏内容区和视频实际画到的区域（像素，原点在左上）。 */
internal data class RearShellLayout(val width: Int, val height: Int, val content: ShellRect, val video: ShellRect)

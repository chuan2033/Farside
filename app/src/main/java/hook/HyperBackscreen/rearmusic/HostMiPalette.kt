package hook.HyperBackscreen.rearmusic

import android.graphics.Bitmap
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 背屏中心自带的小米取色库（`miuix.mipalette.MiPalette`，原生库 `libMiMainColor.so`）：自带音乐卡片的取色修正
 * 和电量环、Farside 音乐卡片的小米取色都在这里。只在背屏中心进程用。
 *
 * 自带卡片（`MiPaletteHooks` 挂 `PaletteCalculator.getMainColor` / `getPaletteColor`）：
 * - 两个方法都在 [LOCK] 里执行，宿主五个并行的取色任务和电量环取色依次进行，不再互相干扰；
 * - 取主色前先把封面带过滤缩到宿主取色用的大小（[prepare]），宿主自己缩图不带过滤、取样有锯齿；
 * - 主色是默认蓝（取不出颜色的黑白封面）时，这个线程接下来的 `getPaletteColor` 改用封面平均色的
 *   neutral 色调板（[paletteArgs]），整套配色是灰色系。
 *
 * 电量环（[ringPalette]）和 Farside 音乐卡片（[cardColors]）：类和方法通过宿主的类加载器反射取得（JNI 方法名
 * 不会被混淆，不用混淆过的模式枚举）；初始化走宿主 `MiPaletteBinder` 的同一个锁和标记（`sInitLock` /
 * `sGlobalInitialized`）。宿主没有这套库或者签名变了时返回 null，电量环退回「鲜艳色」，卡片退回「封面主色」。
 */
internal object HostMiPalette {
    private const val PALETTE_CLASS = "miuix.mipalette.MiPalette"
    private const val BINDER_CLASS = "com.miui.maml.data.MiPaletteBinder"
    /** 宿主初始化用的模式：精确模式（`MiPalette.setMode(MODE_PRESION)`，原生值 1）。 */
    private const val MODE_PRECISE = 1

    /** 背屏中心进程里所有 MiPalette 原生调用共用的锁。 */
    @JvmField val LOCK = Any()

    /** 宿主取色的两个方法已经放进 [LOCK]：电量环取色不用再等宿主任务跑完、不用多算几次。 */
    @Volatile @JvmStatic var hostSerialized = false

    private class Api(
        val mainColor: Method,
        val paletteColor: Method,
        val defaultColor: Int,
        val init: Method,
        val setMode: Method,
        val initLock: Any,
        val initialized: AtomicBoolean,
    )

    @Volatile private var api: Api? = null
    @Volatile private var failed = false

    /** 记下宿主的类加载器（任意 MAML 元素的类加载器即可），第一次调用时解析。 */
    @Volatile private var loader: ClassLoader? = null

    @JvmStatic
    fun bind(classLoader: ClassLoader?) {
        if (loader == null && classLoader != null) loader = classLoader
    }

    val available: Boolean get() = !failed && loader != null

    // ================= 自带卡片的取色修正 =================

    /** 取主色用的封面：带过滤缩小后的软件位图和它的平均颜色。 */
    class Prepared(@JvmField val bitmap: Bitmap, @JvmField val average: Int)

    /** 这个线程上一次取到的主色是默认蓝时，记下封面平均色；下一次 `getPaletteColor` 用它。 */
    private val grayCover = ThreadLocal<IntArray?>()

    /**
     * 宿主取主色之前：封面转软件位图、带过滤缩到不超过宿主取色面积，算平均色。不用缩、或者处理不了时返回 null
     * （宿主照原样取）。调用方用完后回收 [Prepared.bitmap]（不是原封面时）。
     */
    @JvmStatic
    fun prepare(artwork: Bitmap?): Prepared? = runCatching {
        if (artwork == null) return@runCatching null
        val pixels = pixelsOf(artwork) ?: return@runCatching null
        val bitmap = Bitmap.createBitmap(pixels.data, pixels.width, pixels.height, Bitmap.Config.ARGB_8888)
        Prepared(bitmap, MiPaletteAccent.averageColor(pixels.data))
    }.getOrNull()

    /** 宿主取到主色之后：主色是默认蓝时为这个线程记下封面平均色，否则清掉。 */
    @JvmStatic
    fun noteMainColor(main: Int, prepared: Prepared?) {
        val api = resolve()
        if (api != null && prepared != null && MiPaletteAccent.isFallback(main, api.defaultColor)) {
            grayCover.set(intArrayOf(main, prepared.average))
        } else {
            grayCover.remove()
        }
    }

    /**
     * 宿主取色调板之前：主色是这个线程刚记下的默认蓝时，返回替换后的参数（封面平均色、neutral 方案、原档位），
     * 否则 null（原样）。
     */
    @JvmStatic
    fun paletteArgs(args: List<Any?>): Array<Any?>? {
        val gray = grayCover.get() ?: return null
        val main = args.getOrNull(0) as? Int ?: return null
        val tone = args.getOrNull(2) as? Int ?: return null
        if (main != gray[0]) return null
        return arrayOf(gray[1], MiPaletteAccent.NEUTRAL_SCHEME, tone)
    }

    // ================= 电量环与 Farside 音乐卡片 =================

    /** 用自带卡片时 [artwork] 的电量环配色，和自带卡片同一套档位。取不了色返回 null。后台线程调用。 */
    fun ringPalette(artwork: Bitmap): RearMusicAccent.Palette? =
        fromMainColor(artwork) { color, gray, tone -> MiPaletteAccent.palette(color, gray, tone) }

    /** [artwork] 的 Farside 音乐卡片配色（连同电量环），和自带卡片同一套颜色。取不了色返回 null。后台线程调用。 */
    fun cardColors(artwork: Bitmap): BackdropColors? =
        fromMainColor(artwork) { color, gray, tone -> BackdropColors.miPalette(color, gray, tone) }

    /** 取 [artwork] 的主色交给 [build] 组成配色；黑白封面（gray 为 true）传封面平均色。取不了色返回 null。 */
    private fun <T : Any> fromMainColor(
        artwork: Bitmap,
        build: (color: Int, gray: Boolean, tone: (color: Int, scheme: Int, tone: Int) -> Int) -> T,
    ): T? {
        val api = resolve() ?: return null
        if (!ensureInit(api)) return null
        val pixels = pixelsOf(artwork) ?: return null
        return synchronized(LOCK) {
            // 宿主调用也在锁里时一次就准；锁的 Hook 没装上时多取几次、两次一致才用。
            val samples = ArrayList<Int>(MiPaletteAccent.MAX_SAMPLES)
            var main: Int? = null
            while (main == null && samples.size < MiPaletteAccent.MAX_SAMPLES) {
                samples += api.mainColor.invoke(null, pixels.data, pixels.width, pixels.height) as Int
                main = if (hostSerialized) samples.first() else MiPaletteAccent.agreed(samples)
            }
            main?.let {
                val gray = MiPaletteAccent.isFallback(it, api.defaultColor)
                val color = if (gray) MiPaletteAccent.averageColor(pixels.data) else it
                build(color, gray) { source, scheme, tone ->
                    api.paletteColor.invoke(null, source, scheme, tone) as Int
                }
            }
        }
    }

    private class Pixels(val data: IntArray, val width: Int, val height: Int)

    /** 封面转成软件位图、带过滤缩到宿主取色用的大小，取出像素。 */
    private fun pixelsOf(artwork: Bitmap): Pixels? {
        if (artwork.isRecycled || artwork.width <= 0 || artwork.height <= 0) return null
        val source = if (artwork.config == Bitmap.Config.HARDWARE) {
            artwork.copy(Bitmap.Config.ARGB_8888, false) ?: return null
        } else {
            artwork
        }
        val (width, height) = MiPaletteAccent.scaledSize(source.width, source.height)
        val scaled = if (width == source.width && height == source.height) {
            source
        } else {
            Bitmap.createScaledBitmap(source, width, height, true)
        }
        return try {
            val data = IntArray(width * height)
            scaled.getPixels(data, 0, width, 0, 0, width, height)
            Pixels(data, width, height)
        } finally {
            if (scaled !== source && scaled !== artwork) scaled.recycle()
            if (source !== artwork) source.recycle()
        }
    }

    private fun resolve(): Api? {
        api?.let { return it }
        if (failed) return null
        val classLoader = loader ?: return null
        val resolved = runCatching {
            val palette = Class.forName(PALETTE_CLASS, true, classLoader)
            val int = Int::class.javaPrimitiveType
            val binder = runCatching { Class.forName(BINDER_CLASS, false, classLoader) }.getOrNull()
            val lock = binder?.let { type ->
                runCatching { type.getDeclaredField("sInitLock").apply { isAccessible = true }.get(null) }.getOrNull()
            }
            val flag = binder?.let { type ->
                runCatching {
                    type.getDeclaredField("sGlobalInitialized").apply { isAccessible = true }.get(null) as? AtomicBoolean
                }.getOrNull()
            }
            Api(
                mainColor = palette.getMethod("getMainColorHCT", IntArray::class.java, int, int),
                paletteColor = palette.getMethod("getPaletteColor", int, int, int),
                defaultColor = palette.getField("DEFAULT_MAIN_COLORS").getInt(null),
                init = palette.getMethod("init"),
                setMode = palette.getMethod("nSetMode", int),
                // 宿主版本没有这两个字段时用自己的锁和标记（只会少了和宿主的协调，不会重复初始化自己）。
                initLock = lock ?: Any(),
                initialized = flag ?: AtomicBoolean(false),
            )
        }.getOrNull()
        if (resolved == null) failed = true else api = resolved
        return resolved
    }

    /** 和宿主 `MiPaletteBinder.ensureGlobalInit` 一样初始化一次。 */
    private fun ensureInit(api: Api): Boolean {
        if (api.initialized.get()) return true
        synchronized(api.initLock) {
            if (api.initialized.get()) return true
            return runCatching {
                api.init.invoke(null)
                api.setMode.invoke(null, MODE_PRECISE)
                api.initialized.set(true)
            }.isSuccess
        }
    }
}

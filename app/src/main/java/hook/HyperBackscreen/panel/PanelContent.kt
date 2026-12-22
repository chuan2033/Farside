package hook.HyperBackscreen.panel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Typeface
import android.hardware.display.DisplayManager
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import hook.HyperBackscreen.BuildConfig
import hook.HyperBackscreen.common.Constants

/** 面板顶部一行：左边「应用 / 设置」两个标签，最右边是模块标识，中间是靠右显示的提示文字。 */
internal class PanelHeader(context: Context, private val palette: PanelPalette, strings: PanelStrings, safeLeft: Int) {
    val status = TextView(context).apply {
        textSize = PANEL_VALUE_TEXT_SP
        setTextColor(palette.error)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
        visibility = View.INVISIBLE
    }
    val appsTab = tabLabel(context, strings.tabApps)
    val settingsTab = tabLabel(context, strings.tabSettings)
    val view = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(safeLeft + context.dpPx(12), context.dpPx(8), context.dpPx(12), 0)
        addView(appsTab)
        addView(settingsTab, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { marginStart = context.dpPx(16) })
        addView(status, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = context.dpPx(12)
            marginEnd = context.dpPx(12)
        })
        addView(brandLabel(context))
    }

    fun select(apps: Boolean) {
        styleTab(appsTab, apps)
        styleTab(settingsTab, !apps)
    }

    private fun tabLabel(context: Context, label: String) = TextView(context).apply {
        text = label
        textSize = PANEL_HEADER_TEXT_SP
        maxLines = 1
        isClickable = true
        isFocusable = true
        val vertical = context.dpPx(4)
        setPadding(0, vertical, 0, vertical)
        accessibilityDelegate = tabDelegate()
    }

    private fun styleTab(tab: TextView, selected: Boolean) {
        tab.isSelected = selected
        tab.setTextColor(if (selected) palette.title else palette.summary)
        tab.setTypeface(Typeface.DEFAULT, if (selected) Typeface.BOLD else Typeface.NORMAL)
    }

    /** 模块标识：模块图标 + 名称。 */
    private fun brandLabel(context: Context) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val icon = runCatching { context.packageManager.getApplicationIcon(Constants.MODULE_PACKAGE) }.getOrNull()
        if (icon != null) {
            val iconSize = context.dpPx(20)
            addView(ImageView(context).apply {
                setImageDrawable(icon)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(iconSize, iconSize).apply { marginEnd = context.dpPx(6) })
        }
        addView(TextView(context).apply {
            text = MODULE_TITLE
            textSize = PANEL_HEADER_TEXT_SP
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(palette.title)
            maxLines = 1
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private companion object {
        const val MODULE_TITLE = "Farside"
    }
}

/**
 * 设置页内容：系统开关与模块设置各自成组，卡片按两列排列；失败原因显示在标签行的 [status]。
 *
 * 背屏离眼睛远，整张卡片都是点击区；每行高度至少 [ROW_HEIGHT_DP]，标题和取值完整显示，
 * 超出一屏的卡片上下滑动查看。[session] 为 null 时用于离屏预览：卡片不响应点击，
 * 超出预览图高度的行直接裁掉。
 */
internal class PanelSettingsPage(
    private val context: Context,
    private val palette: PanelPalette,
    strings: PanelStrings,
    safeLeft: Int,
    session: PanelSession?,
    status: TextView,
) {
    private val tiles = PanelTileFactory(context, palette, strings, session, status)
    private val gap = context.dpPx(8)

    val view = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(safeLeft + context.dpPx(12), context.dpPx(10), context.dpPx(12), context.dpPx(12))
    }

    init {
        val (system, module) = PanelTileSpecs.all(strings).partition { it is NetworkTileSpec }
        addSection(strings.systemSettingsTitle, system)
        // 动作卡片排在模块设置的最前面。
        addSection(strings.moduleSettingsTitle, module.sortedBy { it !is ActionTileSpec })
    }

    private fun addSection(title: String, specs: List<PanelTileSpec>) {
        if (specs.isEmpty()) return
        view.addView(TextView(context).apply {
            text = title
            textSize = PANEL_TITLE_TEXT_SP
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(palette.summary)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dpPx(10)
            bottomMargin = context.dpPx(6)
        })
        specs.map(tiles::create).chunked(COLUMNS).forEachIndexed { index, rowTiles ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                // 系统字号调大时行高跟着文字长高。
                minimumHeight = context.dpPx(ROW_HEIGHT_DP)
            }
            for (i in 0 until COLUMNS) {
                row.addView(rowTiles.getOrNull(i) ?: Space(context),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                        if (i > 0) marginStart = gap
                    })
            }
            view.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (index > 0) topMargin = gap })
        }
    }

    private companion object {
        const val COLUMNS = 2
        const val ROW_HEIGHT_DP = 60
    }
}

/**
 * 打开后的面板内容：顶部是 [PanelHeader]，下面是应用区与设置页，默认显示应用区。
 * 设置页可上下滑动，与预览图用同一套绘制。
 */
internal class PanelTabs(session: PanelSession, palette: PanelPalette, strings: PanelStrings, safeLeft: Int) {
    private val context = session.activity
    private val header = PanelHeader(context, palette, strings, safeLeft)
    private val apps = PanelAppsPage(session, palette, strings, safeLeft, header.status)
    private val settings = ScrollView(context).apply {
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        addView(PanelSettingsPage(context, palette, strings, safeLeft, session, header.status).view,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    val status: TextView get() = header.status

    val view: View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        addView(header.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(FrameLayout(context).apply {
            addView(apps.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(settings, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    init {
        header.appsTab.setOnClickListener { select(apps = true) }
        header.settingsTab.setOnClickListener { select(apps = false) }
        select(apps = true)
        apps.load()
    }

    private fun select(apps: Boolean) {
        this.apps.view.visibility = if (apps) View.VISIBLE else View.GONE
        settings.visibility = if (apps) View.GONE else View.VISIBLE
        header.select(apps)
    }
}

/** 宿主「我的应用卡」列表里的面板缩略图。 */
internal object PanelPreview {
    /** 改了预览图排版时加一，已导出的旧预览图会重画。 */
    private const val LAYOUT_REVISION = 4

    /**
     * 按真实面板的样子画设置页：语言跟随系统、颜色按 [dark]、各卡片显示当前真实取值。
     * 在背屏的显示密度下排版，字号与真实面板一致。画不出来返回 null。
     */
    @JvmStatic
    fun render(context: Context, dark: Boolean, width: Int, height: Int): Bitmap? = try {
        val rear = context.getSystemService(DisplayManager::class.java)
            ?.getDisplay(Constants.SYSTEM_SECONDARY_DISPLAY_ID)
            ?.let { context.createDisplayContext(it) } ?: context
        val palette = PanelPalette.of(dark)
        val strings = PanelStrings(rear, allowModuleResources = true)
        val safeLeft = PanelLayoutMath.KNOWN_SAFE_LEFT_PX
        val header = PanelHeader(rear, palette, strings, safeLeft).apply { select(apps = false) }
        val frame = LinearLayout(rear).apply {
            orientation = LinearLayout.VERTICAL
            background = panelBackground(rear, palette)
            addView(header.view)
            addView(PanelSettingsPage(rear, palette, strings, safeLeft, session = null, header.status).view)
        }
        frame.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        frame.layout(0, 0, width, height)
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { frame.draw(Canvas(it)) }
    } catch (t: Throwable) {
        Log.w(Constants.LOG_TAG, "Panel preview render failed", t)
        null
    }

    /**
     * 预览图的内容签名：语言 + 每张卡片的标题与当前取值 + 模块版本。
     * 签名不变说明预览图画出来也一样，应用卡导出时据此跳过重画（那条路径挂在宿主高频调用上）。
     */
    @JvmStatic
    fun signature(context: Context): String = try {
        val strings = PanelStrings(context, allowModuleResources = true)
        buildString {
            append(BuildConfig.VERSION_CODE).append('|')
            append(LAYOUT_REVISION).append('|')
            append(context.resources.configuration.locales.toLanguageTags()).append('|')
            for (spec in PanelTileSpecs.all(strings)) {
                append(spec.title).append('=')
                when (spec) {
                    is ToggleTileSpec -> append(spec.read())
                    is CycleTileSpec -> append(spec.read())
                    // 预览图里动作卡片只画默认文字，不查实时状态。
                    is ActionTileSpec -> append(spec.defaultText)
                    is NetworkTileSpec -> append(strings.networkChecking)
                }
                append(';')
            }
        }
    } catch (t: Throwable) {
        // 读不出来就当作每次都变，总是重画。
        "error:" + System.nanoTime()
    }
}

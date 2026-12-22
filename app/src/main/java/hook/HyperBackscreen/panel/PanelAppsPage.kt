package hook.HyperBackscreen.panel

import android.app.Activity
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import hook.HyperBackscreen.bridge.PrefsBridge
import hook.HyperBackscreen.common.Constants
import hook.HyperBackscreen.common.RearDesktopAppList

/** 面板的应用区：点按在背屏打开应用，长按置顶或取消置顶。 */
internal class PanelAppsPage(
    private val session: PanelSession,
    private val palette: PanelPalette,
    private val strings: PanelStrings,
    safeLeft: Int,
    private val status: TextView,
) {
    private val activity: Activity = session.activity
    private val iconPx = activity.dpPx(PanelApps.ICON_DP)
    private val columns = PanelLayoutMath.appColumns(
        availableWidth = activity.resources.displayMetrics.widthPixels - safeLeft - activity.dp(24),
        minimumCellWidth = activity.dp(CELL_MIN_DP),
    )
    private val grid = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(safeLeft + activity.dpPx(12), activity.dpPx(6), activity.dpPx(12), activity.dpPx(12))
    }

    // 应用列表与主屏最近使用分别异步返回，哪个先到都先排一次，另一个到了再重排。
    private var apps: List<PanelApp>? = null
    private var mainRecents: List<Pair<Int, String>> = emptyList()

    val view: View = ScrollView(activity).apply {
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        addView(grid, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    /** 在后台查询，加载完成后在主线程填进当前面板。 */
    fun load() {
        PanelApps.request(activity, iconPx) { loaded ->
            if (!session.isActive) return@request
            apps = loaded
            refill()
            Log.d(Constants.LOG_TAG, "Panel apps shown: ${loaded.size}")
        }
        RearDesktopPanel.queryRecents(activity) { recents ->
            if (!session.isActive || recents == mainRecents) return@queryRecents
            mainRecents = recents
            refill()
        }
    }

    /** [favorites] 为 null 时读已保存的置顶列表；刚改完置顶时传入新值，不等远程偏好更新。 */
    private fun refill(favorites: String? = null) {
        val apps = apps ?: return
        grid.removeAllViews()
        if (apps.isEmpty()) {
            showEmpty()
            return
        }
        val byKey = apps.associateBy { it.key }
        val sections = PanelAppSections.arrange(
            apps = apps.map { it.key },
            favorites = RearDesktopAppList.parse(
                favorites ?: PrefsBridge.readRearDesktopFavoritesForRemote(), RearDesktopAppList.MAX_FAVORITES),
            mainRecents = mainRecents,
            recents = RearDesktopAppList.parse(
                PrefsBridge.readRearDesktopRecentsForRemote(), RearDesktopAppList.MAX_RECENTS),
        )
        val favoriteCount = sections.favorites.size
        fun cell(key: String, taskId: Int? = null, pinned: Boolean = false) =
            appCell(byKey.getValue(key), taskId, pinned, favoriteCount)

        addSection(strings.appsFavorites, sections.favorites.map { cell(it, pinned = true) })
        addSection(strings.appsMainRecents, sections.mainRecents.map { (taskId, key) -> cell(key, taskId) })
        addSection(strings.appsRecents, sections.recents.map { cell(it) })
        addSection(strings.appsAll, sections.remaining.map { cell(it) })
    }

    private fun showEmpty() {
        grid.addView(TextView(activity).apply {
            text = strings.appsEmpty
            textSize = PANEL_VALUE_TEXT_SP
            setTextColor(palette.summary)
            gravity = Gravity.CENTER
            setPadding(0, activity.dpPx(24), 0, 0)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun addSection(title: String, cells: List<View>) {
        if (cells.isEmpty()) return
        grid.addView(TextView(activity).apply {
            text = title
            textSize = PANEL_TITLE_TEXT_SP
            setTextColor(palette.summary)
            setPadding(0, activity.dpPx(10), 0, activity.dpPx(4))
        })
        cells.chunked(columns).forEachIndexed { index, rowCells ->
            val row = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            for (i in 0 until columns) {
                row.addView(rowCells.getOrNull(i) ?: Space(activity),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            grid.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (index > 0) topMargin = activity.dpPx(4) })
        }
    }

    /** [mainTaskId] 是主屏最近使用里的任务编号，点按时把这个任务移到背屏；为 null 时在背屏打开应用。 */
    private fun appCell(app: PanelApp, mainTaskId: Int?, pinned: Boolean, favoriteCount: Int): View {
        val cell = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            val padding = activity.dpPx(4)
            setPadding(padding, padding, padding, padding)
            contentDescription = listOfNotNull(
                app.label,
                strings.appsMainRecentHint.takeIf { mainTaskId != null },
                if (pinned) strings.appsUnpinHint else strings.appsPinHint,
            ).joinToString(", ")
            accessibilityDelegate = buttonDelegate()
            addView(ImageView(activity).apply {
                if (app.icon != null) setImageBitmap(app.icon)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(iconPx, iconPx))
            addView(TextView(activity).apply {
                text = app.label
                textSize = LABEL_TEXT_SP
                setTextColor(palette.onTile)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER_HORIZONTAL
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                setPadding(0, activity.dpPx(3), 0, 0)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        cell.addPressFeedback()
        cell.setOnClickListener {
            if (RearDesktopPanel.isLaunchInFlight()) return@setOnClickListener
            cell.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            open(app, mainTaskId)
        }
        cell.setOnLongClickListener {
            if (RearDesktopPanel.isLaunchInFlight()) return@setOnLongClickListener true
            cell.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            toggleFavorite(app, limitReached = !pinned && favoriteCount >= RearDesktopAppList.MAX_FAVORITES)
            true
        }
        return cell
    }

    private fun open(app: PanelApp, mainTaskId: Int?) {
        grid.alpha = 0.6f
        val done: (String?) -> Unit = { message ->
            grid.alpha = 1f
            if (message != null) showPanelStatus(status, message)
        }
        if (mainTaskId != null) {
            RearDesktopPanel.moveTask(activity, mainTaskId, app.component, done)
        } else {
            RearDesktopPanel.launch(activity, app.component, done)
        }
    }

    private fun toggleFavorite(app: PanelApp, limitReached: Boolean) {
        RearDesktopAppsClient.toggleFavorite(activity, app.component) { updated ->
            if (!session.isActive) return@toggleFavorite
            if (updated == null) {
                showPanelStatus(status, if (limitReached) strings.appsPinLimit else strings.saveFailed)
                return@toggleFavorite
            }
            val nowPinned = app.key in RearDesktopAppList.parse(updated, RearDesktopAppList.MAX_FAVORITES)
            showPanelStatus(status, if (nowPinned) strings.appsPinned else strings.appsUnpinned)
            refill(updated)
        }
    }

    private companion object {
        const val CELL_MIN_DP = 64
        const val LABEL_TEXT_SP = 11f
    }
}

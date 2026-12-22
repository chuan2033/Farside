package hook.HyperBackscreen.bridge

import kotlinx.serialization.json.JsonPrimitive

/** 反馈诊断里的偏好同步快照：覆盖 [PrefRegistry] 里会同步到远程的全部键。 */
object PreferenceSyncReport {
    @JvmStatic
    fun build(local: Map<String, *>, remote: Map<String, *>?): String = buildString {
        val specs = PrefRegistry.SPECS.filter { it.sync != PrefRegistry.Sync.LOCAL }
        appendLine("snapshot_note=Read-only sequential snapshot; remote values are not host-consumption acknowledgements.")
        appendLine("remote_available=${remote != null}")
        appendLine("pending_ui_count=${specs.count { local.containsKey(PrefsBridge.PENDING_UI_PREFIX + it.key) }}")
        appendLine("pending_panel_count=${specs.count { local.containsKey(PrefsBridge.PENDING_PANEL_PREFIX + it.key) }}")
        for (spec in specs) {
            val key = spec.key
            val default = spec.defaultValue
            val uiKey = PrefsBridge.PENDING_UI_PREFIX + key
            val panelKey = PrefsBridge.PENDING_PANEL_PREFIX + key
            fun format(value: Any?): String = format(value, spec.privateValue)
            appendLine()
            appendLine("[$key]")
            appendLine("default=${format(default)}")
            appendLine("local=${if (local.containsKey(key)) format(local[key]) else "<unset>"}")
            appendLine("remote=${when {
                remote == null -> "<unavailable>"
                remote.containsKey(key) -> format(remote[key])
                else -> "<unset; default=${format(default)}>"
            }}")
            appendLine("pending_ui=${if (local.containsKey(uiKey)) format(local[uiKey]) else "<none>"}")
            appendLine("pending_panel=${if (local.containsKey(panelKey)) format(local[panelKey]) else "<none>"}")
            val source = when {
                local.containsKey(uiKey) -> "pending_ui"
                remote != null -> "remote"
                local.containsKey(key) -> "local_cache"
                else -> "default"
            }
            val effective = when (source) {
                "pending_ui" -> local[uiKey]
                "remote" -> remote?.get(key) ?: default
                "local_cache" -> local[key]
                else -> default
            }
            appendLine("ui_source=$source")
            appendLine("ui_value=${format(effective)}")
            appendLine("ui_matches_remote=${if (remote == null) "unknown" else (effective == (remote[key] ?: default)).toString()}")
        }
    }

    private fun format(value: Any?, private: Boolean): String = when (value) {
        is Boolean -> value.toString()
        is String -> if (private) "<${value.length} chars>" else JsonPrimitive(value).toString()
        else -> "<invalid:${value?.javaClass?.simpleName ?: "null"}>"
    }
}

#!/system/bin/sh
# ============================================================================
# 恢复预置应用卡：把用户在「我的应用卡」里删掉的模块预置卡重新加回背屏。
#
# service.sh 把「已经在宿主里出现过、之后从索引里消失」的卡记进
# appcard_removed_ids，开机与守护窗口都不再补回。这里清掉这份记录，
# 同时从 appcard_delivered_ids 里去掉这些卡，再跑一次同步把它们追加回索引。
#
# 状态文件和 service.sh 共用同一把服务锁；开机同步还在进行时不动任何文件。
# 输出末尾一行 RESULT=ok|nothing|fail。
# ============================================================================

MODDIR=${0%/*}
[ -f "$MODDIR/module.prop" ] || MODDIR=/data/adb/modules/mibackscreen_18_personalization

. "$MODDIR/lib.sh"
ns_reexec "$@"

STATE_ROOT=$FARSIDE_STATE_ROOT
LOCK_DIR="$STATE_ROOT/lock"
REMOVED_IDS="$STATE_ROOT/appcard_removed_ids"
DELIVERED_IDS="$STATE_ROOT/appcard_delivered_ids"
HOLD_LOCK=0

release_lock() {
    [ "$HOLD_LOCK" = "1" ] && rm -rf "$LOCK_DIR"
    HOLD_LOCK=0
}
trap release_lock EXIT
trap 'exit 129' HUP
trap 'exit 130' INT
trap 'exit 143' TERM

# 与 service.sh 的 acquire_service_lock 规则相同：持有者已死就回收
acquire_lock() {
    mkdir -p "$STATE_ROOT" || return 1
    if ! mkdir "$LOCK_DIR" 2>/dev/null; then
        lock_owner="$(cat "$LOCK_DIR/pid" 2>/dev/null)"
        case "$lock_owner" in ''|*[!0-9]*) return 1 ;; esac
        kill -0 "$lock_owner" 2>/dev/null && return 1
        rm -rf "$LOCK_DIR"
        mkdir "$LOCK_DIR" 2>/dev/null || return 1
    fi
    HOLD_LOCK=1
    printf '%s\n' "$$" > "$LOCK_DIR/pid" 2>/dev/null
    return 0
}

echo "恢复预置应用卡"
echo

if [ ! -s "$REMOVED_IDS" ]; then
    echo "没有被删掉的预置卡。"
    echo "RESULT=nothing"
    exit 0
fi

if ! acquire_lock; then
    echo "开机同步还在进行（开机后约 5 分钟内会持续复查卡片），这次没有改动。"
    echo "过几分钟再点一次即可。"
    echo "RESULT=fail"
    exit 1
fi

restore_list="$(grep -v '^[[:space:]]*$' "$REMOVED_IDS" 2>/dev/null)"
if [ -f "$DELIVERED_IDS" ]; then
    printf '%s\n' "$restore_list" > "$STATE_ROOT/restore.ids.$$"
    # grep 没有剩下的行时返回 1，属于正常结果；2 才是出错
    grep -Fxv -f "$STATE_ROOT/restore.ids.$$" "$DELIVERED_IDS" > "$DELIVERED_IDS.tmp.$$" 2>/dev/null
    filter_rc=$?
    if [ "$filter_rc" -gt 1 ]; then
        rm -f "$STATE_ROOT/restore.ids.$$" "$DELIVERED_IDS.tmp.$$"
        echo "更新卡片记录失败，这次没有改动。"
        echo "RESULT=fail"
        exit 1
    fi
    rm -f "$STATE_ROOT/restore.ids.$$"
    if ! mv -f "$DELIVERED_IDS.tmp.$$" "$DELIVERED_IDS"; then
        rm -f "$DELIVERED_IDS.tmp.$$"
        echo "更新卡片记录失败，这次没有改动。"
        echo "RESULT=fail"
        exit 1
    fi
    chmod 0600 "$DELIVERED_IDS" 2>/dev/null
fi
rm -f "$REMOVED_IDS"
release_lock

FARSIDE_NO_GUARD=1 sh "$MODDIR/service.sh" >/dev/null 2>&1
sync_rc=$?
klog "restore-appcards: $(printf '%s' "$restore_list" | tr '\n' ' ') sync_rc=$sync_rc"

APPINFO=$FARSIDE_APPINFO
restored=""
missing=""
for id in $restore_list; do
    if grep -q "$id" "$APPINFO" 2>/dev/null; then
        restored="$restored $(card_name "$id")"
    else
        missing="$missing $(card_name "$id")"
    fi
done

[ -n "$restored" ] && echo "已加回：$restored"
if [ -n "$missing" ]; then
    echo "没加回：$missing"
    echo "背屏中心正在写卡片索引时会这样，稍后重启手机，开机同步会补上。"
    if [ -n "$restored" ]; then
        echo "RESULT=partial"
    else
        echo "RESULT=fail"
    fi
    exit 1
fi
echo "RESULT=ok"
exit 0

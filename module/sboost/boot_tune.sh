#!/system/bin/sh
# SBoost AI - one-time boot tunings (run in background after boot completes)
# Everything is guarded and best-effort: if a step fails we log it and
# leave the stock setting in place. Nothing here can bootloop the phone.

MODDIR="${0%/*}"
if [ -f "$MODDIR/common.sh" ]; then
    . "$MODDIR/common.sh"
elif [ -f "$MODDIR/sboost/common.sh" ]; then
    . "$MODDIR/sboost/common.sh"
fi

sb_total_ram_kb() {
    grep -m1 '^MemTotal:' /proc/meminfo 2>/dev/null | tr -dc '0-9'
}

# ------------------------------------------------------------------ ZRAM
# Goal: ~4GB zram with lz4 on a 4GB RAM phone. Only resize when it is
# safe: zram nearly empty (fresh boot) and current size below target.
sb_tune_zram() {
    _dev=""
    for _d in /dev/block/zram0 /dev/zram0; do
        [ -b "$_d" ] && _dev="$_d" && break
    done
    [ -n "$_dev" ] || { sb_log "zram: no zram device, skipping"; return 0; }
    _sys="/sys/block/zram0"
    [ -d "$_sys" ] || { sb_log "zram: $_sys missing, skipping"; return 0; }

    _ram_kb=$(sb_total_ram_kb)
    case "$_ram_kb" in ''|*[!0-9]*) _ram_kb=4000000 ;; esac
    # target = min(total RAM, 4GB), rounded down to whole MB
    _target=$(( _ram_kb * 1024 ))
    _cap=4294967296
    [ "$_target" -gt "$_cap" ] && _target="$_cap"

    _cur=$(cat "$_sys/disksize" 2>/dev/null)
    case "$_cur" in ''|*[!0-9]*) _cur=0 ;; esac
    sb_log "zram: current disksize=$_cur target=$_target"

    # already big enough (>= 90% of target): just make sure it is on
    if [ "$_cur" -ge $(( _target * 90 / 100 )) ]; then
        sb_log "zram: size already OK, leaving as-is"
        return 0
    fi

    # how much is actually stored right now? mm_stat first field = orig size
    _used=$(cut -d' ' -f1 "$_sys/mm_stat" 2>/dev/null)
    case "$_used" in ''|*[!0-9]*) _used=0 ;; esac
    if [ "$_used" -gt 536870912 ]; then
        sb_log "zram: $_used bytes in use, too much to resize safely - skipping"
        return 0
    fi

    # choose algorithm: lz4 if the kernel offers it, else keep current
    _algos=$(cat "$_sys/comp_algorithm" 2>/dev/null)
    _algo=""
    case " $_algos " in *" lz4 "*) _algo="lz4" ;; esac

    sb_log "zram: resizing (algo=${_algo:-keep})"
    swapoff "$_dev" 2>/dev/null
    if grep -q "zram" /proc/swaps 2>/dev/null; then
        sb_log "zram: swapoff failed, leaving stock zram untouched"
        return 0
    fi
    echo 1 > "$_sys/reset" 2>/dev/null
    if [ -n "$_algo" ]; then
        echo "$_algo" > "$_sys/comp_algorithm" 2>/dev/null
    fi
    if ! echo "$_target" > "$_sys/disksize" 2>/dev/null; then
        sb_log "zram: disksize write failed, restoring stock size $_cur"
        echo "$_cur" > "$_sys/disksize" 2>/dev/null
        mkswap "$_dev" >/dev/null 2>&1
        swapon -p 32758 "$_dev" 2>/dev/null || swapon "$_dev" 2>/dev/null
        return 0
    fi
    if ! mkswap "$_dev" >/dev/null 2>&1; then
        sb_log "zram: mkswap failed"
        return 0
    fi
    if swapon -p 32758 "$_dev" 2>/dev/null || swapon "$_dev" 2>/dev/null; then
        sb_log "zram: resized OK -> $(cat "$_sys/disksize" 2>/dev/null) bytes, algo=$(cat "$_sys/comp_algorithm" 2>/dev/null)"
    else
        sb_log "zram: swapon failed after resize"
    fi
}

# -------------------------------------------------------------------- VM
sb_tune_vm() {
    # zram-friendly, conservative values
    sb_write_node /proc/sys/vm/swappiness "100" >/dev/null \
        && sb_log "vm.swappiness=100"
    sb_write_node /proc/sys/vm/vfs_cache_pressure "100" >/dev/null
    # page-cluster 0 = no swap readahead clustering, right for zram
    sb_write_node /proc/sys/vm/page-cluster "0" >/dev/null \
        && sb_log "vm.page-cluster=0"
}

# ------------------------------------------------------------------ LMKD
# Conservative: make lmkd a bit more patient before killing apps, so a
# heavy foreground app (AntiGem render) is not killed mid-work.
# Note: lmkd reads ro.lmk.* at start; post-fs-data.sh also sets these
# early. If the vendor lmkd ignores them, nothing breaks.
sb_tune_lmkd() {
    command -v resetprop >/dev/null 2>&1 || { sb_log "lmkd: resetprop not found"; return 0; }
    resetprop ro.lmk.psi_complete_stall_ms 1000 2>/dev/null
    resetprop ro.lmk.psi_partial_stall_ms 200 2>/dev/null
    resetprop ro.lmk.swap_free_low_percentage 5 2>/dev/null
    resetprop ro.lmk.thrashing_limit 40 2>/dev/null
    sb_log "lmkd: conservative ro.lmk.* props set"
}

# ------------------------------------------------------------- I/O sched
sb_tune_io() {
    for _b in /sys/block/mmcblk0 /sys/block/mmcblk1 /sys/block/sda /sys/block/sdb; do
        [ -f "$_b/queue/scheduler" ] || continue
        _avail=$(cat "$_b/queue/scheduler" 2>/dev/null | tr -d '[]')
        for _want in mq-deadline none; do
            case " $_avail " in
                *" $_want "*)
                    if sb_write_node "$_b/queue/scheduler" "$_want" >/dev/null; then
                        sb_log "io: $_b scheduler=$_want"
                    fi
                    break ;;
            esac
        done
    done
}

sb_log "boot_tune: start"
sb_tune_vm
sb_tune_lmkd
sb_tune_io
sb_tune_zram
sb_log "boot_tune: done"

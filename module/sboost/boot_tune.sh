#!/system/bin/sh
# SBoost AI - one-time boot tunings (background, ~60s after boot)
# v0.1.2 SAFE DEFAULTS after the v0.1.1 post-boot freeze:
#  - ZRAM resize is OPT-IN (zram_resize=1) and OFF by default. swapoff
#    during/just after boot forces every compressed page back into RAM
#    on a 4GB phone - the prime freeze suspect. Stock zram stays.
#  - vm.swappiness=60 (stock-like), 80 only in Always Performance.
#  - No LMKD prop overrides, no I/O scheduler changes (stock wins).
#  - Safe mode skips everything here.

MODDIR="${0%/*}"
if [ -f "$MODDIR/common.sh" ]; then
    . "$MODDIR/common.sh"
elif [ -f "$MODDIR/sboost/common.sh" ]; then
    . "$MODDIR/sboost/common.sh"
fi

sb_total_ram_kb() {
    grep -m1 '^MemTotal:' /proc/meminfo 2>/dev/null | tr -dc '0-9'
}

sb_tune_vm() {
    _swap=60
    [ "$CFG_MASTER_MODE" = "always_performance" ] && _swap=80
    sb_write_node /proc/sys/vm/swappiness "$_swap" >/dev/null \
        && sb_log "vm.swappiness=$_swap"
    sb_write_node /proc/sys/vm/page-cluster "0" >/dev/null \
        && sb_log "vm.page-cluster=0"
}

# OPT-IN ONLY. Extra guards vs v0.1.x: swap in use must be tiny
# (<=64MB), swapoff runs under a 20s timeout, every failure path
# restores a working swap, target capped at 75% of RAM / 3GB.
sb_tune_zram() {
    if [ "$CFG_ZRAM_RESIZE" != "1" ]; then
        sb_log "zram: resize off by default (opt-in zram_resize=1), stock zram untouched"
        return 0
    fi
    _dev=""
    for _d in /dev/block/zram0 /dev/zram0; do
        [ -b "$_d" ] && _dev="$_d" && break
    done
    [ -n "$_dev" ] || { sb_log "zram: no zram device, skipping"; return 0; }
    _sys="/sys/block/zram0"
    [ -d "$_sys" ] || { sb_log "zram: $_sys missing, skipping"; return 0; }

    _ram_kb=$(sb_total_ram_kb)
    case "$_ram_kb" in ''|*[!0-9]*) _ram_kb=4000000 ;; esac
    _target=$(( _ram_kb * 1024 * 75 / 100 ))
    _cap=3221225472
    [ "$_target" -gt "$_cap" ] && _target="$_cap"

    _cur=$(cat "$_sys/disksize" 2>/dev/null)
    case "$_cur" in ''|*[!0-9]*) _cur=0 ;; esac
    sb_log "zram: current disksize=$_cur target=$_target (opt-in resize)"
    if [ "$_cur" -ge $(( _target * 90 / 100 )) ]; then
        sb_log "zram: size already OK, leaving as-is"
        return 0
    fi

    _used=$(cut -d' ' -f1 "$_sys/mm_stat" 2>/dev/null)
    case "$_used" in ''|*[!0-9]*) _used=0 ;; esac
    if [ "$_used" -gt 67108864 ]; then
        sb_log "zram: $_used bytes in use (>64MB), too much to resize safely - skipping"
        return 0
    fi

    _algos=$(cat "$_sys/comp_algorithm" 2>/dev/null)
    _algo=""
    case " $_algos " in *" lz4 "*) _algo="lz4" ;; esac

    sb_log "zram: resizing (algo=${_algo:-keep})"
    if command -v timeout >/dev/null 2>&1; then
        timeout 20 swapoff "$_dev" 2>/dev/null
    else
        swapoff "$_dev" 2>/dev/null
    fi
    if grep -q "zram" /proc/swaps 2>/dev/null; then
        sb_log "zram: swapoff failed/timed out, leaving stock zram untouched"
        return 0
    fi
    echo 1 > "$_sys/reset" 2>/dev/null
    [ -n "$_algo" ] && echo "$_algo" > "$_sys/comp_algorithm" 2>/dev/null
    if ! echo "$_target" > "$_sys/disksize" 2>/dev/null; then
        sb_log "zram: disksize write failed, restoring stock size $_cur"
        echo "$_cur" > "$_sys/disksize" 2>/dev/null
    fi
    if ! mkswap "$_dev" >/dev/null 2>&1; then
        sb_log "zram: mkswap failed, retrying at stock size"
        echo 1 > "$_sys/reset" 2>/dev/null
        echo "$_cur" > "$_sys/disksize" 2>/dev/null
        mkswap "$_dev" >/dev/null 2>&1
    fi
    if swapon -p 32758 "$_dev" 2>/dev/null || swapon "$_dev" 2>/dev/null; then
        sb_log "zram: swap on, disksize=$(cat "$_sys/disksize" 2>/dev/null) algo=$(cat "$_sys/comp_algorithm" 2>/dev/null)"
    else
        sb_log "zram: swapon failed - phone continues without zram swap until reboot"
    fi
}

sb_log "boot_tune: start"
sb_load_config
if sb_safe_mode_active; then
    sb_log "boot_tune: SAFE MODE - skipping all tunings"
    exit 0
fi
sb_tune_vm
sb_tune_zram
sb_log "boot_tune: done"

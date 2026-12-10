#!/system/bin/sh
# SBoost AI - one-time boot tunings (background, ~60s after boot)
# v0.1.2 SAFE DEFAULTS after the v0.1.1 post-boot freeze (kept in v0.1.4):
#  - ZRAM resize only when a size is selected in the app (default stock).
#    swapoff during/just after boot forces every compressed page back
#    into RAM on a 4GB phone - the prime freeze suspect.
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

# ZRAM size selector (v0.1.4): zram_size_gb=2|3|4|6 chosen in the app,
# 0 = stock untouched. Legacy zram_resize=1 (no size) = 75% RAM cap 3GB.
# Applies here, ~60s after boot, ONLY when swap in use is tiny (<=64MB),
# swapoff under a 20s timeout, every failure restores working swap.
# Target math in MB via awk - never 32-bit shell arithmetic (v0.1.1
# freeze: negative target from overflow). Any invalid target aborts.
sb_tune_zram() {
    _target_mb=0
    case "$CFG_ZRAM_SIZE_GB" in
        2|3|4|6) _target_mb=$(( CFG_ZRAM_SIZE_GB * 1024 )) ;;
        *)
            if [ "$CFG_ZRAM_RESIZE" = "1" ]; then
                _ram_kb=$(sb_total_ram_kb)
                case "$_ram_kb" in ''|*[!0-9]*) _ram_kb=4000000 ;; esac
                _target_mb=$(( _ram_kb / 1024 * 75 / 100 ))
                [ "$_target_mb" -gt 3072 ] && _target_mb=3072
            fi
            ;;
    esac
    if [ "$_target_mb" -le 0 ]; then
        sb_log "zram: stock size kept (zram_size_gb=$CFG_ZRAM_SIZE_GB), zram untouched"
        return 0
    fi
    _target=$(sb_zram_target_bytes "$CFG_ZRAM_SIZE_GB")
    if [ -z "$_target" ]; then
        # legacy path: bytes from MB via awk
        _target=$(awk -v mb="$_target_mb" 'BEGIN { b = mb * 1048576;
            if (b > 0 && b <= 17179869184) printf "%.0f", b }' 2>/dev/null)
    fi
    case "$_target" in ''|*[!0-9]*)
        sb_log "zram: invalid target computed, aborting resize (stock kept)"
        return 0 ;;
    esac

    _dev=""
    for _d in /dev/block/zram0 /dev/zram0; do
        [ -b "$_d" ] && _dev="$_d" && break
    done
    [ -n "$_dev" ] || { sb_log "zram: no zram device, skipping"; return 0; }
    _sys="/sys/block/zram0"
    [ -d "$_sys" ] || { sb_log "zram: $_sys missing, skipping"; return 0; }

    _cur=$(cat "$_sys/disksize" 2>/dev/null)
    case "$_cur" in ''|*[!0-9]*) _cur=0 ;; esac
    _cur_mb=$(sb_bytes_to_mb "$_cur")
    sb_log "zram: current=${_cur_mb}MB target=${_target_mb}MB (selected ${CFG_ZRAM_SIZE_GB}GB)"
    _diff=$(( _target_mb - _cur_mb ))
    [ "$_diff" -lt 0 ] && _diff=$(( -_diff ))
    if [ "$_diff" -le 64 ]; then
        sb_log "zram: size already as selected, leaving as-is"
        return 0
    fi

    _used=$(cut -d' ' -f1 "$_sys/mm_stat" 2>/dev/null)
    case "$_used" in ''|*[!0-9]*) _used=0 ;; esac
    if [ "$_used" -gt 67108864 ]; then
        sb_log "zram: $_used bytes in use (>64MB), too much to resize safely - skipping this boot"
        return 0
    fi

    _algos=$(cat "$_sys/comp_algorithm" 2>/dev/null)
    _algo=""
    case " $_algos " in *" lz4 "*) _algo="lz4" ;; esac

    sb_log "zram: resizing to ${_target_mb}MB (algo=${_algo:-keep})"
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

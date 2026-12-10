#!/system/bin/sh
# SBoost AI - early boot: set LMKD props before lmkd reads them.
# Conservative values only (see boot_tune.sh for the same set re-applied
# after boot). Nothing here can block or break boot.

if command -v resetprop >/dev/null 2>&1; then
    resetprop ro.lmk.psi_complete_stall_ms 1000 2>/dev/null
    resetprop ro.lmk.psi_partial_stall_ms 200 2>/dev/null
    resetprop ro.lmk.swap_free_low_percentage 5 2>/dev/null
    resetprop ro.lmk.thrashing_limit 40 2>/dev/null
fi

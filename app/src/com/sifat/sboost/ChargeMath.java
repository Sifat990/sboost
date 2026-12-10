package com.sifat.sboost;

/**
 * Charging monitor math (v0.1.4). Display-only: SBoost never raises
 * charging current limits and never touches thermal charging controls.
 * Kernel power_supply units are nominally µA/µV/µAh, but some vendor
 * kernels report mA/mV — normalize by magnitude. Unit-tested in tests/.
 */
public final class ChargeMath {

    private ChargeMath() {}

    /** Normalize a current_now reading to mA (sign preserved). */
    public static long currentMa(long raw) {
        if (raw == 0) return 0;
        long a = Math.abs(raw);
        // >100000 must be µA (100A in mA is impossible on a phone);
        // <=100000 is taken as mA already (max ~20A headroom is fine
        // because real phone currents are < 10000 mA either way, and
        // µA readings for >100mA always exceed 100000).
        return a > 100_000 ? raw / 1000 : raw;
    }

    /** Normalize a voltage_now reading to volts. */
    public static double voltageV(long raw) {
        if (raw <= 0) return -1;
        if (raw > 100_000) return raw / 1_000_000.0; // µV
        if (raw > 100) return raw / 1000.0;           // mV
        return raw;                                    // V
    }

    /** Wattage from mA and V; -1 if unknown. */
    public static double watts(long currentMa, double voltageV) {
        if (currentMa == 0 || voltageV <= 0) return -1;
        return Math.abs(currentMa) / 1000.0 * voltageV;
    }

    /**
     * Estimated seconds to full from charge_counter/charge_full (µAh)
     * and charging current (mA). -1 when not estimable.
     */
    public static long secondsToFull(long counterUah, long fullUah,
            long currentMa) {
        if (counterUah < 0 || fullUah <= 0 || currentMa <= 0) return -1;
        long remainingUah = fullUah - counterUah;
        if (remainingUah <= 0) return 0;
        // hours = remaining_mAh / current_mA
        double hours = (remainingUah / 1000.0) / currentMa;
        long sec = Math.round(hours * 3600);
        return sec > 24 * 3600 ? -1 : sec;
    }
}

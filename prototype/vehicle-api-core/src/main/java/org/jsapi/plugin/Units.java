package org.jsapi.plugin;

/** Pure conversion between documented units. Null means a reciprocal conversion is undefined. */
public final class Units {
    private Units() { }
    public static Double convert(double value, String from, String to) {
        if (from == null || to == null) throw new IllegalArgumentException("units required");
        if (from.equals(to)) return Double.valueOf(value);
        if (from.equals("km/h") && to.equals("mph")) return value * 0.621371192237;
        if (from.equals("km") && to.equals("mi")) return value * 0.621371192237;
        if ((from.equals("°C") || from.equals("C")) && (to.equals("°F") || to.equals("F"))) return value * 9.0 / 5.0 + 32.0;
        if (from.equals("psi") && to.equals("kPa")) return value * 6.894757293168;
        if (from.equals("psi") && to.equals("bar")) return value * 0.06894757293168;
        if (from.equals("bar") && to.equals("psi")) return value * 14.503773773;
        if (from.equals("bar") && to.equals("kPa")) return value * 100.0;
        if ((from.equals("N·m") || from.equals("Nm")) && to.equals("kgf·m")) return value / 9.80665;
        if ((from.equals("N·m") || from.equals("Nm")) && to.equals("lb·ft")) return value * 0.737562149;
        if (from.equals("PS") && to.equals("hp")) return value * 0.9863200706;
        if (from.equals("PS") && to.equals("kW")) return value * 0.73549875;
        if (from.equals("km/L") && to.equals("L/100km")) return value == 0.0 ? null : 100.0 / value;
        if (from.equals("km/L") && to.equals("mpg(US)")) return value * 2.352145833;
        throw new IllegalArgumentException("unsupported unit conversion: " + from + " -> " + to);
    }
}

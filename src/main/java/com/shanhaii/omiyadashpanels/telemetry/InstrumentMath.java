package com.shanhaii.omiyadashpanels.telemetry;

/** Conversion is independent of Minecraft so precision and unit rules can be tested directly. */
public final class InstrumentMath {
    private InstrumentMath() {}
    public static double convert(double value, String sourceUnit, String displayUnit) {
        if (!Double.isFinite(value)) return Double.NaN;
        if (displayUnit.isEmpty() || displayUnit.equals(sourceUnit)) return value;
        return switch (displayUnit) {
            case "kPa" -> switch (sourceUnit) {
                case "Pa" -> value / 1000;
                case "MPa" -> value * 1000;
                case "bar" -> value * 100;
                case "psi" -> value * 6.894757293168;
                default -> Double.NaN;
            };
            case "km/h" -> sourceUnit.equals("m/s") ? value * 3.6 : Double.NaN;
            case "V" -> sourceUnit.equals("kV") ? value * 1000 : Double.NaN;
            case "A" -> sourceUnit.equals("mA") ? value / 1000 : Double.NaN;
            default -> Double.NaN;
        };
    }
    public static double normalize(double value, double minimum, double maximum) {
        if (!Double.isFinite(value) || !Double.isFinite(minimum) || !Double.isFinite(maximum) || maximum <= minimum) {
            return Double.NaN;
        }
        return Math.clamp((value - minimum) / (maximum - minimum), 0D, 1D);
    }
}

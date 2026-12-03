package cn.wanggong.railbrakes.api;

/** Immutable continuous reading shared by external sensor adapters. */
public record RailDataSample(String channel, double value, String unit, double maximum) {
    public RailDataSample {
        if (channel == null || channel.isBlank()) throw new IllegalArgumentException("channel");
        if (!Double.isFinite(value)) throw new IllegalArgumentException("value must be finite");
        if (!Double.isFinite(maximum) || maximum <= 0) throw new IllegalArgumentException("maximum");
        unit = unit == null ? "" : unit;
    }
}

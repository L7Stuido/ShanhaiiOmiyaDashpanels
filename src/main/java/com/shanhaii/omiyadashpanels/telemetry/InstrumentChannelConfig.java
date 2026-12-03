package com.shanhaii.omiyadashpanels.telemetry;

import com.shanhaii.omiyadashpanels.telemetry.client.MappingRangeFrameWidget;
import moth.boxxed.panels.api.module.config.ModuleConfigValue;
import moth.boxxed.panels.api.module.config.gui.ConfigFrameBuilder;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringRepresentable;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;

/** Display-unit range and selected source channel for one instrument input. */
public final class InstrumentChannelConfig {
    private static final double LIMIT = 1_000_000_000D;
    private final String receiverChannel;
    private final boolean unlimited;
    private final TypeValue typeValue;
    private final SourceValue sourceValue;
    private final RangeValue minimumValue;
    private final RangeValue maximumValue;

    public enum DataType implements StringRepresentable {
        LEGACY("legacy", 15, "", ""),
        PRESSURE("pressure", 1000, "kPa", "MR", "BP", "BC", "IBC", "AUX", "EOT_BP"),
        SPEED("speed", 300, "km/h", "SPEED"),
        VOLTAGE("voltage", 1000, "V", "VOLTAGE"),
        CURRENT("current", 40, "A", "CURRENT"),
        CUSTOM("custom", 1, "", "");

        private final String id;
        private final double defaultMaximum;
        private final String unit;
        private final String[] channels;

        DataType(String id, double defaultMaximum, String unit, String... channels) {
            this.id = id;
            this.defaultMaximum = defaultMaximum;
            this.unit = unit;
            this.channels = channels;
        }

        @Override public String getSerializedName() { return id; }
        public double defaultMaximum() { return defaultMaximum; }
        public String unit() { return unit; }
        public String[] sourceChannels() { return channels.clone(); }
    }

    public InstrumentChannelConfig(String receiverChannel) {
        this(receiverChannel,false);
    }
    public InstrumentChannelConfig(String receiverChannel,boolean unlimited) {
        this.receiverChannel = receiverChannel;
        this.unlimited=unlimited;
        String prefix = "instrument_mapping_" + (receiverChannel.isEmpty() ? "single"
                : HexFormat.of().formatHex(receiverChannel.getBytes(StandardCharsets.UTF_8))) + "_";
        typeValue = new TypeValue(prefix + "type");
        sourceValue = new SourceValue(prefix + "source");
        minimumValue = new RangeValue(prefix + "minimum", "minimum", 0);
        maximumValue = new RangeValue(prefix + "maximum", "maximum", 15);
        typeValue.addChangeListener((oldType, newType) -> {
            if (oldType != newType) {
                sourceValue.set(newType.sourceChannels()[0]);
                minimumValue.set(0D);
                maximumValue.set(newType.defaultMaximum());
            }
        });
        applyKnownDefaults();
    }

    private void applyKnownDefaults() {
        switch (receiverChannel) {
            case "lead_bp" -> {
                typeValue.set(DataType.PRESSURE);
                sourceValue.set("BP");
                maximumValue.set(500D);
            }
            case "eot_bp" -> {
                typeValue.set(DataType.PRESSURE);
                sourceValue.set("EOT_BP");
                maximumValue.set(500D);
            }
            case "eot_ok" -> {
                typeValue.set(DataType.CUSTOM);
                sourceValue.set("EOT_OK");
                maximumValue.set(1D);
            }
            default -> {
            }
        }
    }

    public DataType type() { return typeValue.get(); }
    public String sourceChannel() {
        String selected = sourceValue.get();
        String[] channels = type().sourceChannels();
        if (type() == DataType.CUSTOM || channels.length == 0) return selected;
        for (String channel : channels) {
            if (channel.equals(selected)) return selected;
        }
        return channels[0];
    }
    public double minimum() { return minimumValue.get(); }
    public double maximum() { return maximumValue.get(); }
    public boolean legacy() { return type() == DataType.LEGACY; }
    public boolean validRange() { return Double.isFinite(minimum()) && Double.isFinite(maximum()) && maximum() > minimum(); }
    public List<ModuleConfigValue<?, ?>> values() { return List.of(typeValue, sourceValue, minimumValue, maximumValue); }
    public void configure(String type,String source,double min,double max){
        for(var t:DataType.values())if(t.getSerializedName().equals(type))typeValue.set(t);
        sourceValue.set(source);minimumValue.set(min);maximumValue.set(max);
    }

    private Component label(String field) {
        Component label = Component.translatable("instrument_mapping.reverser_addon." + field);
        return receiverChannel.isEmpty() ? label : Component.literal(receiverChannel + ": ").append(label);
    }

    private final class TypeValue extends ModuleConfigValue<DataType, TypeValue> {
        private TypeValue(String id) { super(id, DataType.LEGACY); }
        @Override public Component getName() { return label("type"); }
        @Override public void save(CompoundTag tag, HolderLookup.Provider registries) { tag.putString("value", get().getSerializedName()); }
        @Override public void load(CompoundTag tag, HolderLookup.Provider registries) {
            this.value = DataType.LEGACY;
            String id = tag.getString("value");
            for (DataType type : DataType.values()) if (type.getSerializedName().equals(id)) this.value = type;
        }
        @OnlyIn(Dist.CLIENT)
        @Override public void buildGuiFrame(ConfigFrameBuilder builder) {
            builder.addValuesButton(this, DataType.values(), 100);
        }
    }

    private final class SourceValue extends ModuleConfigValue.StringValue {
        private SourceValue(String id) {
            super(id, "");
            withValidator(value -> value != null && value.length() <= 128);
        }
        @Override public Component getName() { return label("source"); }
        @Override public void load(CompoundTag tag, HolderLookup.Provider registries) {
            String decoded = tag.getString("value");
            this.value = decoded.length() <= 128 ? decoded : "";
        }
        @OnlyIn(Dist.CLIENT)
        @Override public void buildGuiFrame(ConfigFrameBuilder builder) {
            if (type() == DataType.CUSTOM) {
                builder.addEditBox(this, value -> value, ModuleConfigValue.StringValue::set, 120);
            } else {
                this.value = sourceChannel();
                builder.addValuesButton(this, () -> type().sourceChannels(), 100);
            }
        }
    }

    private final class RangeValue extends ModuleConfigValue.DoubleValue {
        private final String field;
        private RangeValue(String id, String field, double defaultValue) {
            super(id, defaultValue, -LIMIT, LIMIT);
            this.field = field;
            withValidator(value -> value != null && Double.isFinite(value) && (unlimited||Math.abs(value) <= LIMIT));
        }
        @Override public Component getName() { return label(field); }
        @Override public Double getDefault() { return field.equals("maximum") ? type().defaultMaximum() : 0D; }
        @Override public void load(CompoundTag tag, HolderLookup.Provider registries) {
            double decoded = tag.contains("value", Tag.TAG_ANY_NUMERIC) ? tag.getDouble("value") : getDefault();
            this.value = Double.isFinite(decoded) ? unlimited?decoded:Math.clamp(decoded, -LIMIT, LIMIT) : getDefault();
        }
        @OnlyIn(Dist.CLIENT)
        @Override public void buildGuiFrame(ConfigFrameBuilder builder) {
            MappingRangeFrameWidget.addTo(builder, this, Math.min(0, minimum()),
                    Math.max(type().defaultMaximum(), maximum()));
            if (!type().unit().isEmpty()) {
                builder.nextRow();
                builder.addLabel(Component.literal(type().unit()));
            }
        }
    }
}

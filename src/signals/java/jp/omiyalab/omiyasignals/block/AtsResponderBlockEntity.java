package jp.omiyalab.omiyasignals.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

public class AtsResponderBlockEntity extends BlockEntity {
    public static final Set<AtsResponderBlockEntity> LOADED = ConcurrentHashMap.newKeySet();
    private static final Pattern COLOR = Pattern.compile("#[0-9A-Fa-f]{6}");
    private static final Pattern TRAIN_NUMBER = Pattern.compile("\\d{1,4}");

    private String trainName = "";
    private String driverName = "";
    private String trainNumber = "";
    private String color = "";
    private boolean active;

    public AtsResponderBlockEntity(BlockPos pos, BlockState state) {
        super(OmiyaBlocks.ATS_RESPONDER_BE.get(), pos, state);
    }

    public String trainName() { return trainName; }
    public String driverName() { return driverName; }
    public String trainNumber() { return trainNumber; }
    public String color() { return color; }
    public boolean active() { return active; }

    public void setSettings(String train, String driver, boolean enabled, String number, String colorValue) {
        trainName = normalizeName(train);
        driverName = normalizeName(driver);
        active = enabled;
        trainNumber = normalizeNumber(number);
        color = normalizeColor(colorValue);
        setChanged();
        if (getLevel() instanceof ServerLevel server) {
            server.sendBlockUpdated(getBlockPos(), getBlockState(), getBlockState(), 3);
        }
    }

    public void assignTrainNumber(String number) {
        trainNumber = normalizeNumber(number);
        setChanged();
        if (getLevel() instanceof ServerLevel server) {
            server.sendBlockUpdated(getBlockPos(), getBlockState(), getBlockState(), 3);
        }
    }

    public void assignColor(String colorValue) {
        color = normalizeColor(colorValue);
        setChanged();
        if (getLevel() instanceof ServerLevel server) {
            server.sendBlockUpdated(getBlockPos(), getBlockState(), getBlockState(), 3);
        }
    }

    @Override public void onLoad() {
        super.onLoad();
        if (getLevel() != null && !getLevel().isClientSide) LOADED.add(this);
    }

    @Override public void setRemoved() { LOADED.remove(this); super.setRemoved(); }

    public static void clearLoaded() { LOADED.clear(); }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider provider) {
        super.saveAdditional(tag, provider);
        tag.putString("TrainName", trainName);
        tag.putString("DriverName", driverName);
        tag.putString("TrainNumber", trainNumber);
        tag.putString("Color", color);
        tag.putBoolean("Active", active);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider provider) {
        super.loadAdditional(tag, provider);
        trainName = normalizeName(tag.getString("TrainName"));
        driverName = normalizeName(tag.getString("DriverName"));
        trainNumber = normalizeNumber(tag.getString("TrainNumber"));
        color = normalizeColor(tag.getString("Color"));
        active = tag.getBoolean("Active");
    }

    @Override public CompoundTag getUpdateTag(HolderLookup.Provider provider) {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag, provider);
        return tag;
    }

    @Override public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override public void handleUpdateTag(CompoundTag tag, HolderLookup.Provider provider) {
        loadAdditional(tag, provider);
    }

    @Override public void onDataPacket(Connection connection, ClientboundBlockEntityDataPacket packet,
                                        HolderLookup.Provider provider) {
        loadAdditional(packet.getTag(), provider);
    }

    public static String normalizeName(String value) {
        String normalized = value == null ? "" : value.replaceAll("\\p{Cntrl}", "").trim();
        if (normalized.length() <= 48) return normalized;
        int end = 48;
        if (Character.isHighSurrogate(normalized.charAt(end - 1))) end--;
        return normalized.substring(0, end);
    }

    public static String normalizeNumber(String value) {
        String digits = value == null ? "" : value.replaceAll("\\D", "");
        if (digits.isEmpty() || !TRAIN_NUMBER.matcher(digits).matches()) {
            return "";
        }
        if (digits.length() > 4) {
            digits = digits.substring(digits.length() - 4);
        }
        return String.format("%04d", Integer.parseInt(digits));
    }

    public static String normalizeColor(String value) {
        if (value == null || !COLOR.matcher(value).matches()) {
            return "";
        }
        return value.toUpperCase();
    }
}

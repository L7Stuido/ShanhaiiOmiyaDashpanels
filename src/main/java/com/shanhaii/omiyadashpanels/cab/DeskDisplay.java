package com.shanhaii.omiyadashpanels.cab;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

/** One server snapshot feeds both the LCD and the bound cab HUD. Times are level ticks. */
public record DeskDisplay(String mode, String clock, String station, String track, String distance,
                          String instruction, boolean flash, long stationSince, long trackSince, long instructionSince) {
    public static final DeskDisplay WAIT = new DeskDisplay("待命", "--:--:--", "等待总控", "—", "—", "等待信号数据", false, 0, 0, 0);

    public record Notice(String text, boolean flash) {}

    public DeskDisplay update(String mode, String clock, String station, String track, String distance, Notice notice, long tick) {
        return new DeskDisplay(mode, clock, station, track, distance, notice.text, notice.flash,
                this.station.equals(station) ? stationSince : tick, this.track.equals(track) ? trackSince : tick,
                instruction.equals(notice.text) && flash == notice.flash ? instructionSince : tick);
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, DeskDisplay> CODEC = StreamCodec.of((b, s) -> {
        b.writeUtf(s.mode); b.writeUtf(s.clock); b.writeUtf(s.station); b.writeUtf(s.track);
        b.writeUtf(s.distance); b.writeUtf(s.instruction); b.writeBoolean(s.flash);
        b.writeVarLong(s.stationSince); b.writeVarLong(s.trackSince); b.writeVarLong(s.instructionSince);
    }, b -> new DeskDisplay(b.readUtf(), b.readUtf(), b.readUtf(), b.readUtf(), b.readUtf(), b.readUtf(),
            b.readBoolean(), b.readVarLong(), b.readVarLong(), b.readVarLong()));
}

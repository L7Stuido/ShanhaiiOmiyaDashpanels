package cn.wanggong.railbrakes.blockentity;

import cn.wanggong.railbrakes.PneumaticLinkManager;
import cn.wanggong.railbrakes.block.PneumaticEndpointBlock;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Common saved endpoint state for L_AIR, C_AIR, connectors, and pressure readers. */
public abstract class PneumaticEndpointBlockEntity extends BlockEntity {
    private final Map<Direction, EndpointReference> links = new EnumMap<>(Direction.class);

    protected PneumaticEndpointBlockEntity(final BlockEntityType<?> type, final BlockPos pos, final BlockState state) {
        super(type, pos, state);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        PneumaticLinkManager.registerEndpoint(this);
    }

    public @Nullable EndpointReference getLink(final Direction face) {
        return links.get(face);
    }

    public Collection<EndpointReference> getLinks() {
        return links.values();
    }

    /**
     * Returns a stable snapshot of the faces which currently carry a manually placed cable.
     * The face is needed by a routed endpoint such as BPconnector to decide whether air can
     * cross from one port to the other.
     */
    public Collection<Direction> getLinkedFaces() {
        return List.copyOf(links.keySet());
    }

    /** Whether air may enter or leave this endpoint through the specified cable port. */
    public boolean isPneumaticPortOpen(final Direction face) {
        return PneumaticEndpointBlock.isPneumaticPort(this.getBlockState(), face);
    }

    /**
     * Whether air arriving through one cable port may continue through another. Most endpoint
     * blocks are passive junctions; BPconnector overrides this to apply its shut-off valve.
     */
    public boolean allowsPneumaticTransit(final Direction incoming, final Direction outgoing) {
        return incoming != outgoing && isPneumaticPortOpen(incoming) && isPneumaticPortOpen(outgoing);
    }

    public void setLink(final Direction face, final EndpointReference target) {
        links.put(face, target);
        sync();
    }

    public void removeLink(final Direction face) {
        if (links.remove(face) != null) sync();
    }

    public EndpointReference endpointReference() {
        final SubLevel subLevel = this.level == null ? null : Sable.HELPER.getContaining(this.level, this.worldPosition);
        return new EndpointReference(this.worldPosition, subLevel == null ? null : subLevel.getUniqueId(), 0, false);
    }

    public @Nullable PneumaticEndpointBlockEntity resolve(final EndpointReference reference) {
        return PneumaticLinkManager.resolveEndpoint(this, reference);
    }

    public void sync() {
        this.setChanged();
        if (this.level != null && !this.level.isClientSide) {
            this.level.sendBlockUpdated(this.worldPosition, this.getBlockState(), this.getBlockState(), 3);
        }
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public CompoundTag getUpdateTag(final HolderLookup.Provider registries) {
        return this.saveWithoutMetadata(registries);
    }

    @Override
    public void setRemoved() {
        // setRemoved is also used for chunk/sub-level unloads. Do not unlink
        // here: the endpoint's saved references must survive and resolve when
        // the physical body is loaded again. Real block destruction is handled
        // by PneumaticEndpointBlock.onRemove instead.
        PneumaticLinkManager.unregisterEndpoint(this);
        super.setRemoved();
    }

    protected void saveLinks(final CompoundTag tag) {
        final CompoundTag linkTag = new CompoundTag();
        for (final Map.Entry<Direction, EndpointReference> entry : links.entrySet()) {
            final CompoundTag target = new CompoundTag();
            target.putLong("pos", entry.getValue().pos().asLong());
            if (entry.getValue().subLevelId() != null) target.putUUID("sub_level", entry.getValue().subLevelId());
            target.putDouble("initial_distance", entry.getValue().initialDistance());
            target.putBoolean("linear", entry.getValue().linear());
            target.putBoolean("hidden", entry.getValue().hidden());
            linkTag.put(entry.getKey().getSerializedName(), target);
        }
        tag.put("pneumatic_links", linkTag);
    }

    protected void loadLinks(final CompoundTag tag) {
        links.clear();
        if (!tag.contains("pneumatic_links")) return;
        final CompoundTag linkTag = tag.getCompound("pneumatic_links");
        for (final Direction direction : Direction.values()) {
            final String key = direction.getSerializedName();
            if (!linkTag.contains(key)) continue;
            final CompoundTag target = linkTag.getCompound(key);
            if (!target.contains("pos")) continue;
            links.put(direction, new EndpointReference(BlockPos.of(target.getLong("pos")),
                    target.hasUUID("sub_level") ? target.getUUID("sub_level") : null,
                    target.contains("initial_distance") ? target.getDouble("initial_distance") : 0,
                    target.getBoolean("linear"), target.getBoolean("hidden")));
        }
    }

    @Override
    protected void saveAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        saveLinks(tag);
    }

    @Override
    protected void loadAdditional(final CompoundTag tag, final HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        loadLinks(tag);
    }

    public record EndpointReference(BlockPos pos, @Nullable UUID subLevelId, double initialDistance, boolean linear, boolean hidden) {
        public EndpointReference(BlockPos pos, @Nullable UUID subLevelId, double initialDistance, boolean linear) {
            this(pos, subLevelId, initialDistance, linear, false);
        }
        public boolean matches(final PneumaticEndpointBlockEntity endpoint) {
            return pos.equals(endpoint.getBlockPos()) && java.util.Objects.equals(subLevelId, endpoint.endpointReference().subLevelId());
        }
    }
}

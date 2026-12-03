package cn.wanggong.railbrakes.compat;

import cn.wanggong.railbrakes.blockentity.PneumaticEndpointBlockEntity;
import cn.wanggong.railbrakes.registry.ModBlocks;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import org.slf4j.Logger;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Optional;
import java.util.UUID;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Optional Sable Photomancy integration.  It deliberately uses the published
 * mapper API reflectively so RailBrakes remains usable when Photomancy is not
 * installed.  Only endpoints included in one blueprint are saved;
 * links to an external vehicle are safely left disconnected on placement.
 */
public final class SablePhotomancyBlueprintCompat {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String MAPPER_TYPE =
            "dev.rew1nd.sableschematicapi.api.blueprint.SableBlueprintBlockMapper";
    private static final String MAPPER_REGISTRY =
            "dev.rew1nd.sableschematicapi.api.blueprint.SableBlueprintMapperRegistry";
    private static final String BLOCK_REF_TYPE =
            "dev.rew1nd.sableschematicapi.api.blueprint.BlueprintBlockRef";
    private static final String NATIVE_LINKS = "pneumatic_links";
    private static final String BLUEPRINT_LINKS = "railbrakes:blueprint_links";
    // Values contain only copied NBT/local references, never the session itself.
    // Aborted placement sessions can therefore be collected as well.
    private static final Map<Object, List<PneumaticBlueprintMigration.SavedEndpoint>> PLACEMENTS = new WeakHashMap<>();
    private static boolean initialized;

    private SablePhotomancyBlueprintCompat() { }

    /** Registers the mapper only when Sable Photomancy's API is present at runtime. */
    public static synchronized void initialize() {
        if (initialized) return;
        initialized = true;
        try {
            final ClassLoader loader = SablePhotomancyBlueprintCompat.class.getClassLoader();
            final Class<?> mapperType = Class.forName(MAPPER_TYPE, false, loader);
            final Class<?> registryType = Class.forName(MAPPER_REGISTRY, false, loader);
            final Object mapper = Proxy.newProxyInstance(loader, new Class<?>[]{mapperType}, new EndpointMapper());
            final Method register = registryType.getMethod("register", BlockEntityType.class, mapperType);
            final Set<BlockEntityType<?>> types = new HashSet<>();
            // Discover concrete types from registered blocks so new endpoint subclasses
            // (such as L_AUTO_MV) cannot silently miss blueprint support again.
            for (final var holder : ModBlocks.REGISTRY.getEntries()) {
                final var block = holder.get();
                if (block instanceof EntityBlock entityBlock
                        && entityBlock.newBlockEntity(BlockPos.ZERO, block.defaultBlockState())
                        instanceof PneumaticEndpointBlockEntity endpoint) types.add(endpoint.getType());
            }
            for (final BlockEntityType<?> type : types) register.invoke(null, type, mapper);
            LOGGER.info("Registered Sable Photomancy pneumatic-link blueprint mapper for {} endpoint types.", types.size());
        } catch (final ClassNotFoundException ignored) {
            // Photomancy is optional; normal world NBT persistence still handles links.
        } catch (final ReflectiveOperationException | LinkageError error) {
            LOGGER.warn("Could not register Sable Photomancy pneumatic-link blueprint support.", error);
        }
    }

    private static final class EndpointMapper implements InvocationHandler {
        @Override
        public Object invoke(final Object proxy, final Method method, final Object[] arguments) {
            final String name = method.getName();
            if (method.getDeclaringClass() == Object.class) {
                return switch (name) {
                    case "toString" -> "RailBrakesPhotomancyEndpointMapper";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == arguments[0];
                    default -> null;
                };
            }
            try {
                return switch (name) {
                    case "save" -> remapForSave(arguments[0], (CompoundTag) arguments[1]);
                    case "beforeLoadBlockEntity" -> {
                        remapForPlacement(arguments[0], (CompoundTag) arguments[1]);
                        yield null;
                    }
                    default -> null;
                };
            } catch (final ReflectiveOperationException error) {
                throw new IllegalStateException("Could not remap RailBrakes pneumatic blueprint links", error);
            }
        }
    }

    private static CompoundTag remapForSave(final Object context, final CompoundTag defaultTag)
            throws ReflectiveOperationException {
        if (defaultTag == null || !defaultTag.contains(NATIVE_LINKS, Tag.TAG_COMPOUND)) return defaultTag;

        final CompoundTag tag = defaultTag.copy();
        final CompoundTag nativeLinks = tag.getCompound(NATIVE_LINKS);
        final CompoundTag blueprintLinks = new CompoundTag();
        for (final Direction direction : Direction.values()) {
            final String directionName = direction.getSerializedName();
            if (!nativeLinks.contains(directionName, Tag.TAG_COMPOUND)) continue;
            final CompoundTag nativeTarget = nativeLinks.getCompound(directionName);
            if (!nativeTarget.contains("pos", Tag.TAG_LONG) || !nativeTarget.hasUUID("sub_level")) continue;

            final BlockPos sourcePos = BlockPos.of(nativeTarget.getLong("pos"));
            final Optional<?> blockRef = optional(invoke(context, "blockRef", BlockPos.class, sourcePos));
            final Optional<?> subLevelRef = optional(invoke(context, "subLevelRef", UUID.class,
                    nativeTarget.getUUID("sub_level")));
            if (blockRef.isEmpty() || subLevelRef.isEmpty()) continue;

            final Object ref = blockRef.get();
            final int blockSubLevelId = (int) invoke(ref, "subLevelId");
            final int targetSubLevelId = (int) invoke(subLevelRef.get(), "subLevelId");
            if (blockSubLevelId != targetSubLevelId) continue;

            final BlockPos localPos = (BlockPos) invoke(ref, "localPos");
            final CompoundTag blueprintTarget = new CompoundTag();
            blueprintTarget.putInt("sub_level_id", blockSubLevelId);
            blueprintTarget.putLong("local_pos", localPos.asLong());
            blueprintTarget.putDouble("initial_distance", nativeTarget.getDouble("initial_distance"));
            blueprintTarget.putBoolean("linear", nativeTarget.getBoolean("linear"));
            blueprintTarget.putBoolean("hidden", nativeTarget.getBoolean("hidden"));
            blueprintLinks.put(directionName, blueprintTarget);
        }

        tag.remove(NATIVE_LINKS);
        tag.remove(BLUEPRINT_LINKS);
        if (!blueprintLinks.isEmpty()) tag.put(BLUEPRINT_LINKS, blueprintLinks);
        return tag;
    }

    private static void remapForPlacement(final Object context, final CompoundTag tag)
            throws ReflectiveOperationException {
        final CompoundTag blueprintLinks = tag.getCompound(BLUEPRINT_LINKS).copy();
        final CompoundTag legacyLinks = tag.getCompound(NATIVE_LINKS).copy();
        tag.remove(NATIVE_LINKS);
        tag.remove(BLUEPRINT_LINKS);
        recordPlacement(context, legacyLinks, blueprintLinks);
        if (blueprintLinks.isEmpty()) return;

        final Class<?> blockRefType = Class.forName(BLOCK_REF_TYPE, false,
                SablePhotomancyBlueprintCompat.class.getClassLoader());
        final CompoundTag nativeLinks = new CompoundTag();
        for (final Direction direction : Direction.values()) {
            final String directionName = direction.getSerializedName();
            if (!blueprintLinks.contains(directionName, Tag.TAG_COMPOUND)) continue;
            final CompoundTag blueprintTarget = blueprintLinks.getCompound(directionName);
            if (!blueprintTarget.contains("sub_level_id", Tag.TAG_INT)
                    || !blueprintTarget.contains("local_pos", Tag.TAG_LONG)) continue;

            final int subLevelId = blueprintTarget.getInt("sub_level_id");
            final Object blockRef = blockRefType.getConstructor(int.class, BlockPos.class)
                    .newInstance(subLevelId, BlockPos.of(blueprintTarget.getLong("local_pos")));
            final Object session = invoke(context, "session");
            final BlockPos placedPos = (BlockPos) invoke(session, "mapPlacedBlock", blockRefType, blockRef);
            final Object placedSubLevel = invoke(session, "placedSubLevel", int.class, subLevelId);
            if (placedPos == null || placedSubLevel == null) continue;
            final UUID placedSubLevelId = (UUID) invoke(placedSubLevel, "getUniqueId");

            final CompoundTag nativeTarget = new CompoundTag();
            nativeTarget.putLong("pos", placedPos.asLong());
            nativeTarget.putUUID("sub_level", placedSubLevelId);
            nativeTarget.putDouble("initial_distance", blueprintTarget.getDouble("initial_distance"));
            nativeTarget.putBoolean("linear", blueprintTarget.getBoolean("linear"));
            nativeTarget.putBoolean("hidden", blueprintTarget.getBoolean("hidden"));
            nativeLinks.put(directionName, nativeTarget);
        }
        if (!nativeLinks.isEmpty()) tag.put(NATIVE_LINKS, nativeLinks);
    }

    private static void recordPlacement(final Object context, final CompoundTag legacyLinks,
                                        final CompoundTag portableLinks) throws ReflectiveOperationException {
        if (legacyLinks.isEmpty() && portableLinks.isEmpty()) return;
        final Object session = invoke(context, "session");
        final Object body = invoke(session, "placedSubLevel", int.class, (int) invoke(context, "blueprintSubLevelId"));
        if (body != null) BlueprintReadiness.begin(session, (UUID) invoke(body, "getUniqueId"), BlueprintReadiness.Phase.PNEUMATIC);
        final var saved = new PneumaticBlueprintMigration.SavedEndpoint(
                new PneumaticBlueprintMigration.Ref((int) invoke(context, "blueprintSubLevelId"),
                        (BlockPos) invoke(context, "localPos")),
                (UUID) invoke(context, "sourceSubLevelUuid"), legacyLinks, portableLinks);
        synchronized (PLACEMENTS) {
            List<PneumaticBlueprintMigration.SavedEndpoint> endpoints = PLACEMENTS.get(session);
            if (endpoints == null) {
                invoke(session, "deferAfterBlockEntities", Runnable.class, (Runnable) () -> finishPlacement(session));
                endpoints = new ArrayList<>();
                PLACEMENTS.put(session, endpoints);
            }
            endpoints.add(saved);
        }
    }

    private record PlacedEndpoint(PneumaticEndpointBlockEntity entity, UUID uuid) { }

    private static void finishPlacement(final Object session) {
        try { recoverPlacement(session); }
        finally { BlueprintReadiness.complete(session, BlueprintReadiness.Phase.PNEUMATIC); }
    }

    private static void recoverPlacement(final Object session) {
        final List<PneumaticBlueprintMigration.SavedEndpoint> saved;
        synchronized (PLACEMENTS) { saved = PLACEMENTS.remove(session); }
        if (saved == null) return;
        final int legacyCount = saved.stream().mapToInt(endpoint -> endpoint.legacyLinks().getAllKeys().size()).sum();
        if (legacyCount == 0) return;
        int restored = 0;
        try {
            final Map<PneumaticBlueprintMigration.Ref, PlacedEndpoint> placed = new HashMap<>();
            final Object view = invoke(session, "placedBlocks");
            for (final Object block : (Iterable<?>) invoke(view, "blocks")) {
                if (invoke(block, "blockEntity") instanceof PneumaticEndpointBlockEntity endpoint && !endpoint.isRemoved()) {
                    final var ref = new PneumaticBlueprintMigration.Ref((int) invoke(block, "blueprintSubLevelId"),
                            (BlockPos) invoke(block, "localPos"));
                    placed.put(ref, new PlacedEndpoint(endpoint, (UUID) invoke(block, "placedSubLevelUuid")));
                }
            }
            for (final var recovery : PneumaticBlueprintMigration.recover(saved)) {
                final PlacedEndpoint source = placed.get(recovery.source().endpoint());
                final PlacedEndpoint target = placed.get(recovery.target().endpoint());
                if (source == null || target == null || source.entity().getLink(recovery.source().face()) != null) continue;
                final var reverse = target.entity().getLink(recovery.target().face());
                if (reverse == null || !reverse.pos().equals(source.entity().getBlockPos())
                        || !source.uuid().equals(reverse.subLevelId())) continue;
                source.entity().setLink(recovery.source().face(), new PneumaticEndpointBlockEntity.EndpointReference(
                        target.entity().getBlockPos(), target.uuid(), recovery.distance(), recovery.linear(), recovery.hidden()));
                restored++;
            }
        } catch (ReflectiveOperationException | LinkageError error) {
            LOGGER.warn("Could not recover legacy Photomancy pneumatic links; old-world references were discarded.", error);
        }
        LOGGER.info("RailBrakes blueprint legacy links: {} restored, {} unresolved.", restored, legacyCount - restored);
        if (restored < legacyCount) LOGGER.warn("Unresolved legacy blueprint hoses need reconnection; no unique in-blueprint reverse reference was available.");
    }

    @SuppressWarnings("unchecked")
    private static Optional<?> optional(final Object value) {
        return value instanceof Optional<?> optional ? optional : Optional.empty();
    }

    private static Object invoke(final Object target, final String name, final Class<?> parameterType,
                                 final Object argument) throws ReflectiveOperationException {
        return invokeMethod(target.getClass().getMethod(name, parameterType), target, argument);
    }

    private static Object invoke(final Object target, final String name) throws ReflectiveOperationException {
        return invokeMethod(target.getClass().getMethod(name), target);
    }

    private static Object invokeMethod(final Method method, final Object target, final Object... arguments)
            throws ReflectiveOperationException {
        try {
            return method.invoke(target, arguments);
        } catch (final InvocationTargetException error) {
            final Throwable cause = error.getCause();
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error fatal) throw fatal;
            throw error;
        }
    }
}

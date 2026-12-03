package com.shanhaii.couplingsmoke;

import com.mojang.authlib.GameProfile;
import com.shanhaii.dashpanels.reverser.compat.KeyedModuleSupport;
import com.shanhaii.dashpanels.reverser.content.MultiValveModule;
import com.shanhaii.dashpanels.reverser.content.SingleValveModule;
import com.shanhaii.dashpanels.reverser.index.ReverserItems;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import moth.boxxed.panels.api.module.IExternalUpdatable;
import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.module.ModuleHitResult;
import moth.boxxed.panels.api.module.ModuleType;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.content.modules.key_switch.BoundModule;
import moth.boxxed.panels.index.PanelBlocks;
import moth.boxxed.panels.index.PanelDataComponents;
import moth.boxxed.panels.network.packet.ConfigureModulePacket;
import moth.boxxed.panels.util.ShortUUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.handling.ServerPayloadContext;

import java.util.Map;
import java.util.UUID;

/** Exercises the real rename packet, item interaction and panel persistence paths. */
@GameTestHolder("coupling_smoke")
@PrefixGameTestTemplate(false)
public class KeyedHandleSmoke {
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void reverser_rename_keeps_key(GameTestHelper helper) {
        verify(helper, ReverserModules.KEYED_REVERSER.get(), ReverserItems.KEYED_REVERSER_KEY.get());
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void single_valve_rename_keeps_handle(GameTestHelper helper) {
        verify(helper, ReverserModules.SINGLEVALVE.get(), ReverserItems.SINGLEVALVE_CONTROLLER.get());
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void multi_valve_rename_keeps_handle(GameTestHelper helper) {
        verify(helper, ReverserModules.MULTIVALVE.get(), ReverserItems.MULTIVALVE_CONTROLLER.get());
        helper.succeed();
    }

    private static void verify(GameTestHelper helper, ModuleType<?> type, Item keyItem) {
        verifyAt(helper, type, keyItem, null);
        var body = CouplingSmoke.body(helper, 2);
        try {
            verifyAt(helper, type, keyItem, body);
        } finally {
            dev.ryanhcode.sable.api.sublevel.SubLevelContainer.getContainer(helper.getLevel())
                    .removeSubLevel(body, dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
        }
    }

    private static void verifyAt(GameTestHelper helper, ModuleType<?> type, Item keyItem, ServerSubLevel body) {
        var level = helper.getLevel();
        AbstractPanelBlockEntity panel;
        if (body == null) {
            var pos = helper.absolutePos(new BlockPos(1, 2, 1));
            level.setBlockAndUpdate(pos, PanelBlocks.CONTROL_PANEL.get().defaultBlockState());
            panel = (AbstractPanelBlockEntity) level.getBlockEntity(pos);
        } else {
            panel = (AbstractPanelBlockEntity) body.getPlot().getEmbeddedLevelAccessor().getBlockEntity(BlockPos.ZERO);
        }
        panel.init();
        var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "KeyRename"));
        var point = SableCompanion.INSTANCE.projectOutOfSubLevel(level, panel.getBlockPos().getCenter());
        player.setPos(point.x, point.y, point.z);
        var module = CouplingSmoke.module(panel, type, "original", 0);
        // A second same-type lock proves that name fallback cannot insert into the wrong module.
        var neighbor = CouplingSmoke.module(panel, type, "neighbor", 8);
        var otherId = ShortUUID.fromInt(0x13572468);
        var neighborTag = saved(neighbor);
        otherId.put("key_id", neighborTag);
        neighbor.loadData(neighborTag, level.registryAccess());

        var blank = new ItemStack(keyItem);
        check(module.onItemUse(new ModuleHitResult(Vec3.ZERO), blank, level, player) == ItemInteractionResult.SUCCESS
                && blank.isEmpty(), "fresh key binds through the real interaction");
        var key = takeReturnedKey(player, keyItem);
        var id = KeyedModuleSupport.getBoundModule(key).uuid();
        check(id.equals(ShortUUID.fromTag("key_id", saved(module))), "binding ID is stored on both sides");

        rename(player, module, "A端_换向与制动");
        check(((Container) module).isEmpty(), "renaming an empty lock does not create a handle");
        check(id.equals(ShortUUID.fromTag("key_id", saved(module))), "rename retains lock ID");
        // Rename the physical item too; neither visible name participates in authorization.
        key.set(DataComponents.CUSTOM_NAME, Component.literal("司机手柄"));
        var wrongKey = key.copy();
        wrongKey.set(PanelDataComponents.BOUND_MODULE.get(),
                new BoundModule(panel.getBlockPos(), ShortUUID.fromInt(id.getBits() ^ 1)));
        check(module.onItemUse(new ModuleHitResult(Vec3.ZERO), wrongKey, level, player) != ItemInteractionResult.SUCCESS
                && wrongKey.getCount() == 1, "same item and position with a wrong ID remain rejected");
        insertWithStaleSelection(panel, player, key);
        check(!((Container) module).isEmpty() && ((Container) neighbor).isEmpty(), "renamed target alone accepts its key");

        rename(player, module, "B端_已插入");
        check(!((Container) module).isEmpty(), "renaming while inserted preserves the physical handle");
        key = extract(player, module, keyItem);
        check(id.equals(KeyedModuleSupport.getBoundModule(key).uuid()), "extracted key retains its original ID");

        // Reload the whole panel while the key is in the inventory, not just the module's config.
        var panelTag = new CompoundTag();
        panel.saveExternal(panelTag, level.registryAccess());
        panel.loadWithComponents(panelTag, level.registryAccess());
        module = panel.getModule("B端_已插入");
        check(module != null && id.equals(ShortUUID.fromTag("key_id", saved(module))), "empty renamed lock survives panel reload");
        insertWithStaleSelection(panel, player, key);
        check(!((Container) module).isEmpty(), "old key inserts after panel reload");

        panelTag = new CompoundTag();
        panel.saveExternal(panelTag, level.registryAccess());
        panel.loadWithComponents(panelTag, level.registryAccess());
        module = panel.getModule("B端_已插入");
        check(!((Container) module).isEmpty(), "inserted handle survives panel reload");
        key = extract(player, module, keyItem);
        insertWithStaleSelection(panel, player, key);
        check(!((Container) module).isEmpty(), "reloaded handle can be extracted and reinserted");
    }

    private static void rename(FakePlayer player, Module module, String newName) {
        var panel = module.parentBlockEntity;
        var oldName = module.getName();
        var nameTag = new CompoundTag();
        nameTag.putString("value", newName);
        var packet = new ConfigureModulePacket(panel.getBlockPos(), oldName, module.getPos().x, module.getPos().y,
                Map.of("name", nameTag));
        packet.handle(new ServerPayloadContext(player.connection, ConfigureModulePacket.TYPE.id()));
        check(panel.getModule(newName) == module && panel.getModule(oldName) == null && module.getName().equals(newName),
                "real wrench configuration packet renames the same module");
    }

    private static void insertWithStaleSelection(AbstractPanelBlockEntity panel, FakePlayer player, ItemStack key) {
        // A delayed selection packet can still contain the pre-rename name.
        panel.setSelectedModule(player, Vec3.ZERO, "original");
        var result = panel.onItemUse(key, panel.getBlockState(), player.level(), panel.getBlockPos(), player,
                new BlockHitResult(panel.getBlockPos().getCenter(), Direction.UP, panel.getBlockPos(), false));
        check(result == ItemInteractionResult.SUCCESS && key.isEmpty(), "panel finds the bound lock despite stale selected name");
    }

    private static ItemStack extract(FakePlayer player, Module module, Item keyItem) {
        if (module instanceof SingleValveModule || module instanceof MultiValveModule) {
            var update = new CompoundTag();
            update.putBoolean("controller_slid_out", true);
            ((IExternalUpdatable) module).update(player, update, player.level().registryAccess());
        }
        player.setShiftKeyDown(true);
        check(module.onUse(new ModuleHitResult(Vec3.ZERO), player.level(), player).consumesAction()
                && ((Container) module).isEmpty(), "handle extracts in its allowed removal position");
        player.setShiftKeyDown(false);
        return takeReturnedKey(player, keyItem);
    }

    private static ItemStack takeReturnedKey(FakePlayer player, Item keyItem) {
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            if (player.getInventory().getItem(slot).is(keyItem)) return player.getInventory().removeItem(slot, 1);
        }
        throw new AssertionError("bound key was not returned to inventory");
    }

    private static CompoundTag saved(Module module) {
        var tag = new CompoundTag();
        module.saveData(tag, module.parentBlockEntity.getLevel().registryAccess());
        return tag;
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}

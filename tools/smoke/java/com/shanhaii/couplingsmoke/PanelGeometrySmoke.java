package com.shanhaii.couplingsmoke;

import com.shanhaii.dashpanels.reverser.content.*;
import com.shanhaii.dashpanels.reverser.index.ReverserModules;
import moth.boxxed.panels.api.panel.AbstractPanelBlock;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.*;

@GameTestHolder("coupling_smoke") @PrefixGameTestTemplate(false)
public class PanelGeometrySmoke {
    private static void check(boolean c,String m){if(!c)throw new AssertionError(m);}
    @GameTest(template="empty",timeoutTicks=100)
    public static void panel_and_module_geometry(GameTestHelper h) {
        var level=h.getLevel();
        var blocks=java.util.List.of(moth.boxxed.panels.index.PanelBlocks.CONTROL_PANEL.get(),
                moth.boxxed.panels.index.PanelBlocks.WALL_CONTROL_PANEL.get(),moth.boxxed.panels.index.PanelBlocks.CEILING_CONTROL_PANEL.get(),
                com.shanhaii.dashpanels.reverser.index.ReverserBlocks.TRANSPARENT_WALL_PANEL.get(),
                com.shanhaii.dashpanels.reverser.index.ReverserBlocks.ELCONTROLLER.get());
        for(var block:blocks) for(var direction:Direction.Plane.HORIZONTAL) {
            var pos=h.absolutePos(new BlockPos(1,2,1));
            level.setBlockAndUpdate(pos,block.defaultBlockState().setValue(AbstractPanelBlock.FACING,direction));
            var panel=(AbstractPanelBlockEntity)level.getBlockEntity(pos); panel.init();
            var module=CouplingSmoke.module(panel,ReverserModules.COUPLING_SOCKET.get(),"socket",0);
            module.offsetConfig().set(new Vec3(.4,.2,-.3));module.rotationConfig().set(new Vec3(25,35,45));
            var t=new PanelTransform(new Vec3(3,.5,-2),new Vec3(15,30,40),new Vec3(.1,.8,.2));
            ((PanelTransformAccess)panel).panelTransform(t);
            var matrix=PanelGeometry.shape(module);
            var center=module.getVoxelShape().bounds().getCenter();
            var eye=PanelGeometry.point(matrix,center.add(0,2,0));var end=PanelGeometry.point(matrix,center.add(0,-2,0));
            var hit=PanelGeometry.clip(module.getVoxelShape(),matrix,eye,end);
            check(hit!=null,"ray follows both transforms "+block+direction);
            check(PanelGeometry.point(new org.joml.Matrix4f(matrix).invert(),hit.panelPoint()).distanceTo(hit.local())<1e-5,"inverse maps hit back to module");
            check(PanelGeometry.bounds(panel).contains(hit.panelPoint().add(Vec3.atLowerCornerOf(pos))),"displaced hit included in culling bounds");
            check(CouplingGeometry.localPort(module).distanceTo(PanelGeometry.point(PanelGeometry.model(module),CouplingGeometry.PORT).add(Vec3.atLowerCornerOf(pos)))<1e-5,"cable shares geometry");
            var driveCenter=edn.lakeopossmc.drivebysable.compat.dashpanels.DashPanelModuleGeometry.centerFor(level,pos,module.getName());
            check(driveCenter.distanceTo(PanelGeometry.point(matrix,center).add(Vec3.atLowerCornerOf(pos)))<1e-4,"Drive cable anchor follows panel and module transforms");
            var n=new CompoundTag();panel.saveExternal(n,level.registryAccess());
            check(PanelTransform.load(n.getCompound("sorr_panel_transform")).equals(t),"external/blueprint tag keeps transform");
            ((PanelTransformAccess)panel).panelTransform(PanelTransform.IDENTITY);panel.loadWithComponents(n,level.registryAccess());
            check(((PanelTransformAccess)panel).panelTransform().equals(t),"world reload preserves transform");
            level.removeBlock(pos,false);
        }
        var bad=new CompoundTag();var value=new CompoundTag();value.putDouble("x",Double.NaN);bad.put("offset",value);
        check(PanelTransform.load(bad).equals(PanelTransform.IDENTITY),"invalid persisted transform cannot poison geometry");
        h.succeed();
    }
}

package com.shanhaii.dashpanels.reverser.content;

import moth.boxxed.panels.api.module.Module;
import moth.boxxed.panels.api.panel.AbstractPanelBlock;
import moth.boxxed.panels.api.panel.AbstractPanelBlockEntity;
import moth.boxxed.panels.api.panel.PanelType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/** Shared by the renderer, picking, packet reach checks and cable endpoints. No client classes. */
public final class PanelGeometry {
    private PanelGeometry() {}
    public static boolean supported(net.minecraft.world.level.block.state.BlockState state){var block=state.getBlock();return block==moth.boxxed.panels.index.PanelBlocks.CONTROL_PANEL.get()||block==moth.boxxed.panels.index.PanelBlocks.WALL_CONTROL_PANEL.get()||block==moth.boxxed.panels.index.PanelBlocks.CEILING_CONTROL_PANEL.get()||block==com.shanhaii.dashpanels.reverser.index.ReverserBlocks.TRANSPARENT_WALL_PANEL.get()||block==com.shanhaii.dashpanels.reverser.index.ReverserBlocks.ELCONTROLLER.get();}
    public static boolean withinReach(net.minecraft.world.entity.player.Player player,AbstractPanelBlockEntity panel,double padding){
        Vec3 eye=player.getEyePosition();var body=dev.ryanhcode.sable.Sable.HELPER.getContaining(panel);
        if(body!=null){var v=new org.joml.Vector3d(eye.x,eye.y,eye.z);body.logicalPose().transformPositionInverse(v);eye=new Vec3(v.x,v.y,v.z);}
        AABB box=bounds(panel);double x=Math.clamp(eye.x,box.minX,box.maxX),y=Math.clamp(eye.y,box.minY,box.maxY),z=Math.clamp(eye.z,box.minZ,box.maxZ);
        return eye.distanceToSqr(x,y,z)<=Math.pow(player.blockInteractionRange()+padding,2);
    }
    public static Hit serverHit(net.minecraft.world.entity.player.Player player,Module module){
        Vec3 eye=player.getEyePosition(),end=eye.add(player.getLookAngle().scale(player.blockInteractionRange()+1));
        var body=dev.ryanhcode.sable.Sable.HELPER.getContaining(module.parentBlockEntity);
        if(body!=null){var a=new org.joml.Vector3d(eye.x,eye.y,eye.z);var b=new org.joml.Vector3d(end.x,end.y,end.z);body.logicalPose().transformPositionInverse(a);body.logicalPose().transformPositionInverse(b);eye=new Vec3(a.x,a.y,a.z);end=new Vec3(b.x,b.y,b.z);}
        Vec3 origin=Vec3.atLowerCornerOf(module.getParentPos());return clip(module.getVoxelShape(),shape(module),eye.subtract(origin),end.subtract(origin));
    }
    public static Matrix4f facing(AbstractPanelBlockEntity p) {
        var m = new Matrix4f();
        if (p.getBlockState().hasProperty(AbstractPanelBlock.FACING)) {
            var d = p.getBlockState().getValue(AbstractPanelBlock.FACING);
            // Cardinal bases must be exact: a 450-degree float rotation followed by its
            // inverse used to scale EAST's Y slightly and change the nearest-hit winner.
            switch (d) {
                case NORTH -> m.m00(-1).m22(-1).m30(1).m32(1);
                case EAST -> m.m00(0).m20(1).m02(-1).m22(0).m32(1);
                case WEST -> m.m00(0).m20(-1).m02(1).m22(0).m30(1);
                default -> { }
            }
        }
        return m;
    }
    public static Matrix4f root(AbstractPanelBlockEntity p) { return facing(p).mul(((PanelTransformAccess)p).panelTransform().matrix()); }
    public static Matrix4f body(AbstractPanelBlockEntity p) { return root(p).mul(facing(p).invert()); }
    public static Matrix4f mount(Module module) {
        var p = module.parentBlockEntity;
        var m = root(p);
        if (p instanceof ELControllerBlockEntity) {
            var surface = ELControllerSurface.forModule(module);
            return surface == null ? m : m.mul(surface.moduleMatrix(module));
        }
        float x = module.getPos().x / 16F, z = module.getPos().y / 16F;
        if (p.panelType == PanelType.WALL) {
            m.rotateAround(new Quaternionf().rotationX(rad(90)), .5F, .5F, .5F).translate(0, .125F, 0);
            if (p instanceof TransparentWallPanelBlockEntity) { x += 4.5F/16; z += 6.5F/16; }
        } else if (p.panelType == PanelType.CEILING) {
            m.translate(0, 0, .25F).rotateX(rad(135)).translate(0, 0, -1.0625F);
        } else {
            m.translate(0, .75F, 0); z += .25F;
            if (module.getPos().x == 0) x += .0001F;
            else if (module.getPos().x + module.getSize().x == 16) x -= .0001F;
        }
        return m.translate(x, 0, z);
    }
    public static Matrix4f modelFlip(Module module) {
        return new Matrix4f().rotateAround(new Quaternionf().rotationY(rad(180)),
                (float)module.getSize().x/32, 0, (float)module.getSize().y/32);
    }
    public static Matrix4f adjustment(Module module) {
        if (!(module instanceof ModuleTransformAccess t)) return new Matrix4f();
        var o = t.offsetConfig().get(); var r = t.rotationConfig().get();
        float x = (float)module.getSize().x/32, z = (float)module.getSize().y/32;
        var matrix = new Matrix4f().translate(o.toVector3f());
        // Displays undo Dashpanels' model flip before applying their saved Euler angles.
        // Match that existing renderer order so old display poses stay unchanged.
        if (module instanceof ElectronicDisplayModule) matrix.mul(modelFlip(module));
        return matrix.rotateAround(new Quaternionf().rotationXYZ(rad(r.x), rad(r.y), rad(r.z)), x, 0, z);
    }
    public static Matrix4f model(Module m) { return mount(m).mul(modelFlip(m)).mul(adjustment(m)); }
    /** Native shapes are in pre-model-flip coordinates; sockets were authored in model coordinates. */
    public static Matrix4f shape(Module m) {
        var matrix = model(m);
        return m instanceof CouplingSocketModule || m instanceof ElectronicDisplayModule
                || m instanceof com.shanhaii.omiyadashpanels.instrument.Fitted ? matrix : matrix.mul(modelFlip(m).invert());
    }
    public record Hit(double distanceSquared, Vec3 local, Vec3 panelPoint, Direction face) {}
    public static Hit clip(VoxelShape shape, Matrix4f matrix, Vec3 eye, Vec3 end) {
        var inverse = new Matrix4f(matrix).invert();
        var start = point(inverse, eye); var finish = point(inverse, end);
        var hit = shape.clip(start, finish, BlockPos.ZERO);
        if (hit == null) return null;
        var point = point(matrix, hit.getLocation());
        return new Hit(eye.distanceToSqr(point), hit.getLocation(), point, hit.getDirection());
    }
    public static Vec3 point(Matrix4f m, Vec3 p) { var v = m.transformPosition(p.toVector3f()); return new Vec3(v.x, v.y, v.z); }
    public static AABB transform(AABB b, Matrix4f m) {
        AABB result = null;
        for (int c=0;c<8;c++) {
            var p = point(m, new Vec3((c&1)==0?b.minX:b.maxX, (c&2)==0?b.minY:b.maxY, (c&4)==0?b.minZ:b.maxZ));
            var one = new AABB(p, p); result = result == null ? one : result.minmax(one);
        }
        return result;
    }
    public static AABB bounds(AbstractPanelBlockEntity p) {
        var shape=p.getBlockState().getShape(p.getLevel(),p.getBlockPos());
        AABB b = transform(shape.isEmpty()?new AABB(0,0,0,1,1,1):shape.bounds(), body(p));
        for (Module m : p.getModules().values()) if (!m.getVoxelShape().isEmpty()) b = b.minmax(transform(m.getVoxelShape().bounds(), shape(m)));
        return b.move(p.getBlockPos()).inflate(.1);
    }
    private static float rad(double d) { return (float)Math.toRadians(d); }
}

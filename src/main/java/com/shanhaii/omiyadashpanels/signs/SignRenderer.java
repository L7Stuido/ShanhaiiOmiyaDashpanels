package com.shanhaii.omiyadashpanels.signs;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.shanhaii.dashpanels.reverser.ReverserAddon;
import com.shanhaii.dashpanels.reverser.content.CouplingPanels;
import com.shanhaii.dashpanels.reverser.content.ElectronicDisplayModule;
import com.shanhaii.dashpanels.reverser.content.electronic.DisplayTextureManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.LinkedHashMap;

@EventBusSubscriber(modid = ReverserAddon.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class SignRenderer {
    private record Key(SignLayout layout, SignStrip.Face face, int width, int height, long fonts) {}
    private static final LinkedHashMap<Key, ResourceLocation> TEXTURES = new LinkedHashMap<>(32,.75f,true);
    private static SignPacket.Receiver receiver = new SignPacket.Receiver();
    private static ClientLevel world;

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        SignPacket.receive = packet -> {
            var level = Minecraft.getInstance().level;
            if (level == null || !level.dimension().location().equals(packet.dimension())) return;
            use(level);
            receiver.accept(packet);
        };
        event.enqueueWork(() -> NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> {
            use(null);
            release();
        }));
    }

    @SubscribeEvent
    public static void reload(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) resources ->
                Minecraft.getInstance().execute(SignRenderer::release));
    }

    private static void use(ClientLevel level) {
        if (level != world) {
            receiver = new SignPacket.Receiver();
            world = level;
        }
    }

    private static void release() {
        TEXTURES.values().forEach(Minecraft.getInstance().getTextureManager()::release);
        TEXTURES.clear();
    }

    private static ResourceLocation texture(Key key) {
        var saved = TEXTURES.get(key);
        if (saved != null) return saved;
        var image = SignPainter.paint(key.layout,key.face,key.width,key.height);
        var nativeImage = new NativeImage(key.width,key.height,false);
        for (int y=0; y<key.height; y++) for (int x=0; x<key.width; x++) {
            int rgb = image.getRGB(x,y);
            int abgr = (rgb & 0xff00ff00) | ((rgb & 255) << 16) | ((rgb >> 16) & 255);
            nativeImage.setPixelRGBA(x,y,abgr);
        }
        var manager = Minecraft.getInstance().getTextureManager();
        var location = manager.register("omiya_vehicle_sign",new DynamicTexture(nativeImage));
        TEXTURES.put(key,location);
        if (TEXTURES.size() > 96) manager.release(TEXTURES.pollFirstEntry().getValue());
        return location;
    }

    public static void draw(ElectronicDisplayModule module, PoseStack pose, float partial,
                            MultiBufferSource buffers, int light, int overlay) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || module.parentBlockEntity == null) return;
        use(level);
        var layout = module.signLayout();
        var body = CouplingPanels.body(module);
        var display = body == null ? null : receiver.get(body.getUniqueId());
        var strip = display == null ? SignStrip.EMPTY : display.strip();
        boolean lit = display == null ? module.signPowered() : display.lit();
        float position = display == null ? layout.initial() : display.motion().position(level.getGameTime(),partial);
        if (layout.role() == SignLayout.Role.RUN_CODE) position = 0;
        int index = (int)Math.floor(position);
        float blend = position-index;
        var clip = layout.clip();
        float width = module.widthConfig().get().floatValue()/16f;
        float height = module.heightConfig().get().floatValue()/16f;
        float x = (float)(clip.x()*width), top = (float)(clip.y()*height);
        float w = (float)(clip.width()*width), h = (float)(clip.height()*height);
        int pixels = Math.clamp(Math.round(w*640),64,640);
        int rows = Math.clamp(Math.round(h*640),32,480);
        // Only the two visible slices are uploaded, so the strip length is independent of GPU texture limits.
        for (int i=0; i<=(blend>0 ? 1 : 0); i++) {
            float shift = (i-blend)*(layout.upward()?1:-1);
            float v0 = Math.max(0,-shift), v1 = Math.min(1,1-shift);
            float z0 = top+h*(shift+v0), z1 = top+h*(shift+v1);
            var face = strip.face(layout,index+i);
            if (face.image()>0) {
                String url = module.signImage(face.image());
                if (!url.isEmpty()) {
                    DisplayTextureManager.renderRegion(pose,buffers,url,x,x+w,z0,z1,0,1,v0,v1,lit,light,overlay);
                    continue;
                }
            }
            var location = texture(new Key(layout,face,pixels,rows,SignPainter.revision()));
            DisplayTextureManager.renderTexture(pose,buffers,location,x,x+w,z0,z1,0,1,v0,v1,lit,light,overlay);
        }
    }
}

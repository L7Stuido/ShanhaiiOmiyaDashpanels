package com.shanhaii.omiyadashpanels.instrument.client;

import net.minecraft.resources.ResourceLocation;
import java.util.List;

final class Geometry {
    public enum AlphaMode {
        OPAQUE,
        CUTOUT,
        TRANSLUCENT
    }

    public record Material(
            ResourceLocation color,
            ResourceLocation normal,
            ResourceLocation specular,
            AlphaMode mode,
            int width,
            int height,
            java.nio.ByteBuffer alpha,
            boolean clamp,
            boolean doubleSided) {
        public Material(ResourceLocation color, ResourceLocation normal, ResourceLocation specular,
                        AlphaMode mode, int width, int height, java.nio.ByteBuffer alpha, boolean clamp) {
            this(color, normal, specular, mode, width, height, alpha, clamp, false);
        }

        public Material {
            if (alpha != null) alpha = alpha.asReadOnlyBuffer();
        }

        @Override
        public java.nio.ByteBuffer alpha() {
            return alpha == null ? null : alpha.asReadOnlyBuffer();
        }

        public int opacity(float u, float v) {
            if (alpha == null) return 255;
            int x = (int) Math.floor(u * width), y = (int) Math.floor(v * height);
            x = clamp ? Math.clamp(x, 0, width - 1) : Math.floorMod(x, width);
            y = clamp ? Math.clamp(y, 0, height - 1) : Math.floorMod(y, height);
            return alpha.get(y * width + x) & 255;
        }
    }

    public record Vertex(float x, float y, float z, float u, float v) {}

    public record Face(
            Material material,
            Vertex a,
            Vertex b,
            Vertex c,
            Vertex d,
            float nx,
            float ny,
            float nz) {}

    public record Mesh(List<Face> faces) {
        public Mesh {
            faces = List.copyOf(faces);
        }
    }
}

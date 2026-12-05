package com.shanhaii.sableprecision.mixin;

import java.io.IOException;
import java.nio.file.Path;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "dev.ryanhcode.sable.physics.impl.rapier.Rapier3D", remap = false)
abstract class RapierLibraryMixin {
    @Shadow @Final private static Path NATIVE_DIR;
    @Shadow @Final private static String NATIVE_NAME;

    @Inject(method = "loadLibrary", at = @At("HEAD"), cancellable = true)
    private static void sablePrecision$load(CallbackInfo callback) throws IOException {
        var logger = org.slf4j.LoggerFactory.getLogger("SablePrecision");
        if (!NATIVE_NAME.equals("sable_rapier_x86_64_windows.dll") &&
                !NATIVE_NAME.equals("sable_rapier_x86_64_linux.so")) {
            logger.warn("Sable Precision 1.0.0 has no native for {}", NATIVE_NAME);
            return;
        }
        Path library = com.shanhaii.sableprecision.PrecisionResources.library(NATIVE_DIR, NATIVE_NAME);
        System.load(library.toAbsolutePath().toString());
        logger.info("Sable Precision 1.0.0 active: {}", NATIVE_NAME);
        callback.cancel();
    }
}

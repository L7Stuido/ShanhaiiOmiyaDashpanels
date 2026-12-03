package com.shanhaii.dashpanels.reverser.mixin;

import dev.ryanhcode.sable.sublevel.storage.region.SubLevelStorageFile;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

/** Sable 2.0.6 supplies the same sidecar directory to its chunk index and train stores. */
@Mixin(value = SubLevelStorageFile.class, remap = false)
public abstract class MixinSubLevelStorageFile {
    @Unique private static final Pattern reverser$storeName =
            Pattern.compile("(r\\.-?\\d+\\.-?\\d+)(?:\\.(\\d+)\\.slvls|\\.slvlr)");
    @Shadow @Final @Mutable private Path externalFileDir;
    @Unique private Path reverser$legacyDir;

    @Inject(method = "<init>(Ljava/nio/file/Path;Ljava/nio/file/Path;I)V", at = @At("RETURN"))
    private void reverser$separateStores(Path file, Path dir, int sectorSize, CallbackInfo ci) {
        var name = reverser$storeName.matcher(file.getFileName().toString());
        if (!name.matches() || !dir.equals(file.resolveSibling(name.group(1) + ".r"))) return;
        reverser$legacyDir = dir;
        String page = name.group(2);
        externalFileDir = file.resolveSibling(name.group(1) + (page == null ? ".holding" : "." + page + ".s"));
    }

    @Inject(method = "writeToExternalFile", at = @At("HEAD"))
    private void reverser$createOwnedDirectory(ByteBuffer data, CallbackInfoReturnable<Path> cir) throws IOException {
        if (reverser$legacyDir != null) Files.createDirectories(externalFileDir);
    }

    // Older worlds keep their existing sidecars. A read never moves or deletes the shared copy.
    @Inject(method = "createExternalSubLevelInputStream", at = @At("HEAD"), cancellable = true)
    private void reverser$readLegacySidecar(int index, CallbackInfoReturnable<InputStream> cir) throws IOException {
        if (reverser$legacyDir == null) return;
        String name = index + ".slvl";
        Path legacy = reverser$legacyDir.resolve(name);
        if (Files.notExists(externalFileDir.resolve(name)) && Files.isRegularFile(legacy))
            cir.setReturnValue(Files.newInputStream(legacy));
    }
}

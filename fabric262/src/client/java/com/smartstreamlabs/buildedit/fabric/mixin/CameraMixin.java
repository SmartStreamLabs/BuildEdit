package com.smartstreamlabs.buildedit.fabric.mixin;

import com.smartstreamlabs.buildedit.client.render.ClientCollapseEffects;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
abstract class CameraMixin {
    @Shadow private float xRot;
    @Shadow private float yRot;
    @Shadow protected abstract void setRotation(float yaw, float pitch);

    @Inject(method = "update", at = @At("TAIL"))
    private void buildedit$cameraShake(DeltaTracker deltaTracker, CallbackInfo callback) {
        float yaw = ClientCollapseEffects.cameraYawOffset();
        float pitch = ClientCollapseEffects.cameraPitchOffset();
        if (yaw != 0F || pitch != 0F) setRotation(yRot + yaw, xRot + pitch);
    }
}

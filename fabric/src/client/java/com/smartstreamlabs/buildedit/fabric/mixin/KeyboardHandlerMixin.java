package com.smartstreamlabs.buildedit.fabric.mixin;

import com.smartstreamlabs.buildedit.client.render.PreviewControlsHud;
import com.smartstreamlabs.buildedit.client.render.PreviewPlacementControls;
import net.minecraft.client.KeyboardHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardHandler.class)
abstract class KeyboardHandlerMixin {
    @Inject(method = "keyPress", at = @At("HEAD"))
    private void buildedit$keyPress(long window, int key, int scanCode, int action, int modifiers,
                                    CallbackInfo callback) {
        PreviewPlacementControls.onKey(key, action);
        PreviewControlsHud.onKey(key, action);
    }
}

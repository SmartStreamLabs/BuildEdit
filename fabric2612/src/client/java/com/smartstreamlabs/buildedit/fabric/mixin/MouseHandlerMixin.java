package com.smartstreamlabs.buildedit.fabric.mixin;

import com.smartstreamlabs.buildedit.client.render.PreviewPlacementControls;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
abstract class MouseHandlerMixin {
    @Inject(method = "onButton", at = @At("HEAD"), cancellable = true)
    private void buildedit$mouseButton(long window, MouseButtonInfo buttonInfo, int action, CallbackInfo callback) {
        if (PreviewPlacementControls.onMouseButton(buttonInfo.button(), action)) callback.cancel();
    }

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void buildedit$mouseScroll(long window, double horizontal, double vertical, CallbackInfo callback) {
        if (PreviewPlacementControls.onMouseScroll(vertical)) callback.cancel();
    }
}

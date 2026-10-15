package com.smartstreamlabs.buildedit.client.preview;

import com.smartstreamlabs.buildedit.item.BuildEditItems;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.KeyEvent;

/** Keeps a received preview cached while deciding whether its owner is actively holding the BuildEdit tool. */
public final class PreviewToolGate {
    private PreviewToolGate() {
    }

    public static boolean isHoldingSelectionAxe() {
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player != null && BuildEditItems.isHeldBy(minecraft.player);
    }
}

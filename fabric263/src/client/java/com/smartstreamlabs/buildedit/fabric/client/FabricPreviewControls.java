package com.smartstreamlabs.buildedit.fabric.client;

import com.smartstreamlabs.buildedit.client.preview.ClientPreviewState;
import com.smartstreamlabs.buildedit.network.PreviewControlAction;
import com.smartstreamlabs.buildedit.network.PreviewControlPayload;
import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.world.phys.Vec3;

public final class FabricPreviewControls {
    private static boolean lastW;
    private static boolean lastA;
    private static boolean lastS;
    private static boolean lastD;
    private static boolean lastR;
    private static boolean lastEnter;
    private static boolean lastEsc;
    private static boolean lastF3B;

    private FabricPreviewControls() {
    }

    public static void tick(Minecraft minecraft) {
        if (minecraft.player == null || minecraft.gui.screen() != null || ClientPreviewState.snapshot() == null) {
            resetKeys();
            return;
        }

        long window = minecraft.getWindow().handle();
        boolean f3b = down(window, InputConstants.KEY_F3) && down(window, InputConstants.KEY_B);
        if (f3b && !lastF3B) {
            FabricPreviewHud.toggleDebug();
        }
        lastF3B = f3b;

        boolean focused = down(window, InputConstants.KEY_LALT);
        if (!focused) {
            pollCommandKeys(window);
            lastW = lastA = lastS = lastD = false;
            return;
        }

        pollMovement(window, minecraft);
        pollCommandKeys(window);
    }

    private static void pollMovement(long window, Minecraft minecraft) {
        boolean w = down(window, InputConstants.KEY_W);
        boolean a = down(window, InputConstants.KEY_A);
        boolean s = down(window, InputConstants.KEY_S);
        boolean d = down(window, InputConstants.KEY_D);
        int step = step(window);
        if (w && !lastW) {
            moveRelative(minecraft, step);
        }
        if (s && !lastS) {
            moveRelative(minecraft, -step);
        }
        if (a && !lastA) {
            strafeRelative(minecraft, -step);
        }
        if (d && !lastD) {
            strafeRelative(minecraft, step);
        }
        lastW = w;
        lastA = a;
        lastS = s;
        lastD = d;
    }

    private static void pollCommandKeys(long window) {
        boolean r = down(window, InputConstants.KEY_R);
        boolean enter = down(window, InputConstants.KEY_RETURN) || down(window, InputConstants.KEY_NUMPADENTER);
        boolean esc = down(window, InputConstants.KEY_ESCAPE);
        if (r && !lastR) {
            sendAction(PreviewControlAction.ROTATE_90);
        }
        if (enter && !lastEnter) {
            sendAction(PreviewControlAction.CONFIRM);
        }
        if (esc && !lastEsc) {
            sendAction(PreviewControlAction.CANCEL);
        }
        lastR = r;
        lastEnter = enter;
        lastEsc = esc;
    }

    private static void moveRelative(Minecraft minecraft, int amount) {
        Vec3 forward = horizontalLookVector(minecraft);
        sendHorizontal(forward.scale(amount));
    }

    private static void strafeRelative(Minecraft minecraft, int amount) {
        Vec3 forward = horizontalLookVector(minecraft);
        Vec3 right = new Vec3(-forward.z, 0.0D, forward.x);
        sendHorizontal(right.scale(amount));
    }

    private static Vec3 horizontalLookVector(Minecraft minecraft) {
        Vec3 look = minecraft.player.getLookAngle();
        Vec3 horizontal = new Vec3(look.x, 0.0D, look.z);
        if (horizontal.lengthSqr() < 1.0E-4D) {
            return new Vec3(0.0D, 0.0D, 1.0D);
        }
        return horizontal.normalize();
    }

    private static void sendHorizontal(Vec3 vector) {
        int x = (int) Math.round(vector.x);
        int z = (int) Math.round(vector.z);
        if (x != 0 || z != 0) {
            BuildEditNetworking.sendControl(new PreviewControlPayload(PreviewControlAction.MOVE_HORIZONTAL, x, 0, z));
        }
    }

    private static void sendAction(PreviewControlAction action) {
        BuildEditNetworking.sendControl(new PreviewControlPayload(action, 0, 0, 0));
    }

    private static int step(long window) {
        if (down(window, InputConstants.KEY_LSHIFT) || down(window, InputConstants.KEY_RSHIFT)) {
            return 5;
        }
        return 1;
    }

    private static boolean down(long window, int key) {
        return InputConstants.isKeyDown(key);
    }

    private static void resetKeys() {
        lastW = false;
        lastA = false;
        lastS = false;
        lastD = false;
        lastR = false;
        lastEnter = false;
        lastEsc = false;
        lastF3B = false;
    }
}

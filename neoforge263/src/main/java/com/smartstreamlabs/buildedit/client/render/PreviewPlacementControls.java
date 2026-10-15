package com.smartstreamlabs.buildedit.client.render;

import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.client.preview.ClientPreviewState;
import com.smartstreamlabs.buildedit.client.preview.PreviewToolGate;
import com.smartstreamlabs.buildedit.config.BuildEditConfig;
import com.smartstreamlabs.buildedit.network.PreviewControlAction;
import com.smartstreamlabs.buildedit.network.PreviewControlPayload;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.Direction;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import org.joml.Vector3fc;

import java.util.ArrayList;
import java.util.List;

@EventBusSubscriber(modid = BuildEdit.MOD_ID, value = Dist.CLIENT)
public final class PreviewPlacementControls {
    private static final int CYAN = 0xFF24E8FF;
    private static final int CYAN_SOFT = 0xAA24E8FF;
    private static final int CYAN_DARK = 0x88135C66;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int ACTIVE = 0xFFE9FDFF;
    private static final int WARNING = 0xFFFFE17A;
    private static final double AXIS_HOVER_DISTANCE = 18.0D;
    private static final double MIN_GIZMO_LENGTH = 7.0D;
    private static final double MAX_GIZMO_LENGTH = 72.0D;
    private static final int HELD_MOVE_START_DELAY_TICKS = 4;
    private static final int HELD_MOVE_INTERVAL_TICKS = 2;

    private static final List<ToolbarButton> toolbarButtons = new ArrayList<>();
    private static Tool activeTool = Tool.MOVE;
    private static Axis hoveredAxis = Axis.NONE;
    private static Axis draggingAxis = Axis.NONE;
    private static ToolbarAction hoveredToolbarAction;
    private static ProjectedGizmo projectedGizmo = ProjectedGizmo.EMPTY;
    private static boolean focused;
    private static boolean releasedMouse;
    private static boolean fixedToolbarMouseReleased;
    private static float lockedYaw;
    private static float lockedPitch;
    private static Vec3 dragStartWorldPos;
    private static double dragPlaneY;
    private static double dragStartAxisValue;
    private static int sentAxisBlocks;
    private static double currentOffset;
    private static double snappedOffset;
    private static double wheelRemainder;
    private static int heldForwardDirection;
    private static int heldForwardTicks;
    private static int heldStrafeDirection;
    private static int heldStrafeTicks;

    private PreviewPlacementControls() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientPreviewState.Snapshot snapshot = ClientPreviewState.snapshot();
        updateFixedToolbarMouse(minecraft, snapshot);
        boolean shouldFocus = snapshot != null
                && !isFixedWorldOperation(snapshot)
                && PreviewToolGate.isHoldingSelectionAxe()
                && minecraft.gui.screen() == null
                && minecraft.player != null
                && isKeyDown(minecraft, InputConstants.KEY_LALT);

        if (shouldFocus != focused) {
            setFocused(minecraft, shouldFocus);
        }

        if (!focused || snapshot == null || isFixedWorldOperation(snapshot)) {
            hoveredAxis = Axis.NONE;
            hoveredToolbarAction = null;
            resetDrag();
            resetHeldMovement();
            return;
        }

        double mouseX = guiMouseX(minecraft);
        double mouseY = guiMouseY(minecraft);
        hoveredToolbarAction = toolbarActionAt(mouseX, mouseY);
        if (draggingAxis == Axis.NONE) {
            hoveredAxis = activeTool == Tool.MOVE && hoveredToolbarAction == null
                    ? projectedGizmo.hoveredAxis(mouseX, mouseY)
                    : Axis.NONE;
        } else {
            dragSelectedAxis(minecraft, mouseX, mouseY);
        }

        minecraft.player.setYRot(lockedYaw);
        minecraft.player.setXRot(lockedPitch);

        processHeldMovement(minecraft);
    }

    @SubscribeEvent
    public static void onMouseButton(InputEvent.MouseButton.Pre event) {
        ClientPreviewState.Snapshot snapshot = ClientPreviewState.snapshot();
        boolean fixedOperation = isFixedWorldOperation(snapshot);
        if ((!focused && !fixedOperation) || !PreviewToolGate.isHoldingSelectionAxe()
                || Minecraft.getInstance().gui.screen() != null) {
            return;
        }
        if (event.getButton() != InputConstants.MOUSE_BUTTON_LEFT) {
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        double mouseX = guiMouseX(minecraft);
        double mouseY = guiMouseY(minecraft);

        if (event.getAction() == InputConstants.PRESS) {
            ToolbarAction toolbarAction = toolbarActionAt(mouseX, mouseY);
            if (toolbarAction != null) {
                activateToolbar(toolbarAction);
                event.setCanceled(true);
                return;
            }

            Axis axis = projectedGizmo.hoveredAxis(mouseX, mouseY);
            if (activeTool == Tool.MOVE && axis.isDraggable()) {
                beginAxisDrag(minecraft, axis, mouseX, mouseY);
                event.setCanceled(true);
            }
        } else if (event.getAction() == InputConstants.RELEASE) {
            if (draggingAxis != Axis.NONE) {
                resetDrag();
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent
    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        if (!focused || !PreviewToolGate.isHoldingSelectionAxe() || Minecraft.getInstance().gui.screen() != null
                || ClientPreviewState.snapshot() == null || isFixedWorldOperation(ClientPreviewState.snapshot())) {
            return;
        }

        double direction = Math.signum(event.getScrollDeltaY());
        if (direction == 0.0D) {
            return;
        }

        Minecraft minecraft = Minecraft.getInstance();
        double amount = direction * scrollStep(minecraft);
        wheelRemainder += amount;
        int blocks = wholeBlocks(wheelRemainder);
        if (blocks != 0) {
            wheelRemainder -= blocks;
            hoveredAxis = Axis.Y;
            currentOffset += blocks;
            snappedOffset = currentOffset;
            sendMoveDelta(0, blocks, 0);
        }
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onKey(InputEvent.Key event) {
        if (!PreviewToolGate.isHoldingSelectionAxe() || event.getAction() != InputConstants.PRESS) {
            return;
        }

        ClientPreviewState.Snapshot snapshot = ClientPreviewState.snapshot();
        if (snapshot == null) return;
        if (isFixedWorldOperation(snapshot)) {
            if (event.getKey() == InputConstants.KEY_RETURN || event.getKey() == InputConstants.KEY_NUMPADENTER) {
                sendAction(PreviewControlAction.CONFIRM);
            } else if (event.getKey() == InputConstants.KEY_ESCAPE) {
                sendAction(PreviewControlAction.CANCEL);
            }
            return;
        }
        if (!focused) return;

        switch (event.getKey()) {
            case InputConstants.KEY_W, InputConstants.KEY_UP -> moveRelativeToView(1);
            case InputConstants.KEY_S, InputConstants.KEY_DOWN -> moveRelativeToView(-1);
            case InputConstants.KEY_A, InputConstants.KEY_LEFT -> strafeRelativeToView(-1);
            case InputConstants.KEY_D, InputConstants.KEY_RIGHT -> strafeRelativeToView(1);
            case InputConstants.KEY_R -> {
                activeTool = Tool.ROTATE;
                sendAction(PreviewControlAction.ROTATE_90);
            }
            case InputConstants.KEY_X -> {
                activeTool = Tool.MIRROR;
                sendAction(PreviewControlAction.MIRROR_X);
            }
            case InputConstants.KEY_Z -> {
                activeTool = Tool.MIRROR;
                sendAction(PreviewControlAction.MIRROR_Z);
            }
            case InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> sendAction(PreviewControlAction.CONFIRM);
            case InputConstants.KEY_ESCAPE -> sendAction(PreviewControlAction.CANCEL);
            default -> {
            }
        }
    }

    private static void moveRelativeToView(int direction) {
        Minecraft minecraft = Minecraft.getInstance();
        int step = keyboardStep(minecraft);
        Vec3 forward = horizontalLookVector(minecraft);
        sendHorizontalMove(forward.scale(direction * step));
        currentOffset += direction * step;
        snappedOffset = currentOffset;
    }

    private static void processHeldMovement(Minecraft minecraft) {
        boolean forward = isKeyDown(minecraft, InputConstants.KEY_W) || isKeyDown(minecraft, InputConstants.KEY_UP);
        boolean backward = isKeyDown(minecraft, InputConstants.KEY_S) || isKeyDown(minecraft, InputConstants.KEY_DOWN);
        processHeldMovement(minecraft, forward == backward ? 0 : forward ? 1 : -1, true);

        boolean left = isKeyDown(minecraft, InputConstants.KEY_A) || isKeyDown(minecraft, InputConstants.KEY_LEFT);
        boolean right = isKeyDown(minecraft, InputConstants.KEY_D) || isKeyDown(minecraft, InputConstants.KEY_RIGHT);
        processHeldMovement(minecraft, left == right ? 0 : right ? 1 : -1, false);
    }

    private static void processHeldMovement(Minecraft minecraft, int direction, boolean forward) {
        int previousDirection = forward ? heldForwardDirection : heldStrafeDirection;
        int ticks = forward ? heldForwardTicks : heldStrafeTicks;
        if (direction == 0) {
            if (forward) {
                heldForwardDirection = 0;
                heldForwardTicks = 0;
            } else {
                heldStrafeDirection = 0;
                heldStrafeTicks = 0;
            }
            return;
        }
        if (direction != previousDirection) {
            if (forward) {
                heldForwardDirection = direction;
                heldForwardTicks = 0;
            } else {
                heldStrafeDirection = direction;
                heldStrafeTicks = 0;
            }
            return;
        }

        ticks++;
        if (forward) {
            heldForwardTicks = ticks;
        } else {
            heldStrafeTicks = ticks;
        }
        if (ticks >= HELD_MOVE_START_DELAY_TICKS
                && (ticks - HELD_MOVE_START_DELAY_TICKS) % HELD_MOVE_INTERVAL_TICKS == 0) {
            if (forward) {
                moveRelativeToView(direction);
            } else {
                strafeRelativeToView(direction);
            }
        }
    }

    private static void strafeRelativeToView(int direction) {
        Minecraft minecraft = Minecraft.getInstance();
        int step = keyboardStep(minecraft);
        Vec3 forward = horizontalLookVector(minecraft);
        Vec3 right = new Vec3(-forward.z, 0.0D, forward.x);
        sendHorizontalMove(right.scale(direction * step));
        currentOffset += direction * step;
        snappedOffset = currentOffset;
    }

    private static int keyboardStep(Minecraft minecraft) {
        if (isKeyDown(minecraft, InputConstants.KEY_LSHIFT) || isKeyDown(minecraft, InputConstants.KEY_RSHIFT)) {
            return 5;
        }
        return 1;
    }

    private static Vec3 horizontalLookVector(Minecraft minecraft) {
        Direction direction = minecraft.player == null ? Direction.NORTH : minecraft.player.getDirection();
        return switch (direction) {
            case SOUTH -> new Vec3(0.0D, 0.0D, 1.0D);
            case WEST -> new Vec3(-1.0D, 0.0D, 0.0D);
            case EAST -> new Vec3(1.0D, 0.0D, 0.0D);
            default -> new Vec3(0.0D, 0.0D, -1.0D);
        };
    }

    private static void sendHorizontalMove(Vec3 movement) {
        int x = Math.abs(movement.x) >= Math.abs(movement.z) ? (int) Math.signum(movement.x) : 0;
        int z = Math.abs(movement.z) > Math.abs(movement.x) ? (int) Math.signum(movement.z) : 0;
        int length = (int) Math.round(Math.max(Math.abs(movement.x), Math.abs(movement.z)));
        if (length <= 0 || x == 0 && z == 0) {
            return;
        }
        BuildEditNetworking.sendControl(PreviewControlPayload.horizontalMove(x * length, z * length));
    }

    @SubscribeEvent
    public static void onMovementInput(MovementInputUpdateEvent event) {
        if (!focused) {
            return;
        }

        event.getInput().keyPresses = Input.EMPTY;
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (!focused) {
            return;
        }

        event.setYaw(lockedYaw);
        event.setPitch(lockedPitch);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderLevel(RenderLevelStageEvent.AfterLevel event) {
        if (event.getPoseStack() == null) {
            return;
        }

        ClientPreviewState.Snapshot snapshot = ClientPreviewState.snapshot();
        Minecraft minecraft = Minecraft.getInstance();
        if (snapshot == null || !PreviewToolGate.isHoldingSelectionAxe()
                || minecraft.player == null || minecraft.level == null) {
            projectedGizmo = ProjectedGizmo.EMPTY;
            return;
        }
        if (isFixedWorldOperation(snapshot)) {
            projectedGizmo = ProjectedGizmo.EMPTY;
            return;
        }

        Camera camera = minecraft.gameRenderer.mainCamera();
        Vec3 cameraPosition = camera.position();
        BlockPos anchor = snapshot.anchor();
        CachedControlGeometry geometry = controlGeometry(snapshot, cameraPosition, anchor);
        if (!withinRenderDistance(minecraft, snapshot, geometry)) {
            projectedGizmo = ProjectedGizmo.EMPTY;
            return;
        }

        PoseStack poseStack = event.getPoseStack();

        poseStack.pushPose();
        poseStack.translate(anchor.getX() - cameraPosition.x, anchor.getY() - cameraPosition.y, anchor.getZ() - cameraPosition.z);

        projectedGizmo = ProjectedGizmo.project(minecraft, anchor, geometry);

        ClientImmediateBuffer buffers = new ClientImmediateBuffer(event.getModelViewMatrix());
        try {
            VertexConsumer lines = buffers.getBuffer(RenderTypes.lines());
            renderPlacementCorner(poseStack, lines, geometry);
            renderAxes(poseStack, lines, geometry);
            renderRotationIndicator(poseStack, lines, geometry);
            buffers.endBatch(RenderTypes.lines());
        } finally {
        }

        poseStack.popPose();
    }

    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Post event) {
        ClientPreviewState.Snapshot snapshot = ClientPreviewState.snapshot();
        Minecraft minecraft = Minecraft.getInstance();
        if (snapshot == null || !PreviewToolGate.isHoldingSelectionAxe()
                || minecraft.gui.hud.isHidden() || minecraft.gui.screen() != null) {
            toolbarButtons.clear();
            return;
        }

        Font font = minecraft.font;
        renderToolbar(event.getGuiGraphics(), minecraft.getWindow(), font, snapshot);
    }

    public static boolean isFocused() {
        return focused;
    }

    public static String controlStatus() {
        if (focused && draggingAxis != Axis.NONE) {
            return "Dragging " + draggingAxis.label + " axis";
        }
        if (focused && hoveredAxis != Axis.NONE) {
            return "Ready: " + hoveredAxis.label + " axis";
        }
        return focused ? "Focus active" : "Hold LEFT ALT to Focus";
    }

    public static DebugInfo debugInfo() {
        Axis selectedAxis = draggingAxis != Axis.NONE ? draggingAxis : hoveredAxis;
        return new DebugInfo(selectedAxis == Axis.NONE ? "NONE" : selectedAxis.label,
                dragStartWorldPos == null ? "-" : String.format("%.2f, %.2f, %.2f",
                        dragStartWorldPos.x, dragStartWorldPos.y, dragStartWorldPos.z),
                String.format("%.2f", currentOffset),
                String.format("%.2f", snappedOffset));
    }

    private static boolean isFixedWorldOperation(ClientPreviewState.Snapshot snapshot) {
        return snapshot != null && snapshot.operationType().fixedWorldCoordinates();
    }

    /** Fixed terrain operations have buttons but no gizmo, so they need a temporary free cursor. */
    private static void updateFixedToolbarMouse(Minecraft minecraft, ClientPreviewState.Snapshot snapshot) {
        boolean needsToolbarMouse = isFixedWorldOperation(snapshot)
                && PreviewToolGate.isHoldingSelectionAxe() && minecraft.gui.screen() == null;
        if (needsToolbarMouse && (!fixedToolbarMouseReleased || minecraft.mouseHandler.isMouseGrabbed())) {
            if (minecraft.mouseHandler.isMouseGrabbed()) minecraft.mouseHandler.releaseMouse();
            fixedToolbarMouseReleased = true;
            return;
        }
        if (!needsToolbarMouse && fixedToolbarMouseReleased) {
            if (minecraft.gui.screen() == null && !minecraft.mouseHandler.isMouseGrabbed()) minecraft.mouseHandler.grabMouse();
            fixedToolbarMouseReleased = false;
        }
    }

    private static void beginAxisDrag(Minecraft minecraft, Axis axis, double mouseX, double mouseY) {
        ClientPreviewState.Snapshot snapshot = ClientPreviewState.snapshot();
        if (snapshot == null) {
            return;
        }
        dragPlaneY = snapshot.anchor().getY();
        Vec3 hit = raycastMouseToHorizontalPlane(minecraft, mouseX, mouseY, dragPlaneY);
        if (hit == null) {
            return;
        }

        draggingAxis = axis;
        hoveredAxis = axis;
        dragStartWorldPos = hit;
        dragStartAxisValue = axis == Axis.X ? hit.x : hit.z;
        sentAxisBlocks = 0;
        currentOffset = 0.0D;
        snappedOffset = 0.0D;
    }

    private static void dragSelectedAxis(Minecraft minecraft, double mouseX, double mouseY) {
        Axis axis = draggingAxis;
        if (!axis.isDraggable()) {
            return;
        }

        Vec3 hit = raycastMouseToHorizontalPlane(minecraft, mouseX, mouseY, dragPlaneY);
        if (hit == null) {
            return;
        }

        double axisValue = axis == Axis.X ? hit.x : hit.z;
        currentOffset = axisValue - dragStartAxisValue;
        double step = movementStep(minecraft);
        snappedOffset = Math.round(currentOffset / step) * step;
        int blockOffset = (int) Math.round(snappedOffset);
        int delta = blockOffset - sentAxisBlocks;
        if (delta != 0) {
            sentAxisBlocks = blockOffset;
            sendMoveDelta(axis == Axis.X ? delta : 0, 0, axis == Axis.Z ? delta : 0);
        }
    }

    private static int wholeBlocks(double value) {
        if (value >= 1.0D) {
            return (int) Math.floor(value);
        }
        if (value <= -1.0D) {
            return (int) Math.ceil(value);
        }
        return 0;
    }

    private static double movementStep(Minecraft minecraft) {
        if (isKeyDown(minecraft, InputConstants.KEY_LSHIFT) || isKeyDown(minecraft, InputConstants.KEY_RSHIFT)) {
            return 5.0D;
        }
        if (isKeyDown(minecraft, InputConstants.KEY_LCONTROL) || isKeyDown(minecraft, InputConstants.KEY_RCONTROL)) {
            return 0.25D;
        }
        return 1.0D;
    }

    private static double scrollStep(Minecraft minecraft) {
        if (isKeyDown(minecraft, InputConstants.KEY_LSHIFT) || isKeyDown(minecraft, InputConstants.KEY_RSHIFT)) {
            return 4.0D;
        }
        if (isKeyDown(minecraft, InputConstants.KEY_LCONTROL) || isKeyDown(minecraft, InputConstants.KEY_RCONTROL)) {
            return 0.25D;
        }
        return 1.0D;
    }

    private static Vec3 raycastMouseToHorizontalPlane(Minecraft minecraft, double mouseX, double mouseY, double planeY) {
        Camera camera = minecraft.gameRenderer.mainCamera();
        Vec3 origin = camera.position();
        Vec3 direction = mouseRayDirection(minecraft, camera, mouseX, mouseY);
        if (Math.abs(direction.y) < 1.0E-5D) {
            return null;
        }

        double distance = (planeY - origin.y) / direction.y;
        if (distance < 0.0D) {
            return null;
        }
        return origin.add(direction.scale(distance));
    }

    private static Vec3 mouseRayDirection(Minecraft minecraft, Camera camera, double mouseX, double mouseY) {
        Window window = minecraft.getWindow();
        double width = Math.max(1.0D, window.getGuiScaledWidth());
        double height = Math.max(1.0D, window.getGuiScaledHeight());
        double ndcX = (mouseX / width) * 2.0D - 1.0D;
        double ndcY = 1.0D - (mouseY / height) * 2.0D;
        double fov = Math.toRadians(minecraft.options.fov().get());
        double scale = Math.tan(fov * 0.5D);
        double aspect = width / height;

        Vec3 look = vec(camera.forwardVector());
        Vec3 right = vec(camera.leftVector()).scale(-1.0D);
        Vec3 up = vec(camera.upVector());
        return look.add(right.scale(ndcX * aspect * scale))
                .add(up.scale(ndcY * scale))
                .normalize();
    }

    private static Vec3 vec(Vector3fc vector) {
        return new Vec3(vector.x(), vector.y(), vector.z());
    }

    private static void renderAxes(PoseStack poseStack, VertexConsumer lines, CachedControlGeometry geometry) {
        PoseStack.Pose pose = poseStack.last();
        drawAxis(poseStack, lines, pose, geometry, geometry.origin, geometry.xEnd, Axis.X);
        drawAxis(poseStack, lines, pose, geometry, geometry.origin, geometry.yEnd, Axis.Y);
        drawAxis(poseStack, lines, pose, geometry, geometry.origin, geometry.zEnd, Axis.Z);
    }

    private static void renderPlacementCorner(PoseStack poseStack, VertexConsumer lines, CachedControlGeometry geometry) {
        PoseStack.Pose pose = poseStack.last();
        int color = focused ? CYAN_SOFT : CYAN_DARK;
        thickLine(lines, pose, geometry.boundsCorner, geometry.origin, color, Axis.Y, 2, 0.025D);
        renderLineBox(poseStack, lines, geometry.cornerHandle,
                0.08F, 0.72F, 0.8F, focused ? 0.78F : 0.42F);
    }

    private static void drawAxis(PoseStack poseStack, VertexConsumer lines, PoseStack.Pose pose,
                                 CachedControlGeometry geometry,
                                 Vec3 origin, Vec3 end, Axis axis) {
        boolean selected = draggingAxis == axis || hoveredAxis == axis;
        int color = selected ? ACTIVE : axis.color;
        int passes = selected ? geometry.linePasses + 2 : geometry.linePasses;
        thickLine(lines, pose, origin, end, color, axis, passes, geometry.lineSpacing);

        double size = selected ? geometry.handleSize * 1.35D : geometry.handleSize;
        AABB handle = new AABB(end.x - size, end.y - size, end.z - size,
                end.x + size, end.y + size, end.z + size);
        float[] rgba = rgba(color);
        renderLineBox(poseStack, lines, handle, rgba[0], rgba[1], rgba[2], focused ? 1.0F : 0.72F);
        if (selected) {
            double inner = Math.max(0.08D, size * 0.58D);
            AABB innerHandle = new AABB(end.x - inner, end.y - inner, end.z - inner,
                    end.x + inner, end.y + inner, end.z + inner);
            renderLineBox(poseStack, lines, innerHandle, 1.0F, 1.0F, 1.0F, 1.0F);
        }
    }

    private static void renderLineBox(PoseStack poseStack, VertexConsumer lines, AABB box,
                                      float red, float green, float blue, float alpha) {
        PoseStack.Pose pose = poseStack.last();
        int color = ((Math.round(alpha * 255.0F) & 0xFF) << 24)
                | ((Math.round(red * 255.0F) & 0xFF) << 16)
                | ((Math.round(green * 255.0F) & 0xFF) << 8)
                | (Math.round(blue * 255.0F) & 0xFF);
        line(lines, pose, new Vec3(box.minX, box.minY, box.minZ), new Vec3(box.maxX, box.minY, box.minZ), color);
        line(lines, pose, new Vec3(box.maxX, box.minY, box.minZ), new Vec3(box.maxX, box.minY, box.maxZ), color);
        line(lines, pose, new Vec3(box.maxX, box.minY, box.maxZ), new Vec3(box.minX, box.minY, box.maxZ), color);
        line(lines, pose, new Vec3(box.minX, box.minY, box.maxZ), new Vec3(box.minX, box.minY, box.minZ), color);
        line(lines, pose, new Vec3(box.minX, box.maxY, box.minZ), new Vec3(box.maxX, box.maxY, box.minZ), color);
        line(lines, pose, new Vec3(box.maxX, box.maxY, box.minZ), new Vec3(box.maxX, box.maxY, box.maxZ), color);
        line(lines, pose, new Vec3(box.maxX, box.maxY, box.maxZ), new Vec3(box.minX, box.maxY, box.maxZ), color);
        line(lines, pose, new Vec3(box.minX, box.maxY, box.maxZ), new Vec3(box.minX, box.maxY, box.minZ), color);
        line(lines, pose, new Vec3(box.minX, box.minY, box.minZ), new Vec3(box.minX, box.maxY, box.minZ), color);
        line(lines, pose, new Vec3(box.maxX, box.minY, box.minZ), new Vec3(box.maxX, box.maxY, box.minZ), color);
        line(lines, pose, new Vec3(box.maxX, box.minY, box.maxZ), new Vec3(box.maxX, box.maxY, box.maxZ), color);
        line(lines, pose, new Vec3(box.minX, box.minY, box.maxZ), new Vec3(box.minX, box.maxY, box.maxZ), color);
    }

    private static void renderRotationIndicator(PoseStack poseStack, VertexConsumer lines, CachedControlGeometry geometry) {
        PoseStack.Pose pose = poseStack.last();
        int color = activeTool == Tool.ROTATE ? ACTIVE : CYAN_SOFT;
        int segments = 48;
        double radius = geometry.rotationRadius;
        double y = geometry.origin.y + 0.05D;
        Vec3 previous = null;
        for (int i = 0; i <= segments; i++) {
            double angle = (Math.PI * 2.0D * i) / segments;
            Vec3 point = new Vec3(
                    geometry.origin.x + Math.cos(angle) * radius,
                    y,
                    geometry.origin.z + Math.sin(angle) * radius
            );
            if (previous != null) {
                line(lines, pose, previous, point, color);
            }
            previous = point;
        }

        Vec3 arrowStart = new Vec3(geometry.origin.x + radius, y, geometry.origin.z);
        line(lines, pose, arrowStart, arrowStart.add(-0.45D, 0.0D, -0.25D), color);
        line(lines, pose, arrowStart, arrowStart.add(-0.25D, 0.0D, 0.45D), color);
    }

    private static void thickLine(VertexConsumer consumer, PoseStack.Pose pose, Vec3 start, Vec3 end,
                                  int color, Axis axis, int passes, double spacing) {
        int count = Math.max(1, passes);
        if (count == 1) {
            line(consumer, pose, start, end, color);
            return;
        }

        int radius = count / 2;
        for (int i = -radius; i <= radius; i++) {
            for (int j = -radius; j <= radius; j++) {
                if (Math.abs(i) + Math.abs(j) > radius) {
                    continue;
                }
                Vec3 offset = offsetFor(axis, i * spacing, j * spacing);
                line(consumer, pose, start.add(offset), end.add(offset), color);
            }
        }
    }

    private static Vec3 offsetFor(Axis axis, double a, double b) {
        return switch (axis) {
            case X -> new Vec3(0.0D, a, b);
            case Y -> new Vec3(a, 0.0D, b);
            case Z -> new Vec3(a, b, 0.0D);
            default -> new Vec3(a, b, 0.0D);
        };
    }

    private static void line(VertexConsumer consumer, PoseStack.Pose pose, Vec3 start, Vec3 end, int color) {
        float[] rgba = rgba(color);
        float normalX = (float) (end.x - start.x);
        float normalY = (float) (end.y - start.y);
        float normalZ = (float) (end.z - start.z);
        float length = Math.max(0.001F, (float) Math.sqrt(normalX * normalX + normalY * normalY + normalZ * normalZ));
        normalX /= length;
        normalY /= length;
        normalZ /= length;

        consumer.addVertex(pose.pose(), (float) start.x, (float) start.y, (float) start.z)
                .setColor(rgba[0], rgba[1], rgba[2], focused ? rgba[3] : rgba[3] * 0.7F)
                .setLineWidth(BuildEditConfig.previewLineWidth())
                .setNormal(pose, normalX, normalY, normalZ);
        consumer.addVertex(pose.pose(), (float) end.x, (float) end.y, (float) end.z)
                .setColor(rgba[0], rgba[1], rgba[2], focused ? rgba[3] : rgba[3] * 0.7F)
                .setLineWidth(BuildEditConfig.previewLineWidth())
                .setNormal(pose, normalX, normalY, normalZ);
    }

    private static void renderToolbar(GuiGraphicsExtractor graphics, Window window, Font font, ClientPreviewState.Snapshot snapshot) {
        toolbarButtons.clear();
        int height = 24;
        int gap = 4;
        boolean fixedOperation = isFixedWorldOperation(snapshot);
        String[] labels = fixedOperation ? new String[]{"Confirm", "Cancel"}
                : new String[]{"Move", "Rotate 90", "Mirror X", "Mirror Z", "Undo Last", "Confirm", "Cancel"};
        ToolbarAction[] actions = fixedOperation ? new ToolbarAction[]{ToolbarAction.CONFIRM, ToolbarAction.CANCEL}
                : new ToolbarAction[]{ToolbarAction.MOVE, ToolbarAction.ROTATE, ToolbarAction.MIRROR_X,
                ToolbarAction.MIRROR_Z, ToolbarAction.UNDO_LAST, ToolbarAction.CONFIRM, ToolbarAction.CANCEL};

        int totalWidth = 0;
        int[] widths = new int[labels.length];
        for (int i = 0; i < labels.length; i++) {
            widths[i] = Math.max(54, font.width(labels[i]) + 18);
            totalWidth += widths[i] + (i == labels.length - 1 ? 0 : gap);
        }

        int x = (window.getGuiScaledWidth() - totalWidth) / 2;
        int y = window.getGuiScaledHeight() - height - 16;
        double mouseX = guiMouseX(Minecraft.getInstance());
        double mouseY = guiMouseY(Minecraft.getInstance());

        for (int i = 0; i < labels.length; i++) {
            ToolbarButton button = new ToolbarButton(actions[i], x, y, widths[i], height, labels[i]);
            toolbarButtons.add(button);
            boolean hovered = button.contains(mouseX, mouseY);
            boolean selected = switch (actions[i]) {
                case MOVE -> activeTool == Tool.MOVE;
                case ROTATE -> activeTool == Tool.ROTATE;
                case MIRROR_X, MIRROR_Z -> activeTool == Tool.MIRROR;
                default -> false;
            };

            int background = selected ? 0xAA0F5963 : 0x88051218;
            boolean interactive = focused || fixedOperation;
            if (hovered && interactive) {
                background = 0xCC126D79;
            }
            int border = hovered && interactive ? WHITE : selected ? CYAN : CYAN_SOFT;
            if (actions[i] == ToolbarAction.CANCEL && hovered && interactive) {
                border = WARNING;
            }

            graphics.fill(button.x, button.y, button.x + button.width, button.y + button.height, background);
            renderOutline(graphics, button.x, button.y, button.width, button.height, border);
            int textColor = hovered && interactive ? WHITE : 0xFFD7FBFF;
            graphics.text(font, Component.literal(button.label),
                    button.x + (button.width - font.width(button.label)) / 2,
                    button.y + 8,
                    textColor);
            x += widths[i] + gap;
        }
    }

    private static void renderOutline(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int color) {
        graphics.fill(x, y, x + width, y + 1, color);
        graphics.fill(x, y + height - 1, x + width, y + height, color);
        graphics.fill(x, y, x + 1, y + height, color);
        graphics.fill(x + width - 1, y, x + width, y + height, color);
    }

    private static void activateToolbar(ToolbarAction action) {
        switch (action) {
            case MOVE -> activeTool = Tool.MOVE;
            case ROTATE -> {
                activeTool = Tool.ROTATE;
                sendAction(PreviewControlAction.ROTATE_90);
            }
            case MIRROR_X -> {
                activeTool = Tool.MIRROR;
                sendAction(PreviewControlAction.MIRROR_X);
            }
            case MIRROR_Z -> {
                activeTool = Tool.MIRROR;
                sendAction(PreviewControlAction.MIRROR_Z);
            }
            case CONFIRM -> sendAction(PreviewControlAction.CONFIRM);
            case CANCEL -> sendAction(PreviewControlAction.CANCEL);
            case UNDO_LAST -> sendAction(PreviewControlAction.UNDO_LAST);
        }
    }

    private static CachedControlGeometry controlGeometry(ClientPreviewState.Snapshot snapshot,
                                                         Vec3 cameraPosition,
                                                         BlockPos anchor) {
        double width = Math.max(1.0D, snapshot.size().getX());
        double height = Math.max(1.0D, snapshot.size().getY());
        double depth = Math.max(1.0D, snapshot.size().getZ());
        double largest = Math.max(height, Math.max(width, depth));
        double horizontal = Math.max(width, depth);
        double horizontalLength = clamp(horizontal * 0.24D, MIN_GIZMO_LENGTH, MAX_GIZMO_LENGTH);
        double verticalLength = clamp(height * 0.22D, MIN_GIZMO_LENGTH, MAX_GIZMO_LENGTH);
        double margin = clamp(largest * 0.045D, 2.0D, 10.0D);
        double baseY = clamp(height * 0.08D, 1.25D, 8.0D);
        double localCameraX = cameraPosition.x - anchor.getX();
        double localCameraZ = cameraPosition.z - anchor.getZ();
        int xSign = localCameraX < width / 2.0D ? -1 : 1;
        int zSign = localCameraZ < depth / 2.0D ? -1 : 1;
        double cornerX = xSign < 0 ? 0.0D : width;
        double cornerZ = zSign < 0 ? 0.0D : depth;
        Vec3 origin = new Vec3(cornerX + xSign * margin, baseY, cornerZ + zSign * margin);
        Vec3 boundsCorner = new Vec3(cornerX, Math.min(baseY, height), cornerZ);
        double cornerSize = clamp(largest * 0.008D, 0.28D, 1.35D);
        AABB cornerHandle = new AABB(
                boundsCorner.x - cornerSize, boundsCorner.y - cornerSize, boundsCorner.z - cornerSize,
                boundsCorner.x + cornerSize, boundsCorner.y + cornerSize, boundsCorner.z + cornerSize
        );
        int linePasses = largest >= 128.0D ? 5 : largest >= 64.0D ? 3 : 1;
        double lineSpacing = clamp(largest * 0.0008D, 0.025D, 0.075D);
        double handleSize = clamp(largest * 0.01D, 0.34D, 1.6D);
        return new CachedControlGeometry(
                origin,
                origin.add(xSign * horizontalLength, 0.0D, 0.0D),
                origin.add(0.0D, verticalLength, 0.0D),
                origin.add(0.0D, 0.0D, zSign * horizontalLength),
                Math.max(MIN_GIZMO_LENGTH * 0.55D, Math.min(horizontalLength, verticalLength) * 0.7D),
                boundsCorner,
                cornerHandle,
                handleSize,
                linePasses,
                lineSpacing,
                xSign,
                zSign,
                new Vec3(width / 2.0D, height / 2.0D, depth / 2.0D)
        );
    }

    private static boolean withinRenderDistance(Minecraft minecraft, ClientPreviewState.Snapshot snapshot,
                                                CachedControlGeometry geometry) {
        double distanceLimit = BuildEditConfig.previewMaxRenderDistance();
        Vec3 center = Vec3.atLowerCornerOf(snapshot.anchor()).add(geometry.center);
        double dx = minecraft.player.getX() - center.x;
        double dy = minecraft.player.getY() - center.y;
        double dz = minecraft.player.getZ() - center.z;
        return dx * dx + dy * dy + dz * dz <= distanceLimit * distanceLimit;
    }

    private static void setFocused(Minecraft minecraft, boolean value) {
        focused = value;
        hoveredAxis = Axis.NONE;
        hoveredToolbarAction = null;
        resetDrag();
        wheelRemainder = 0.0D;

        if (value) {
            if (minecraft.player != null) {
                lockedYaw = minecraft.player.getYRot();
                lockedPitch = minecraft.player.getXRot();
            }
            if (minecraft.mouseHandler.isMouseGrabbed()) {
                minecraft.mouseHandler.releaseMouse();
                releasedMouse = true;
            }
            return;
        }

        if (releasedMouse && minecraft.gui.screen() == null && minecraft.isWindowActive()) {
            minecraft.mouseHandler.grabMouse();
        }
        releasedMouse = false;
    }

    private static boolean isKeyDown(Minecraft minecraft, int key) {
        return InputConstants.isKeyDown(key);
    }

    private static void resetDrag() {
        draggingAxis = Axis.NONE;
        dragStartWorldPos = null;
        dragPlaneY = 0.0D;
        dragStartAxisValue = 0.0D;
        sentAxisBlocks = 0;
        currentOffset = 0.0D;
        snappedOffset = 0.0D;
    }

    private static void resetHeldMovement() {
        heldForwardDirection = 0;
        heldForwardTicks = 0;
        heldStrafeDirection = 0;
        heldStrafeTicks = 0;
    }

    private static double guiMouseX(Minecraft minecraft) {
        return minecraft.mouseHandler.xpos() / minecraft.getWindow().getGuiScale();
    }

    private static double guiMouseY(Minecraft minecraft) {
        return minecraft.mouseHandler.ypos() / minecraft.getWindow().getGuiScale();
    }

    private static ToolbarAction toolbarActionAt(double mouseX, double mouseY) {
        for (ToolbarButton button : toolbarButtons) {
            if (button.contains(mouseX, mouseY)) {
                return button.action;
            }
        }
        return null;
    }

    private static void sendMoveDelta(int x, int y, int z) {
        BuildEditNetworking.sendControl(PreviewControlPayload.move(x, y, z));
    }

    private static void sendAction(PreviewControlAction action) {
        BuildEditNetworking.sendControl(PreviewControlPayload.action(action));
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static float[] rgba(int argb) {
        return new float[]{
                ((argb >> 16) & 0xFF) / 255.0F,
                ((argb >> 8) & 0xFF) / 255.0F,
                (argb & 0xFF) / 255.0F,
                ((argb >> 24) & 0xFF) / 255.0F
        };
    }

    private enum Axis {
        NONE("", CYAN),
        X("X", 0xFF39F6FF),
        Y("Y", 0xFFC6FFFF),
        Z("Z", 0xFF3A9BFF);

        private final String label;
        private final int color;

        Axis(String label, int color) {
            this.label = label;
            this.color = color;
        }

        private boolean isDraggable() {
            return this == X || this == Z;
        }
    }

    private enum Tool {
        MOVE,
        ROTATE,
        MIRROR
    }

    private enum ToolbarAction {
        MOVE,
        ROTATE,
        MIRROR_X,
        MIRROR_Z,
        UNDO_LAST,
        CONFIRM,
        CANCEL
    }

    private record CachedControlGeometry(Vec3 origin, Vec3 xEnd, Vec3 yEnd, Vec3 zEnd,
                                         double rotationRadius, Vec3 boundsCorner,
                                         AABB cornerHandle, double handleSize,
                                         int linePasses, double lineSpacing,
                                         int xSign, int zSign, Vec3 center) {
    }

    private record ToolbarButton(ToolbarAction action, int x, int y, int width, int height, String label) {
        private boolean contains(double mouseX, double mouseY) {
            return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
        }
    }

    private record ScreenPoint(double x, double y) {
    }

    public record DebugInfo(String selectedAxisLabel, String dragStartWorldPosLabel,
                            String currentOffsetLabel, String snappedOffsetLabel) {
    }

    private record ProjectedGizmo(ScreenPoint origin, ScreenPoint x, ScreenPoint y, ScreenPoint z,
                                  int xSign, int zSign) {
        private static final ProjectedGizmo EMPTY = new ProjectedGizmo(null, null, null, null, 1, 1);

        private static ProjectedGizmo project(Minecraft minecraft, BlockPos anchor,
                                              CachedControlGeometry geometry) {
            return new ProjectedGizmo(
                    project(minecraft, anchor, geometry.origin),
                    project(minecraft, anchor, geometry.xEnd),
                    project(minecraft, anchor, geometry.yEnd),
                    project(minecraft, anchor, geometry.zEnd),
                    geometry.xSign,
                    geometry.zSign
            );
        }

        private static ScreenPoint project(Minecraft minecraft, BlockPos anchor, Vec3 local) {
            Vec3 screen = minecraft.gameRenderer.projectPointToScreen(Vec3.atLowerCornerOf(anchor).add(local));
            if (!Double.isFinite(screen.x) || !Double.isFinite(screen.y)) {
                return null;
            }
            return new ScreenPoint(screen.x, screen.y);
        }

        private ScreenPoint point(Axis axis) {
            return switch (axis) {
                case X -> x;
                case Y -> y;
                case Z -> z;
                default -> null;
            };
        }

        private Axis hoveredAxis(double mouseX, double mouseY) {
            if (origin == null) {
                return Axis.NONE;
            }

            Axis bestAxis = Axis.NONE;
            double bestDistance = AXIS_HOVER_DISTANCE;
            for (Axis axis : new Axis[]{Axis.X, Axis.Z}) {
                ScreenPoint endpoint = point(axis);
                if (endpoint == null) {
                    continue;
                }
                double distance = distanceToSegment(mouseX, mouseY, origin, endpoint);
                if (distance < bestDistance) {
                    bestDistance = distance;
                    bestAxis = axis;
                }
            }
            return bestAxis;
        }

        private static double distanceToSegment(double mouseX, double mouseY, ScreenPoint start, ScreenPoint end) {
            double dx = end.x - start.x;
            double dy = end.y - start.y;
            double lengthSquared = dx * dx + dy * dy;
            if (lengthSquared <= 0.0001D) {
                double sx = mouseX - start.x;
                double sy = mouseY - start.y;
                return Math.sqrt(sx * sx + sy * sy);
            }

            double t = ((mouseX - start.x) * dx + (mouseY - start.y) * dy) / lengthSquared;
            t = clamp(t, 0.0D, 1.0D);
            double closestX = start.x + t * dx;
            double closestY = start.y + t * dy;
            double px = mouseX - closestX;
            double py = mouseY - closestY;
            return Math.sqrt(px * px + py * py);
        }
    }
}



package com.smartstreamlabs.buildedit.client.menu;

import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.client.config.BuildEditConfigurationScreen;
import com.smartstreamlabs.buildedit.client.folder.BuildEditFolderOpener;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;
import java.util.WeakHashMap;

/** Adds a compact client-side shortcut to the local BuildEdit library. */
@Mod.EventBusSubscriber(modid = BuildEdit.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class BuildEditPauseMenu {
    private static final int BUTTON_SIZE = 20;
    private static final int BUTTON_GAP = 2;
    private static final Map<PauseScreen, Button> FOLDER_BUTTONS = new WeakHashMap<>();
    private static final Map<PauseScreen, Button> CONFIG_BUTTONS = new WeakHashMap<>();

    private BuildEditPauseMenu() {
    }

    @SubscribeEvent
    public static void addFolderButton(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof PauseScreen pauseScreen)) {
            return;
        }

        AbstractWidget optionsButton = findOptionsButton(event);
        if (optionsButton == null) {
            return;
        }

        int x = optionsButton.getX() - BUTTON_SIZE - BUTTON_GAP;
        if (x < BUTTON_GAP) {
            x = optionsButton.getX() + optionsButton.getWidth() + BUTTON_GAP;
        }
        Button folderButton = Button.builder(Component.empty(), ignored -> BuildEditFolderOpener.open())
                .bounds(x, optionsButton.getY(), BUTTON_SIZE, optionsButton.getHeight())
                .build();
        folderButton.setTooltip(Tooltip.create(Component.translatable("buildedit.menu.open_folder")));
        event.addListener(folderButton);
        FOLDER_BUTTONS.put(pauseScreen, folderButton);

        Button configButton = Button.builder(Component.empty(), ignored -> BuildEditConfigurationScreen.open(pauseScreen))
                .bounds(folderButton.getX(), folderButton.getY() + folderButton.getHeight() + BUTTON_GAP,
                        BUTTON_SIZE, folderButton.getHeight())
                .build();
        configButton.setTooltip(Tooltip.create(Component.translatable("buildedit.menu.open_configuration")));
        event.addListener(configButton);
        CONFIG_BUTTONS.put(pauseScreen, configButton);
    }

    @SubscribeEvent
    public static void renderFolderIcon(ScreenEvent.Render.Post event) {
        if (!(event.getScreen() instanceof PauseScreen pauseScreen)) {
            return;
        }
        Button button = FOLDER_BUTTONS.get(pauseScreen);
        if (button == null) {
            return;
        }

        drawFolderIcon(event.getGuiGraphics(), button.getX(), button.getY(), button.isHoveredOrFocused());
        Button configButton = CONFIG_BUTTONS.get(pauseScreen);
        if (configButton != null) {
            event.getGuiGraphics().renderItem(new ItemStack(Items.WOODEN_AXE),
                    configButton.getX() + 2, configButton.getY() + 2);
        }
    }

    private static AbstractWidget findOptionsButton(ScreenEvent.Init.Post event) {
        String optionsText = Component.translatable("menu.options").getString();
        for (GuiEventListener listener : event.getListenersList()) {
            if (listener instanceof AbstractWidget widget && optionsText.equals(widget.getMessage().getString())) {
                return widget;
            }
        }
        return null;
    }

    private static void drawFolderIcon(GuiGraphics graphics, int x, int y, boolean highlighted) {
        int outline = highlighted ? 0xFFFFE7A0 : 0xFFE5BE57;
        int fill = highlighted ? 0xFFFFCF62 : 0xFFC68F31;
        graphics.fill(x + 5, y + 5, x + 12, y + 8, outline);
        graphics.fill(x + 4, y + 7, x + 16, y + 15, outline);
        graphics.fill(x + 5, y + 8, x + 15, y + 14, fill);
    }
}

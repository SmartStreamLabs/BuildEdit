package com.smartstreamlabs.buildedit.forest;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ForestCommandArgumentTest {
    @Test
    void acceptsNamespacedBiomeIds() throws Exception {
        CommandDispatcher<String> dispatcher = new CommandDispatcher<>();
        AtomicReference<ResourceLocation> parsed = new AtomicReference<>();
        dispatcher.register(LiteralArgumentBuilder.<String>literal("forest")
                .then(RequiredArgumentBuilder.<String, ResourceLocation>argument("biome", ResourceLocationArgument.id())
                        .executes(context -> {
                            parsed.set(context.getArgument("biome", ResourceLocation.class));
                            return 1;
                        })));

        assertEquals(1, dispatcher.execute("forest custom_datapack:my_forest", "test-player"));
        assertEquals(new ResourceLocation("custom_datapack:my_forest"), parsed.get());
    }
}

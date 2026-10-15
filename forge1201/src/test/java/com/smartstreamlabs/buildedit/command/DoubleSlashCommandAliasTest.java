package com.smartstreamlabs.buildedit.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.tree.LiteralCommandNode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DoubleSlashCommandAliasTest {
    @Test
    void serverSideDoubleSlashRootRedirectsToTheExistingCommandTree() throws Exception {
        CommandDispatcher<String> dispatcher = new CommandDispatcher<>();
        LiteralCommandNode<String> legacyRoot = dispatcher.register(LiteralArgumentBuilder.<String>literal("buildedit")
                .then(LiteralArgumentBuilder.<String>literal("confirm").executes(context -> 1)));
        dispatcher.register(LiteralArgumentBuilder.<String>literal("/buildedit").redirect(legacyRoot));

        assertEquals(1, dispatcher.execute("/buildedit confirm", "test-player"));

        List<String> suggestions = dispatcher.getCompletionSuggestions(dispatcher.parse("/buildedit ", "test-player"))
                .get()
                .getList()
                .stream()
                .map(Suggestion::getText)
                .toList();
        assertTrue(suggestions.contains("confirm"));
    }
}

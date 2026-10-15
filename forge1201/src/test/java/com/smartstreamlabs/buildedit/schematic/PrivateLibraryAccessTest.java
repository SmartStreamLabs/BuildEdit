package com.smartstreamlabs.buildedit.schematic;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PrivateLibraryAccessTest {
    @TempDir
    Path privateRoot;

    @Test
    void privateAliasesStayBoundToTheirAuthenticatedOwner() {
        UUID activeReward = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID camusfade = UUID.fromString("22222222-2222-2222-2222-222222222222");
        UUID just4Emelie = UUID.fromString("33333333-3333-3333-3333-333333333333");

        Set<String> activeRewardLibraries = BuildEditPaths.privateLibraryNames(privateRoot, activeReward, "ActiveReward");
        Set<String> camusfadeLibraries = BuildEditPaths.privateLibraryNames(privateRoot, camusfade, "Camusfade");
        Set<String> just4EmelieLibraries = BuildEditPaths.privateLibraryNames(privateRoot, just4Emelie, "Just4Emelie");

        assertTrue(activeRewardLibraries.contains(activeReward.toString()));
        assertTrue(activeRewardLibraries.contains("ActiveReward"));
        assertFalse(activeRewardLibraries.contains("Camusfade"));
        assertFalse(activeRewardLibraries.contains("Just4Emelie"));

        assertTrue(camusfadeLibraries.contains(camusfade.toString()));
        assertTrue(camusfadeLibraries.contains("Camusfade"));
        assertFalse(camusfadeLibraries.contains("ActiveReward"));
        assertFalse(camusfadeLibraries.contains("Just4Emelie"));

        assertTrue(just4EmelieLibraries.contains(just4Emelie.toString()));
        assertTrue(just4EmelieLibraries.contains("Just4Emelie"));
        assertFalse(just4EmelieLibraries.contains("ActiveReward"));
        assertFalse(just4EmelieLibraries.contains("Camusfade"));
        assertTrue(Files.isRegularFile(privateRoot.resolve("owners.properties")));
    }

    @Test
    void renamedPlayerRetainsMappedLegacyAlias() {
        UUID camusfade = UUID.fromString("22222222-2222-2222-2222-222222222222");

        BuildEditPaths.privateLibraryNames(privateRoot, camusfade, "Camusfade");
        Set<String> renamedLibraries = BuildEditPaths.privateLibraryNames(privateRoot, camusfade, "NewCamusfade");

        assertTrue(renamedLibraries.contains("Camusfade"));
        assertTrue(renamedLibraries.contains("NewCamusfade"));
        assertTrue(renamedLibraries.contains(camusfade.toString()));
    }

    @Test
    void privateRequestsCannotContainPaths() {
        assertTrue(LibraryFileName.isSafeRequestedName("own-road.nbt"));
        assertFalse(LibraryFileName.isSafeRequestedName("uploaded/Camusfade/dua.nbt"));
        assertFalse(LibraryFileName.isSafeRequestedName("../Camusfade/dua.nbt"));
        assertFalse(LibraryFileName.isSafeRequestedName("C:\\private\\Camusfade\\dua.nbt"));
        assertFalse(LibraryFileName.isSafeRequestedName("/private/Camusfade/dua.nbt"));
    }
}

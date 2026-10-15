package com.smartstreamlabs.buildedit.client.importer;


/** Drives connection state and bounded client upload work; it never scans folders per tick. */
public final class ClientImportEvents {
    private ClientImportEvents() {
    }

    public static void onClientTick() {
        ClientImportManager.tick();
    }
}

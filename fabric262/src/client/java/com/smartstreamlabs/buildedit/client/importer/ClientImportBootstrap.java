package com.smartstreamlabs.buildedit.client.importer;


/** Starts the local import watcher exactly once for this Minecraft client. */
public final class ClientImportBootstrap {
    private ClientImportBootstrap() { }

    public static void initialize() {
        ClientImportManager.start();
    }

}

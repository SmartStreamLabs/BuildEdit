package com.smartstreamlabs.buildedit.fabric.client;

import com.smartstreamlabs.buildedit.client.cityroad.CityRoadDesignerScreen;
import com.smartstreamlabs.buildedit.client.cliff.CliffDesignerScreen;
import com.smartstreamlabs.buildedit.client.config.BuildEditConfigurationScreen;
import com.smartstreamlabs.buildedit.client.folder.BuildEditFolderOpener;
import com.smartstreamlabs.buildedit.client.importer.ClientImportManager;
import com.smartstreamlabs.buildedit.client.importer.ClientSavedSchematicReceiver;
import com.smartstreamlabs.buildedit.client.material.MaterialListScreen;
import com.smartstreamlabs.buildedit.client.nature.NatureTakeoverScreen;
import com.smartstreamlabs.buildedit.client.preview.ClientPreviewState;
import com.smartstreamlabs.buildedit.client.render.ClientCollapseEffects;
import com.smartstreamlabs.buildedit.client.render.WorldEditProgressHud;
import com.smartstreamlabs.buildedit.client.road.RoadSettingsScreen;
import com.smartstreamlabs.buildedit.client.schematic.SchematicMissingBlocksScreen;
import com.smartstreamlabs.buildedit.client.selection.ClientSelectionMarkers;
import com.smartstreamlabs.buildedit.client.styleswap.StyleSwapScreen;
import com.smartstreamlabs.buildedit.network.*;

/** Client-only packet dispatch, kept outside the common class for dedicated-server safety. */
final class FabricClientPacketHandler {
    private FabricClientPacketHandler() {
    }

    static void accept(Object payload) {
        if (payload instanceof PreviewStartPayload value) ClientPreviewState.begin(value);
        else if (payload instanceof PreviewChunkPayload value) ClientPreviewState.accept(value);
        else if (payload instanceof PreviewCompletePayload value) ClientPreviewState.complete(value);
        else if (payload instanceof PreviewClearPayload) ClientPreviewState.clear();
        else if (payload instanceof SelectionMarkersPayload value) ClientSelectionMarkers.accept(value);
        else if (payload instanceof RoadSettingsOpenPayload value) RoadSettingsScreen.open(value);
        else if (payload instanceof CityRoadOpenPayload value) CityRoadDesignerScreen.open(value);
        else if (payload instanceof CliffOpenPayload value) CliffDesignerScreen.open(value);
        else if (payload instanceof NatureOpenPayload value) NatureTakeoverScreen.open(value);
        else if (payload instanceof OpenBuildEditFolderPayload) BuildEditFolderOpener.open();
        else if (payload instanceof ImportRequestPayload value) ClientImportManager.requestImport(value.requestedFile());
        else if (payload instanceof UploadStatusPayload value) {
            if (value.readyForData()) ClientImportManager.handleStatus(value);
            else ClientImportManager.handleFinished(value);
        }
        else if (payload instanceof SchematicRemoveStatusPayload value) ClientImportManager.handleRemovalStatus(value);
        else if (payload instanceof SchematicManifestPayload value) ClientImportManager.handleManifest(value);
        else if (payload instanceof SavedSchematicStartPayload value) ClientSavedSchematicReceiver.begin(value);
        else if (payload instanceof SavedSchematicChunkPayload value) ClientSavedSchematicReceiver.chunk(value);
        else if (payload instanceof SavedSchematicFinishPayload value) ClientSavedSchematicReceiver.finish(value);
        else if (payload instanceof WorldEditProgressPayload value) WorldEditProgressHud.update(value);
        else if (payload instanceof MaterialListPayload value) MaterialListScreen.open(value);
        else if (payload instanceof StyleSwapOpenPayload value) StyleSwapScreen.open(value);
        else if (payload instanceof StyleSwapAnalysisPayload value) StyleSwapScreen.analysis(value);
        else if (payload instanceof SchematicMissingBlocksPayload value) SchematicMissingBlocksScreen.open(value);
        else if (payload instanceof CollapseEffectPayload value) ClientCollapseEffects.accept(value);
        else if (payload instanceof ConfigSnapshotPayload value) BuildEditConfigurationScreen.acceptSnapshot(value);
        else throw new IllegalArgumentException("Unsupported clientbound BuildEdit packet " + payload.getClass().getName());
    }
}

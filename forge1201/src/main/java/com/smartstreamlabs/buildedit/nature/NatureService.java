package com.smartstreamlabs.buildedit.nature;

import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.forest.ForestSelection;
import com.smartstreamlabs.buildedit.forest.ForestSelectionManager;
import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import com.smartstreamlabs.buildedit.preview.BuildPreviewManager;
import net.minecraft.server.level.ServerPlayer;

/** Server-authoritative bridge from a player's canonical axe selection to a normal preview session. */
public final class NatureService {
    private final ForestSelectionManager selections;
    private final BuildPreviewManager previews;
    private final NaturePlanner planner = new NaturePlanner();

    public NatureService(ForestSelectionManager selections, BuildPreviewManager previews) {
        this.selections = selections;
        this.previews = previews;
    }

    public NaturePlan preview(ServerPlayer player, NatureSettings settings) throws BuildEditException {
        ForestSelection selection = selections.require(player);
        if (selection.height() < 2 || selection.volume() < 16) {
            throw new BuildEditException("The Nature selection is too small. Select a full structure volume first.");
        }
        NaturePlan plan = planner.plan(player.serverLevel(), selection, settings);
        if (plan.changed() == 0) {
            throw new BuildEditException("Nature found no safe exposed structure surfaces in this selection.");
        }
        BuildEditNetworking.clearPreview(player);
        previews.create(player, plan.schematic(), plan.origin(), plan.schematic().carveAirCells().length > 0);
        NatureDebugInfo debug = plan.debug();
        BuildEdit.LOGGER.info("Nature plan for {}: volume {}, non-air {}, surfaces {} [top {}, side {}, edge {}], protected {}, changed {} (plants {}, moss {}, soil {}, bushes {}, vines {}, trees {}, tree blocks {}, damage {}, rubble {})",
                player.getGameProfile().getName(), debug.selectionVolume(), debug.nonAirBlocks(), plan.surfaceCandidates(), debug.horizontalCandidates(),
                debug.verticalCandidates(), debug.edgeCandidates(), plan.protectedBlocks(), plan.changed(),
                plan.vegetationChanges(), plan.mossChanges(), plan.soilChanges(), plan.bushChanges(), plan.vineChanges(), plan.treeCount(), plan.treeChanges(),
                plan.damageChanges(), plan.rubbleChanges());
        BuildEdit.LOGGER.info("Nature attempts: moss {}/{}, plants {}/{}, vines {}/{}, trees {}/{}, damage {}/{}, rubble {}/{}; rejected no-air {}, unsupported {}, outside {}, collision {}, intensity {}",
                debug.mossAccepted(), debug.mossAttempts(), debug.plantAccepted(), debug.plantAttempts(),
                debug.vineAccepted(), debug.vineAttempts(), debug.treeSuccesses(), debug.treeAttempts(),
                debug.damageAccepted(), debug.damageAttempts(), debug.rubbleAccepted(), debug.rubbleAttempts(),
                debug.rejectedNoAir(), debug.rejectedUnsupported(), debug.rejectedOutside(), debug.rejectedCollision(), debug.rejectedIntensity());
        return plan;
    }
}

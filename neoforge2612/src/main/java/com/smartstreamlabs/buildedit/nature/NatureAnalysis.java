package com.smartstreamlabs.buildedit.nature;

import java.util.List;

record NatureAnalysis(List<NatureSurface> surfaces, int scanned, int nonAirBlocks, int protectedBlocks,
                      int topSurfaces, int sideSurfaces, int edgeSurfaces, int undersideSurfaces) {
}

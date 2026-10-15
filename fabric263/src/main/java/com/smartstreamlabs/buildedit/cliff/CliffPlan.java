package com.smartstreamlabs.buildedit.cliff;
import com.smartstreamlabs.buildedit.schematic.SchematicData; import net.minecraft.core.BlockPos;
public record CliffPlan(SchematicData schematic,BlockPos origin,int changedBlocks,int analyzedColumns){}

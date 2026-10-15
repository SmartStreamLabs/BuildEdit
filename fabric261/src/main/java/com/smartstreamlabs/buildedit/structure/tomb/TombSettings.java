package com.smartstreamlabs.buildedit.structure.tomb;
import com.smartstreamlabs.buildedit.structure.StructureSize;
public record TombSettings(TombPreset preset,StructureSize size,int decoration,int condition,int secrets,long seed){public TombSettings{preset=preset==null?TombPreset.ANCIENT_CRYPT:preset;size=size==null?StructureSize.MEDIUM:size;}public static TombSettings defaults(TombPreset p,StructureSize s,long seed){return new TombSettings(p,s,2,p==TombPreset.RUINED_TOMB?3:1,1,seed);}}

package com.smartstreamlabs.buildedit.styleswap;

import com.smartstreamlabs.buildedit.BuildEdit;
import com.smartstreamlabs.buildedit.BuildEditException;
import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import com.smartstreamlabs.buildedit.network.StyleSwapAnalysisPayload;
import com.smartstreamlabs.buildedit.network.StyleSwapOpenPayload;
import com.smartstreamlabs.buildedit.network.StyleSwapRequestPayload;
import com.smartstreamlabs.buildedit.preview.BuildPreviewManager;
import com.smartstreamlabs.buildedit.preview.SchematicPreview;
import com.smartstreamlabs.buildedit.schematic.BuildEditFileType;
import com.smartstreamlabs.buildedit.schematic.BuildEditPaths;
import com.smartstreamlabs.buildedit.schematic.SchematicBlock;
import com.smartstreamlabs.buildedit.schematic.SchematicData;
import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Server-authoritative, session-only Style Swap working copies. */
public final class StyleSwapService {
    private static final int BLOCKS_PER_TICK = 20_000;
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "BuildEdit-StyleSwap-Save"); thread.setDaemon(true); return thread;
    });
    private final BuildPreviewManager previews;
    private final Map<UUID, Session> sessions = new HashMap<>();
    private final Map<UUID, Job> jobs = new HashMap<>();

    public StyleSwapService(BuildPreviewManager previews) { this.previews = previews; }

    public void open(ServerPlayer player) throws BuildEditException {
        SchematicPreview preview = previews.get(player).orElseThrow(() -> new BuildEditException("Style Swap requires an active schematic preview."));
        SchematicData base = previews.styleSwapBaseSchematic(player);
        Session session = sessions.get(player.getUUID());
        if (session == null || !session.previewId.equals(preview.id()) || session.current != base) {
            session = new Session(preview.id(), base, base);
            sessions.put(player.getUUID(), session);
            beginCount(player, session, "Reading schematic materials...");
        } else if (session.materials.isEmpty()) {
            beginCount(player, session, "Reading schematic materials...");
        } else {
            send(player, session, false, session.current.blocks().size(), session.current.blocks().size(), "Original schematic unchanged");
        }
    }

    public void request(ServerPlayer player, StyleSwapRequestPayload request) throws BuildEditException {
        Session session = requireSession(player, request.previewId());
        switch (request.action()) {
            case StyleSwapRequestPayload.ANALYZE -> analyze(player, session, request.source(), request.replacement());
            case StyleSwapRequestPayload.APPLY -> apply(player, session, request.source(), request.replacement());
            case StyleSwapRequestPayload.REVERT -> revert(player, session, request.source());
            case StyleSwapRequestPayload.CANCEL -> cancel(player, session);
            case StyleSwapRequestPayload.SAVE -> save(player, session, request.fileName());
            default -> throw new BuildEditException("Unknown Style Swap action.");
        }
    }

    private void analyze(ServerPlayer player, Session session, ResourceLocation source, ResourceLocation replacement) throws BuildEditException {
        Analysis analysis = validateAndAnalyze(session, source, replacement);
        BuildEditNetworking.sendStyleSwapAnalysis(player, new StyleSwapAnalysisPayload(session.previewId, source, replacement,
                analysis.positions, analysis.allowed, analysis.behavior));
    }

    private void apply(ServerPlayer player, Session session, ResourceLocation source, ResourceLocation replacement) throws BuildEditException {
        Analysis analysis = validateAndAnalyze(session, source, replacement);
        if (!analysis.allowed) throw new BuildEditException(analysis.behavior);
        List<Rule> rules = new ArrayList<>(session.rules);
        int existing = indexOf(rules, source);
        Rule rule = new Rule(source, replacement, analysis.positions);
        if (existing >= 0) rules.set(existing, rule); else rules.add(rule);
        beginRebuild(player, session, rules, "Applying swap...");
    }

    private void revert(ServerPlayer player, Session session, ResourceLocation source) throws BuildEditException {
        List<Rule> rules = new ArrayList<>(session.rules);
        if (!rules.removeIf(rule -> rule.source.equals(source))) throw new BuildEditException("That swap is no longer active.");
        beginRebuild(player, session, rules, "Reverting swap...");
    }

    private void cancel(ServerPlayer player, Session session) {
        jobs.remove(player.getUUID());
        send(player, session, false, 0, 0, "Operation cancelled. Working copy unchanged.");
    }

    private void save(ServerPlayer player, Session session, String requestedName) throws BuildEditException {
        if (requestedName == null || !requestedName.matches("[A-Za-z0-9._-]{1,96}")) throw new BuildEditException("Use only letters, numbers, dots, underscores, and hyphens in the new filename.");
        String fileName = requestedName.toLowerCase(java.util.Locale.ROOT).endsWith(".nbt") ? requestedName : requestedName + ".nbt";
        SchematicData snapshot = session.current;
        try {
            Path directory = player.getServer().isDedicatedServer()
                    ? BuildEditPaths.canonicalPlayerDirectory(player, BuildEditFileType.NBT)
                    : BuildEditPaths.localImportDirectory(BuildEditFileType.NBT);
            Path target = directory.resolve(fileName).normalize();
            if (!target.startsWith(directory.toAbsolutePath().normalize())) throw new BuildEditException("Invalid Style Swap filename.");
            if (Files.exists(target)) throw new BuildEditException("A schematic with that filename already exists.");
            player.displayClientMessage(Component.literal("Style Swap: saving working copy...").withStyle(ChatFormatting.AQUA), false);
            IO.submit(() -> writeSnapshot(player, snapshot, target));
        } catch (IOException exception) { throw new BuildEditException("Could not prepare the Style Swap save: " + exception.getMessage()); }
    }

    private static void writeSnapshot(ServerPlayer player, SchematicData schematic, Path target) {
        Path temporary = null;
        try {
            temporary = Files.createTempFile(target.getParent(), ".buildedit-styleswap-", ".tmp");
            NbtIo.writeCompressed(structureTag(schematic, player.getGameProfile().getName()), temporary.toFile());
            try { Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE); }
            catch (IOException ignored) { Files.move(temporary, target); }
            Path saved = target;
            player.getServer().execute(() -> player.displayClientMessage(Component.literal(
                    "Style Swap saved as new schematic: " + saved.getFileName() + " at " + saved)
                    .withStyle(ChatFormatting.GREEN), false));
        } catch (Exception exception) {
            player.getServer().execute(() -> player.displayClientMessage(Component.literal(
                    "Style Swap save failed: " + exception.getMessage()).withStyle(ChatFormatting.RED), false));
        } finally { if (temporary != null) try { Files.deleteIfExists(temporary); } catch (IOException ignored) {} }
    }

    private void beginCount(ServerPlayer player, Session session, String message) {
        Job job = Job.count(session, message); jobs.put(player.getUUID(), job); send(player, session, true, 0, job.total, message);
    }

    private void beginRebuild(ServerPlayer player, Session session, List<Rule> rules, String message) {
        Job job = Job.rebuild(session, rules, message); jobs.put(player.getUUID(), job); send(player, session, true, 0, job.total, message);
    }

    @SubscribeEvent public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || jobs.isEmpty()) return;
        for (UUID owner : new ArrayList<>(jobs.keySet())) {
            Job job=jobs.get(owner); ServerPlayer player=event.getServer().getPlayerList().getPlayer(owner);
            if(job==null||player==null||previews.get(player).map(p->!p.id().equals(job.session.previewId)).orElse(true)){jobs.remove(owner);continue;}
            int end=Math.min(job.total,job.cursor+BLOCKS_PER_TICK);
            while(job.cursor<end){SchematicBlock original=job.source.get(job.cursor++);SchematicBlock result=original;
                if(job.rebuild) for(Rule rule:job.rules) if(id(result.state()).equals(rule.source)){result=replace(result,rule.replacement);}
                job.output.add(result); collect(job,result);
            }
            if(job.cursor<job.total){if((event.getServer().getTickCount()&3)==0)send(player,job.session,true,job.cursor,job.total,job.message);continue;}
            jobs.remove(owner); Session session=job.session;
            if(job.rebuild){
                SchematicData candidate=copyWithBlocks(session.original,job.output);
                try{previews.replaceStyleSwapSchematic(player,candidate);}
                catch(BuildEditException exception){send(player,session,false,0,0,"Swap failed. Working copy unchanged.");player.displayClientMessage(Component.literal("Style Swap failed: "+exception.getMessage()).withStyle(ChatFormatting.RED),false);continue;}
                session.rules=List.copyOf(job.rules);session.current=candidate;
            }
            session.materials=materials(job);session.states=job.states;send(player,session,false,job.total,job.total,job.rebuild?"Swap applied. Original schematic unchanged.":"Original schematic unchanged");
        }
    }

    @SubscribeEvent public void onLogout(PlayerEvent.PlayerLoggedOutEvent event){UUID id=event.getEntity().getUUID();jobs.remove(id);sessions.remove(id);}

    private Analysis validateAndAnalyze(Session session, ResourceLocation source, ResourceLocation replacement) throws BuildEditException {
        if(source==null||replacement==null)throw new BuildEditException("Select both a source block and a replacement block.");
        Material material=session.materials.stream().filter(m->m.id.equals(source)).findFirst().orElseThrow(()->new BuildEditException("The source block is not present in the current working copy."));
        if(material.protectedData) return new Analysis(material.count,false,material.reason);
        if(source.equals(replacement))return new Analysis(material.count,false,"Source and replacement are the same block.");
        if(!BuiltInRegistries.BLOCK.containsKey(replacement))return new Analysis(material.count,false,"The replacement block is not installed on the server.");
        BlockState replacementState=BuiltInRegistries.BLOCK.get(replacement).defaultBlockState();
        if(replacementState.isAir())return new Analysis(material.count,false,"Air cannot be used as a Style Swap replacement.");
        if(replacementState.hasBlockEntity()||isMultiblock(replacementState))return new Analysis(material.count,false,"Block entities and multiblock structures cannot be used as Style Swap replacements.");
        Set<String> kept=new LinkedHashSet<>(),dropped=new LinkedHashSet<>();
        for(BlockState state:session.states.getOrDefault(source,Set.of())) transfer(state,replacementState,kept,dropped);
        String behavior="Changes "+material.count+" positions. "+(kept.isEmpty()?"No source properties are compatible.":"Preserved properties: "+String.join(", ",kept)+".")
                +(dropped.isEmpty()?"":" Unsupported properties reset to replacement defaults: "+String.join(", ",dropped)+".");
        return new Analysis(material.count,true,behavior);
    }

    private static SchematicBlock replace(SchematicBlock source,ResourceLocation replacement){BlockState target=BuiltInRegistries.BLOCK.get(replacement).defaultBlockState();return new SchematicBlock(source.x(),source.y(),source.z(),transfer(source.state(),target,null,null),null);}
    @SuppressWarnings({"rawtypes","unchecked"}) private static BlockState transfer(BlockState source,BlockState target,Set<String> kept,Set<String> dropped){
        for(Property sourceProperty:source.getProperties()){Property targetProperty=target.getProperties().stream().filter(p->p.getName().equals(sourceProperty.getName())).findFirst().orElse(null);String value=sourceProperty.getName(source.getValue(sourceProperty));
            if(targetProperty!=null){var parsed=targetProperty.getValue(value);if(parsed.isPresent()){target=target.setValue(targetProperty,(Comparable)parsed.get());if(kept!=null)kept.add(sourceProperty.getName());continue;}}
            if(dropped!=null)dropped.add(sourceProperty.getName());
        }return target;
    }

    private static boolean isMultiblock(BlockState state){return state.getBlock() instanceof DoorBlock||state.getBlock() instanceof BedBlock||state.getBlock() instanceof DoublePlantBlock;}
    private static String protection(SchematicBlock block){if(block.blockEntityTag()!=null||block.state().hasBlockEntity())return "Protected block entity data; this type is excluded.";if(isMultiblock(block.state()))return "Multiblock structures are excluded to prevent corruption.";return "";}
    private static ResourceLocation id(BlockState state){return BuiltInRegistries.BLOCK.getKey(state.getBlock());}
    private static int indexOf(List<Rule> rules,ResourceLocation source){for(int i=0;i<rules.size();i++)if(rules.get(i).source.equals(source))return i;return -1;}
    private Session requireSession(ServerPlayer player,UUID previewId)throws BuildEditException{Session s=sessions.get(player.getUUID());if(s==null||!s.previewId.equals(previewId)||previews.get(player).map(p->!p.id().equals(previewId)).orElse(true))throw new BuildEditException("The active Style Swap session is no longer current.");return s;}
    private static SchematicData copyWithBlocks(SchematicData source,List<SchematicBlock> blocks){return new SchematicData(source.name(),source.size(),blocks,source.volume(),source.debugInfo(),source.carveAirCells(),source.externalData());}
    private static void collect(Job job,SchematicBlock block){if(block.state().isAir())return;ResourceLocation id=id(block.state());job.counts.merge(id,1L,Long::sum);job.states.computeIfAbsent(id,k->new LinkedHashSet<>()).add(block.state());String reason=protection(block);if(!reason.isEmpty())job.protectedReasons.put(id,reason);}
    private static List<Material> materials(Job job){return job.counts.entrySet().stream().map(e->new Material(e.getKey(),e.getValue(),job.protectedReasons.containsKey(e.getKey()),job.protectedReasons.getOrDefault(e.getKey(),""))).sorted(Comparator.comparingLong(Material::count).reversed().thenComparing(m->m.id.toString())).toList();}
    private static void send(ServerPlayer player,Session s,boolean busy,int processed,int total,String message){BuildEditNetworking.sendStyleSwapOpen(player,new StyleSwapOpenPayload(s.previewId,s.current.name(),processed,total,busy,message,s.materials.stream().map(m->new StyleSwapOpenPayload.Entry(m.id,m.count,m.protectedData,m.reason)).toList(),s.rules.stream().map(r->new StyleSwapOpenPayload.Swap(r.source,r.replacement,r.changed)).toList()));}

    private static CompoundTag structureTag(SchematicData data,String author){Map<BlockState,Integer> palette=new LinkedHashMap<>();ListTag blocks=new ListTag();for(SchematicBlock b:data.blocks()){if(b.state().isAir())continue;int index=palette.computeIfAbsent(b.state(),k->palette.size());CompoundTag entry=new CompoundTag();entry.put("pos",intList(b.x(),b.y(),b.z()));entry.putInt("state",index);if(b.blockEntityTag()!=null){CompoundTag n=b.blockEntityTag().copy();n.putInt("x",b.x());n.putInt("y",b.y());n.putInt("z",b.z());entry.put("nbt",n);}blocks.add(entry);}if(data.carveAirCells().length>0){BlockState air=net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();int airIndex=palette.computeIfAbsent(air,k->palette.size());for(int packed:data.carveAirCells()){int x=packed%data.size().x();int remaining=packed/data.size().x();int z=remaining%data.size().z();int y=remaining/data.size().z();CompoundTag entry=new CompoundTag();entry.put("pos",intList(x,y,z));entry.putInt("state",airIndex);blocks.add(entry);}}ListTag paletteTag=new ListTag();palette.keySet().forEach(s->paletteTag.add(NbtUtils.writeBlockState(s)));CompoundTag root=new CompoundTag();root.putInt("DataVersion", SharedConstants.getCurrentVersion().getDataVersion().getVersion());root.put("size",intList(data.size().x(),data.size().y(),data.size().z()));root.put("palette",paletteTag);root.put("blocks",blocks);root.put("entities",new ListTag());root.putString("author",author);return root;}
    private static ListTag intList(int x,int y,int z){ListTag list=new ListTag();list.add(IntTag.valueOf(x));list.add(IntTag.valueOf(y));list.add(IntTag.valueOf(z));return list;}

    private static final class Session{final UUID previewId;final SchematicData original;SchematicData current;List<Rule> rules=List.of();List<Material> materials=List.of();Map<ResourceLocation,Set<BlockState>> states=Map.of();Session(UUID id,SchematicData original,SchematicData current){this.previewId=id;this.original=original;this.current=current;}}
    private static final class Job{final Session session;final boolean rebuild;final List<Rule> rules;final List<SchematicBlock> source;final List<SchematicBlock> output=new ArrayList<>();final Map<ResourceLocation,Long> counts=new HashMap<>();final Map<ResourceLocation,String> protectedReasons=new HashMap<>();final Map<ResourceLocation,Set<BlockState>> states=new HashMap<>();final int total;final String message;int cursor;private Job(Session s,boolean rebuild,List<Rule> rules,String message){this.session=s;this.rebuild=rebuild;this.rules=List.copyOf(rules);this.source=rebuild?s.original.blocks():s.current.blocks();this.total=source.size();this.message=message;}static Job count(Session s,String m){return new Job(s,false,s.rules,m);}static Job rebuild(Session s,List<Rule> r,String m){return new Job(s,true,r,m);}}
    private record Rule(ResourceLocation source,ResourceLocation replacement,long changed){}
    private record Material(ResourceLocation id,long count,boolean protectedData,String reason){}
    private record Analysis(long positions,boolean allowed,String behavior){}
}

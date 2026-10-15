package com.smartstreamlabs.buildedit.client.styleswap;

import com.smartstreamlabs.buildedit.client.blockpicker.BlockPickerContext;
import com.smartstreamlabs.buildedit.client.blockpicker.BuildEditBlockPickerScreen;
import com.smartstreamlabs.buildedit.network.BuildEditNetworking;
import com.smartstreamlabs.buildedit.network.StyleSwapAnalysisPayload;
import com.smartstreamlabs.buildedit.network.StyleSwapOpenPayload;
import com.smartstreamlabs.buildedit.network.StyleSwapRequestPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Separate Style Swap editor; it does not participate in preview rendering or controls. */
public final class StyleSwapScreen extends Screen {
    private static final int BG=0xF2070D11,PANEL=0xF5111A20,ROW=0xC51A272E,BORDER=0xFF31C9D6,TEXT=0xFFE7F0F2,MUTED=0xFF9BAEB4,ACCENT=0xFFFFC466;
    private static final NumberFormat NUMBERS=NumberFormat.getIntegerInstance(Locale.US);
    private StyleSwapOpenPayload payload; private StyleSwapAnalysisPayload analysis;
    private final List<StyleSwapOpenPayload.Entry> filtered=new ArrayList<>();
    private EditBox search,saveName; private Button replacementButton,applyButton,revertButton,saveButton;
    private Identifier source,replacement,selectedRule; private int left,top,w,h,listTop,listHeight,scroll,ruleScroll,ruleRows; private String lastSearch=""; private boolean suppressSuperBackground;

    private StyleSwapScreen(StyleSwapOpenPayload payload){super(Component.literal("BuildEdit Style Swap"));update(payload);}
    public static void open(StyleSwapOpenPayload payload){Minecraft mc=Minecraft.getInstance();if(mc.gui.screen() instanceof StyleSwapScreen screen&&screen.payload.previewId().equals(payload.previewId()))screen.update(payload);else mc.gui.setScreen(new StyleSwapScreen(payload));}
    public static void analysis(StyleSwapAnalysisPayload value){if(Minecraft.getInstance().gui.screen() instanceof StyleSwapScreen screen&&screen.payload.previewId().equals(value.previewId())){screen.analysis=value;screen.updateButtons();}}
    private void update(StyleSwapOpenPayload value){this.payload=value;filtered.clear();filtered.addAll(value.materials());if(source!=null&&value.materials().stream().noneMatch(e->e.blockId().equals(source)))source=null;if(selectedRule!=null&&value.swaps().stream().noneMatch(s->s.source().equals(selectedRule)))selectedRule=null;ruleScroll=Mth.clamp(ruleScroll,0,Math.max(0,value.swaps().size()-4));if(minecraft!=null)init(width,height);}

    @Override protected void init(){w=Math.min(width-16,620);h=Math.min(height-16,380);left=(width-w)/2;top=(height-h)/2;listTop=top+68;listHeight=h-126;ruleRows=Mth.clamp((h-268)/17,1,4);ruleScroll=Mth.clamp(ruleScroll,0,Math.max(0,payload.swaps().size()-ruleRows));
        search=new EditBox(font,left+12,top+40,w/2-20,18,Component.literal("Search schematic blocks"));search.setHint(Component.literal("Search schematic blocks..."));search.setMaxLength(100);addRenderableWidget(search);
        replacementButton=addRenderableWidget(Button.builder(Component.literal(replacement==null?"Replace block...":"Replace with: "+name(replacement)),b->Minecraft.getInstance().gui.setScreen(new BuildEditBlockPickerScreen(this,BlockPickerContext.STYLE_SWAP,replacement,id->{replacement=id;analysis=null;requestAnalysis();}))).bounds(left+w/2+10,top+40,w/2-22,20).build());
        applyButton=addRenderableWidget(Button.builder(Component.literal("Apply swap"),b->request(StyleSwapRequestPayload.APPLY,source,replacement,"")).bounds(left+w/2+10,top+66,112,20).build());
        revertButton=addRenderableWidget(Button.builder(Component.literal("Revert swap"),b->request(StyleSwapRequestPayload.REVERT,selectedRule,null,"")).bounds(left+w/2+128,top+66,112,20).build());
        saveName=new EditBox(font,left+12,top+h-42,132,18,Component.literal("New schematic filename"));saveName.setHint(Component.literal("New filename..."));saveName.setMaxLength(96);addRenderableWidget(saveName);
        saveButton=addRenderableWidget(Button.builder(Component.literal("Save as new schematic"),b->request(StyleSwapRequestPayload.SAVE,null,null,saveName.getValue())).bounds(left+150,top+h-42,140,18).build());
        addRenderableWidget(Button.builder(Component.literal("Close"),b->onClose()).bounds(left+w-82,top+h-20,70,18).build());updateButtons();}
    @Override public void tick(){super.tick();if(search!=null&&!search.getValue().equals(lastSearch)){filter(search.getValue());scroll=0;}updateButtons();}
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float pt){g.fill(left,top,left+w,top+h,PANEL);outline(g,left,top,w,h,BORDER);g.text(font,"BuildEdit — Style Swap",left+12,top+10,BORDER,false);g.text(font,compact(payload.schematicName(),55),left+12,top+23,TEXT,false);String header=compact(payload.busy()?payload.message():"Original schematic unchanged",38);g.text(font,header,left+w-12-font.width(header),top+10,payload.busy()?ACCENT:0xFF79E6A1,false);suppressSuperBackground=true;try{super.extractRenderState(g,mx,my,pt);}finally{suppressSuperBackground=false;}renderMaterials(g,mx,my);renderDetails(g);}
    @Override public void extractBackground(GuiGraphicsExtractor g,int mx,int my,float pt){if(!suppressSuperBackground){}}
    private void renderMaterials(GuiGraphicsExtractor g,int mx,int my){int lw=w/2-20;int rows=Math.max(1,listHeight/24);int end=Math.min(filtered.size(),scroll+rows);for(int i=scroll;i<end;i++){var e=filtered.get(i);int y=listTop+(i-scroll)*24;int color=e.blockId().equals(source)?0xDD27515A:ROW;g.fill(left+12,y,left+lw,y+22,color);ItemStack stack=new ItemStack(BuiltInRegistries.BLOCK.getValue(e.blockId()));g.item(stack,left+16,y+3);g.text(font,compact(stack.getHoverName().getString(),25),left+38,y+4,e.protectedData()?0xFFFF8F8F:TEXT,false);String count=NUMBERS.format(e.count());g.text(font,count,left+lw-6-font.width(count),y+7,ACCENT,false);if(e.protectedData())g.text(font,"Protected data",left+38,y+13,0xFFFFA0A0,false);}if(filtered.isEmpty())g.text(font,"No matching blocks",left+20,listTop+10,MUTED,false);}
    private void renderDetails(GuiGraphicsExtractor g){int x=left+w/2+10;int y=top+94;g.text(font,"Selected source",x,y,MUTED,false);g.text(font,source==null?"Select a block from the schematic":name(source),x,y+12,TEXT,false);StyleSwapOpenPayload.Entry selected=source==null?null:entry(source);if(selected!=null)g.text(font,NUMBERS.format(selected.count())+" positions",x,y+23,ACCENT,false);y=top+136;g.text(font,"Result before confirmation",x,y,MUTED,false);String note=selected!=null&&selected.protectedData()?selected.reason():analysis==null?"Choose a replacement to inspect compatible properties.":analysis.behavior();for(String line:font.getSplitter().splitLines(note,w/2-24,Component.literal(note).getStyle()).stream().map(s->s.getString()).limit(3).toList()){y+=11;g.text(font,line,x,y,selected!=null&&selected.protectedData()||analysis!=null&&!analysis.allowed()?0xFFFF9292:TEXT,false);}y=top+168;if(payload.busy()){g.text(font,payload.message()+" "+payload.processed()+" / "+payload.total(),x,y,MUTED,false);int barY=y+13;g.fill(x,barY,left+w-12,barY+8,0xFF273238);int fill=payload.total()==0?0:(left+w-12-x)*payload.processed()/payload.total();g.fill(x,barY,x+fill,barY+8,BORDER);return;}g.text(font,"Active swaps",x,y,MUTED,false);int ruleEnd=Math.min(payload.swaps().size(),ruleScroll+ruleRows);for(int i=ruleScroll;i<ruleEnd;i++){var s=payload.swaps().get(i);y+=17;boolean ruleSelected=s.source().equals(selectedRule);g.fill(x,y-3,left+w-12,y+13,ruleSelected?0xDD27515A:ROW);g.text(font,compact(name(s.source())+" → "+name(s.replacement()),34),x+4,y,TEXT,false);g.text(font,NUMBERS.format(s.changed()),left+w-18-font.width(NUMBERS.format(s.changed())),y,ACCENT,false);}if(payload.swaps().size()>ruleRows)g.text(font,(ruleScroll+1)+"-"+ruleEnd+" / "+payload.swaps().size(),left+w-12-font.width((ruleScroll+1)+"-"+ruleEnd+" / "+payload.swaps().size()),top+168,MUTED,false);}
    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick){double mx=event.x(),my=event.y();int button=event.button();if(button==0&&mx>=left+12&&mx<left+w/2-8&&my>=listTop&&my<listTop+listHeight){int index=scroll+(int)(my-listTop)/24;if(index>=0&&index<filtered.size()){var e=filtered.get(index);source=e.blockId();analysis=null;requestAnalysis();return true;}}int x=left+w/2+10,y=top+168;int ruleEnd=Math.min(payload.swaps().size(),ruleScroll+ruleRows);for(int i=ruleScroll;i<ruleEnd;i++){var s=payload.swaps().get(i);y+=17;if(button==0&&mx>=x&&mx<left+w-12&&my>=y-3&&my<y+14){selectedRule=s.source();updateButtons();return true;}}return super.mouseClicked(event,doubleClick);}
    @Override public boolean mouseScrolled(double mx,double my,double horizontalAmount,double amount){if(mx<left+w/2&&my>=listTop&&my<listTop+listHeight){int rows=Math.max(1,listHeight/24);scroll=Mth.clamp(scroll-(int)Math.signum(amount)*2,0,Math.max(0,filtered.size()-rows));return true;}if(mx>=left+w/2&&my>=top+168&&my<top+h-22){ruleScroll=Mth.clamp(ruleScroll-(int)Math.signum(amount),0,Math.max(0,payload.swaps().size()-ruleRows));return true;}return super.mouseScrolled(mx,my,horizontalAmount,amount);}
    private void requestAnalysis(){if(source!=null&&replacement!=null){analysis=null;request(StyleSwapRequestPayload.ANALYZE,source,replacement,"");}updateButtons();}
    private void request(byte action,Identifier s,Identifier r,String file){BuildEditNetworking.sendStyleSwapRequest(new StyleSwapRequestPayload(payload.previewId(),action,s,r,file==null?"":file));}
    @Override public void onClose(){if(payload.busy())request(StyleSwapRequestPayload.CANCEL,null,null,"");Minecraft.getInstance().gui.setScreen(null);}
    @Override public boolean isPauseScreen(){return false;}
    private void updateButtons(){if(applyButton!=null)applyButton.active=!payload.busy()&&analysis!=null&&analysis.allowed()&&source!=null&&source.equals(analysis.source())&&replacement!=null&&replacement.equals(analysis.replacement());if(revertButton!=null)revertButton.active=!payload.busy()&&selectedRule!=null;if(replacementButton!=null)replacementButton.active=!payload.busy()&&source!=null&&entry(source)!=null&&!entry(source).protectedData();if(saveButton!=null)saveButton.active=!payload.busy()&&saveName!=null&&!saveName.getValue().isBlank();}
    private void filter(String raw){lastSearch=raw;String q=raw.trim().toLowerCase(Locale.ROOT);filtered.clear();for(var e:payload.materials()){String n=name(e.blockId()).toLowerCase(Locale.ROOT);if(q.isEmpty()||n.contains(q)||e.blockId().toString().contains(q))filtered.add(e);}}
    private StyleSwapOpenPayload.Entry entry(Identifier id){return payload.materials().stream().filter(e->e.blockId().equals(id)).findFirst().orElse(null);}
    private static String name(Identifier id){ItemStack s=new ItemStack(BuiltInRegistries.BLOCK.getValue(id));return s.isEmpty()?id.toString():s.getHoverName().getString();}
    private static String compact(String s,int n){return s.length()<=n?s:s.substring(0,Math.max(1,n-3))+"...";}
    private static void outline(GuiGraphicsExtractor g,int x,int y,int w,int h,int c){g.fill(x,y,x+w,y+1,c);g.fill(x,y+h-1,x+w,y+h,c);g.fill(x,y,x+1,y+h,c);g.fill(x+w-1,y,x+w,y+h,c);}
}

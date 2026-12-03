package com.shanhaii.dashpanels.reverser.content.client;

import com.shanhaii.dashpanels.reverser.content.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;

/** Screen-owned draft. No client-side mutation of the live connection state. */
public final class CableLengthEditor {
    public interface Host { CableLengthEditor sorr$cableEditor(); }
    private final List<Slider> sliders=new ArrayList<>();
    public CableLengthEditor(CouplingSocketModule socket){
        var seen=new HashSet<UUID>();
        for(var port:socket.ports())if(port.linkedEndpoint()!=null&&!seen.contains(port.socketId())){
            sliders.add(new Slider(port));seen.add(port.linkedEndpoint().socketId());
        }
    }
    public List<Slider> sliders(){return sliders;}
    public int height(){return sliders.isEmpty()?0:16+sliders.size()*22;}
    public void render(GuiGraphics g,int left,int top,int mx,int my,float partial){
        if(sliders.isEmpty())return;
        g.fill(left,top,left+96,top+height(),0xef202630);
        g.drawString(Minecraft.getInstance().font,Component.translatable("gui.reverser_addon.cable_length"),left+5,top+3,0xffeeeeee,false);
        for(int i=0;i<sliders.size();i++){
            var s=sliders.get(i);s.active=s.connected();s.setPosition(left+4,top+14+i*22);s.updateMessage();s.render(g,mx,my,partial);
        }
    }
    public void save(){for(var s:sliders)if(s.dirty&&s.connected())PacketDistributor.sendToServer(
            new CableLengthPacket(s.port.module().getParentPos(),s.port.socketId(),s.peer,s.initial,s.slack()));}
    public static double preview(CouplingPort a,CouplingPort b,double fallback){
        if(Minecraft.getInstance().screen instanceof Host host&&host.sorr$cableEditor()!=null)
            for(var s:host.sorr$cableEditor().sliders)if(s.dirty&&s.connected()
                    &&(s.port.socketId().equals(a.socketId())&&s.peer.equals(b.socketId())
                    ||s.port.socketId().equals(b.socketId())&&s.peer.equals(a.socketId())))return s.slack();
        return fallback;
    }
    public static final class Slider extends AbstractSliderButton {
        private final CouplingPort port;
        private final UUID peer;
        private final double initial;
        private boolean dirty;
        Slider(CouplingPort port){
            super(0,0,88,20,Component.empty(),0);
            this.port=port;peer=port.linkedEndpoint().socketId();initial=port.module().cableSlack(port.index());
            value=Math.clamp((initial<0?CouplingCableRenderer.automaticSlack(port):initial)/CableCurve.MAX_SLACK,0,1);
            setTooltip(Tooltip.create(Component.translatable("gui.reverser_addon.cable_length.tip")));updateMessage();
        }
        public double slack(){return Math.round(value*CableCurve.MAX_SLACK*100)/100.0;}
        private boolean connected(){
            var level=Minecraft.getInstance().level;if(level==null)return false;
            var live=CouplingNetworkSavedData.resolvePort(level,port.reference());
            return live!=null&&live.linkedEndpoint()!=null&&peer.equals(live.linkedEndpoint().socketId());
        }
        @Override protected void updateMessage(){
            setMessage(Component.literal((port.module().portCount()==2?(port.index()==0?"A ":"B "):"")
                    +String.format(Locale.ROOT,"+%.2f m",slack())));
        }
        @Override protected void applyValue(){dirty=true;}
    }
}

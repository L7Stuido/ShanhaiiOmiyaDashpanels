package com.shanhaii.dashpanels.reverser.content.client;

import com.shanhaii.dashpanels.reverser.traction.*;
import com.shanhaii.dashpanels.reverser.content.TrainControlModule.VehicleParameters;
import com.shanhaii.dashpanels.reverser.content.TrainControlPackets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;

/** Third tab. Live telemetry never overwrites an unsaved draft. */
public final class TrainVehicleScreen extends Screen {
    private static final String[] SOUND={"EF63 · 直流电机","189 系 · 直流电机","京急新 1000 · 西门子 GTO","HXD1B · IGBT","柴油机","静音"};
    private static final String[] BASE_LABEL={"物理体质量 · t（实时）","额定功率 · kW","最大牵引力 · kN","400 kPa 制动力 · kN","最高速度 · km/h","牵引建立时间 · s","坡度 · ‰（座椅前方）","轮轨黏着系数",
        "总控元件名称","车次","列车名称（留空自动）","司机名称","列车颜色（留空自动）","车头停车基准偏移 · m","最大减速度 · m/s²","指定牵引元件名（留空自动）","制动元件名（唯一时自动）","换向器元件名（唯一时自动）","ATS 输出元件名","最大加速度 · m/s²"};
    private static final String[] LABEL=labels();
    private static String[] labels(){var labels=new ArrayList<String>(List.of(BASE_LABEL));for(var channel:List.of("重联模式","自动驾驶","紧急输入","解除确认","录制输入","ATS 确认（点按）","ATS 复位（点按）","ATS 开关（ats_enable）")){labels.add(channel+" · 数据类型");labels.add(channel+" · 源通道");labels.add(channel+" · 量程下限");labels.add(channel+" · 量程上限");}return labels.toArray(String[]::new);}
    private final UUID token;
    private final TrainControlScreen monitor;
    private final EditBox[] fields=new EditBox[LABEL.length];
    private TractionPackets.Data data;
    private TractionSettings loadedSettings;
    private VehicleParameters loadedParameters;
    private boolean keepSession,loaded;
    private TractionSettings.Mode mode=TractionSettings.Mode.NONE;
    private int profile=3,left,top,w,h,ticks,revision,scroll;
    private boolean internalAts;
    private Button atsMode, numberMode;
    private boolean noTrainNumber;
    private Button enableButton,soundButton,apply,calibrate;
    private final Button[] mappingTypes=new Button[ControllerInputMapping.CHANNELS.size()];
    private String result="正在读取车辆参数…";
    public TrainVehicleScreen(UUID token,TrainControlScreen monitor){super(Component.literal("列车总控制器"));this.token=token;this.monitor=monitor;}
    public static void receive(TractionPackets.Data p){if(Minecraft.getInstance().screen instanceof TrainVehicleScreen s&&s.token.equals(p.token()))s.accept(p);}
    private void accept(TractionPackets.Data p){
        boolean dirty=loaded&&(!draft().equals(loadedSettings)||!parameters().equals(loadedParameters));
        data=p;
        if(!loaded||p.applied()||p.revision()!=revision&&!dirty)loadSettings(p);
        else if(p.revision()!=revision)result="同车参数已更新；草稿已保留，点击载入同车新参数后继续";
        if(!p.result().isEmpty())result=p.result();else if(result.startsWith("正在"))result="数值无上限；参数保存后同步至本车所有总控";
        fields[10].setHint(Component.literal(p.detectedName().isBlank()?"自动识别或手填":p.detectedName()));
        fields[12].setHint(Component.literal(p.detectedColor().isBlank()?"自动识别或手填":p.detectedColor()));
        if(!p.seatDriver().isEmpty()) fields[11].setValue(p.seatDriver());
        fields[0].setValue(String.format(Locale.ROOT,"%.3f",p.status().massT()));fields[6].setValue(String.format(Locale.ROOT,"%.1f",p.status().grade()));update();positions();}
    private void loadSettings(TractionPackets.Data p){
        loaded=true;revision=p.revision();loadedSettings=p.settings();loadedParameters=p.parameters();setFields(p.settings(),p.parameters());
    }
    @Override protected void init(){
        w=Math.min(680,width-16);h=Math.min(460,height-16);left=(width-w)/2;top=(height-h)/2;
        addRenderableWidget(Button.builder(Component.literal("本车元件"),b->back(false)).bounds(left+8,top+30,80,20).build());
        addRenderableWidget(Button.builder(Component.literal("源车元件"),b->back(true)).bounds(left+92,top+30,80,20).build());
        var tab=addRenderableWidget(Button.builder(Component.literal("车辆参数 / 音效"),b->{}).bounds(left+176,top+30,110,20).build());tab.active=false;
        int col=(w-24)/2, third=(w-32)/3;
        atsMode=addRenderableWidget(Button.builder(Component.empty(),b->{internalAts=!internalAts;update();}).bounds(left+16+third,top+56,third,20).build());
        enableButton=addRenderableWidget(Button.builder(Component.empty(),b->{mode=mode.next();update();}).bounds(left+8,top+56,third,20).build());
        soundButton=addRenderableWidget(Button.builder(Component.empty(),b->{profile=(profile+1)%SOUND.length;update();}).bounds(left+24+2*third,top+56,third,20).build());
        for(int i=0;i<fields.length;i++){
            String draft=fields[i]==null?"":fields[i].getValue();
            fields[i]=addRenderableWidget(new EditBox(font,left+8+(i%2)*(col+8),0,col,18,Component.literal(LABEL[i])));
            fields[i].setMaxLength(i<8||i==13||i==14||i>=20&&(i-20)%4>=2?64:128);fields[i].setValue(draft);
            fields[i].setTooltip(Tooltip.create(Component.literal(LABEL[i]+(i<8||i==13||i==14||i==19?"；支持小数和科学计数法":""))));
        }
        int numberButtonWidth = Math.min(76, col / 2);
        fields[9].setWidth(col-numberButtonWidth-4);
        numberMode=addRenderableWidget(Button.builder(Component.empty(),b->{
            boolean disable=!noTrainNumber;
            fields[9].setValue("");
            noTrainNumber=disable;
            updateNumberMode();
        }).bounds(fields[9].getX()+col-numberButtonWidth,0,numberButtonWidth,18).build());
        fields[9].setResponder(value->{
            noTrainNumber=value.isBlank();
            updateNumberMode();
        });
        fields[0].setEditable(false);fields[6].setEditable(false);
        for(int m=0;m<mappingTypes.length;m++){final int id=m;mappingTypes[m]=addRenderableWidget(Button.builder(Component.empty(),b->cycleType(id)).bounds(fields[20+m*4].getX(),0,col,18).build());}
        calibrate=addRenderableWidget(Button.builder(Component.literal("校准座椅前方"),b->send(false,true)).bounds(left+8,top+h-27,110,20).build());
        apply=addRenderableWidget(Button.builder(Component.literal("保存车辆参数"),b->{
            if(data!=null&&data.revision()!=revision){loadSettings(data);result="已载入本车最新车辆参数";update();}
            else send(true,false);
        }).bounds(left+w-180,top+h-27,105,20).build());
        addRenderableWidget(Button.builder(Component.literal("完成"),b->onClose()).bounds(left+w-67,top+h-27,59,20).build());
        update();positions();send(false,false);
    }
    private void updateNumberMode(){
        numberMode.setMessage(Component.literal(noTrainNumber?"自动识别":"设为无车次"));
        numberMode.setTooltip(Tooltip.create(Component.literal(noTrainNumber?"恢复自动识别车次":"清空车次和驾驶席时刻表")));
        String detected=data==null?"":data.detectedNumber();
        fields[9].setHint(Component.literal(noTrainNumber?"无车次":detected.isBlank()?"自动识别":detected));
    }
    private int handleCount(){return data==null?0:data.handles().size();}
    private int brakeCount(){return data==null?0:data.brakeDevices().size();}
    private int businessOffset(){return 160+80+Math.max(1,handleCount())*14+44+Math.max(1,brakeCount())*14;}
    private int offset(int i){return i<8?(i/2)*40:businessOffset()+((i-8)/2)*40;}
    private int maxScroll(){return Math.max(0,businessOffset()+((fields.length-8+1)/2)*40-(h-140));}
    private void positions(){
        scroll=Math.clamp(scroll,0,maxScroll());
        for(int i=0;i<fields.length;i++){fields[i].setY(top+96+offset(i)-scroll);fields[i].visible=fields[i].getY()>=top+96&&fields[i].getY()+18<=top+h-54;}
        numberMode.setY(fields[9].getY());numberMode.visible=fields[9].visible;
        for(int m=0;m<mappingTypes.length;m++){int i=20+m*4;mappingTypes[m].setY(fields[i].getY());mappingTypes[m].visible=fields[i].visible;fields[i].visible=false;}
    }
    @Override public boolean mouseScrolled(double x,double y,double horizontal,double vertical){scroll-=Math.round(vertical*28);positions();return true;}
    private void setFields(TractionSettings s,VehicleParameters p){mode=s.mode();profile=s.sound();internalAts=p.internalAts();
        String[] v={"",Double.toString(s.powerKW()),Double.toString(s.forceKN()),Double.toString(s.brakeKN()),Double.toString(s.maxKmh()),Double.toString(s.responseSeconds()),"",Double.toString(s.adhesion()),p.moduleName(),p.trainNumber(),p.trainName(),p.driverName(),p.trainColor(),Double.toString(p.frontOffset()),Double.toString(p.serviceDeceleration()),p.autoThrottle(),p.autoBrake(),p.autoReverser(),p.atsOutput(),Double.toString(s.maxAcceleration())};
        for(int i=0;i<v.length;i++)if(i!=0&&i!=6)fields[i].setValue(v[i]);
        noTrainNumber=p.noTrainNumber();
        for(int m=0;m<mappingTypes.length;m++){final String channel=ControllerInputMapping.CHANNELS.get(m);var input=p.inputs().stream().filter(a->a.channel().equals(channel)).findFirst().orElseThrow();int i=20+m*4;fields[i].setValue(input.type());fields[i+1].setValue(input.source());fields[i+2].setValue(Double.toString(input.minimum()));fields[i+3].setValue(Double.toString(input.maximum()));}}
    private TractionSettings draft(){return new TractionSettings(mode,number(1),number(2),number(3),number(4),number(5),number(7),number(19),profile);}
    private VehicleParameters parameters(){return new VehicleParameters(value(9),value(10),data!=null && !data.seatDriver().isEmpty() ? loadedParameters.driverName() : value(11),value(12),value(15),value(16),value(17),value(18),number(13),number(14),value(8),mappingDraft(),internalAts,noTrainNumber);}
    private List<ControllerInputMapping> mappingDraft(){var list=new ArrayList<ControllerInputMapping>();for(int m=0;m<mappingTypes.length;m++){int i=20+m*4;list.add(new ControllerInputMapping(ControllerInputMapping.CHANNELS.get(m),value(i),value(i+1),number(i+2),number(i+3)));}return List.copyOf(list);}
    private void cycleType(int m){int i=20+m*4;var types=com.shanhaii.omiyadashpanels.telemetry.InstrumentChannelConfig.DataType.values();int next=0;for(int n=0;n<types.length;n++)if(types[n].getSerializedName().equals(value(i)))next=(n+1)%types.length;var type=types[next];fields[i].setValue(type.getSerializedName());fields[i+1].setValue(type.sourceChannels()[0]);fields[i+2].setValue("0");fields[i+3].setValue(Double.toString(type.defaultMaximum()));update();}
    private String value(int i){return fields[i].getValue();}
    private double number(int i){try{return Double.parseDouble(value(i));}catch(NumberFormatException e){return Double.NaN;}}
    private void send(boolean save,boolean calibrate){
        var settings=save?draft():data==null?TractionSettings.DEFAULT:data.settings();
        var p=save?parameters():data==null?VehicleParameters.DEFAULT:data.parameters();
        if(save&&(!settings.valid()||!p.valid())){result="请输入有限数字；车辆物理参数须大于 0，偏移可为负数";return;}
        if(minecraft==null||minecraft.getConnection()==null)return;
        PacketDistributor.sendToServer(new TractionPackets.Edit(token,revision,save,calibrate,settings,p));ticks=0;
    }
    private void update(){if(enableButton==null)return;enableButton.setMessage(Component.literal("模式："+mode.label));
        enableButton.setTooltip(Tooltip.create(Component.literal(mode.description+"；点击切换，保存后生效")));
        soundButton.setMessage(Component.literal(SOUND[Math.clamp(profile,0,SOUND.length-1)]));
        soundButton.setTooltip(Tooltip.create(Component.literal("原创风格合成音效；减速时随速度降低音调")));
        boolean can=data!=null&&data.editable();numberMode.active=can;updateNumberMode();atsMode.setMessage(Component.literal(internalAts?"ATS-S · 总控内置":"ATS-S · 外置接线"));atsMode.active=enableButton.active=soundButton.active=apply.active=calibrate.active=can;
        atsMode.setTooltip(Tooltip.create(Component.literal("选择 ATS 实现方式。将本务驾驶台的保持开关接到 ats_enable，0 或未接线时关闭，1–15 时开启。")));
        boolean stale=data!=null&&data.revision()!=revision;
        apply.setMessage(Component.literal(stale?"载入同车新参数":"保存车辆参数"));if(stale){apply.active=true;calibrate.active=false;}
        for(int i=0;i<fields.length;i++)if(i!=0&&i!=6){
            boolean used=i>=8||(i==3||i==7?mode!=TractionSettings.Mode.NONE:mode==TractionSettings.Mode.FULL);
            fields[i].setEditable(can&&used && (i!=11 || data.seatDriver().isEmpty()));
            fields[i].setTooltip(Tooltip.create(Component.literal(LABEL[i]+(!used?"；当前模式不使用此参数":i<8||i==13||i==14||i==19?"；支持小数和科学计数法":""))));
        }
        for(int m=0;m<mappingTypes.length;m++){mappingTypes[m].active=can;mappingTypes[m].setMessage(Component.literal(switch(value(20+m*4)){case "legacy"->"原始 0–15 信号";case "pressure"->"压力 · kPa";case "speed"->"速度 · km/h";case "voltage"->"电压 · V";case "current"->"电流 · A";case "custom"->"自定义";default->"正在读取…";}));}
    }
    private void back(boolean source){if(monitor==null)return;keepSession=true;monitor.vehicleReturn(source);minecraft.setScreen(monitor);}
    @Override public void tick(){super.tick();if(minecraft==null||minecraft.level==null||minecraft.player==null){onClose();return;}if(++ticks>=10)send(false,false);}
    @Override public void renderBackground(GuiGraphics g,int x,int y,float p){}
    @Override public void render(GuiGraphics g,int x,int y,float p){
        g.fill(0,0,width,height,0xB012171C);g.fill(left,top,left+w,top+h,0xFF20272D);g.fill(left,top,left+w,top+25,0xFF303E49);
        g.drawString(font,title,left+9,top+8,0xFFFFFF,false);int col=(w-24)/2;
        for(int i=0;i<fields.length;i++)if(fields[i].visible||(i>=20&&(i-20)%4==0&&mappingTypes[(i-20)/4].visible))g.drawString(font,LABEL[i],left+8+(i%2)*(col+8),fields[i].getY()-11,0x9EBCCD,false);
        int y0=top+84+160-scroll;
        if(data!=null){var s=data.status();
            bodyLine(g,String.format(Locale.ROOT,"转向架 %d（动力 %d）  速度 %.1f km/h  BC / IBC %.0f / %.0f kPa",s.bogeys(),s.powered(),s.speedKmh(),s.bc(),s.ibc()),y0,0xCCE2EA);
            bodyLine(g,String.format(Locale.ROOT,"牵引 %.2f kN  制动 %.2f kN  前方 %s · %s",s.tractionKN(),s.brakeKN(),s.forward(),s.message()),y0+14,0xCCE2EA);
        }
        bodyLine(g,"本驾驶位识别到的手柄（★ 自动控制采用；"+(mode==TractionSettings.Mode.NONE?"原生红石制动":"制动力读取本车 BC")+"）",y0+34,0xF1D9A0);
        if(data==null||data.handles().isEmpty())bodyLine(g,"未识别：请把总控与驾驶台唯一绑定到同一座椅",y0+50,0xDCA0A0);
        else for(int i=0;i<data.handles().size();i++){
            var v=data.handles().get(i);String line=(v.selected()?"★ ":"· ")+v.role()+"  "+v.name()+"  ["+v.position()+"]  挡位 "+(int)v.positionValue();
            if(v.role().equals("牵引"))line+=mode==TractionSettings.Mode.FULL?String.format(Locale.ROOT,"  限速 %.1f km/h",v.ceiling()):"  原生应力驱动";
            bodyLine(g,line,y0+50+i*14,v.selected()?0x9EE0C4:0xBAC9D0);
        }
        int brakeY=y0+60+Math.max(1,handleCount())*14;
        bodyLine(g,"本车制动设备 · "+(data==null?"正在读取…":data.pressureStatus()),brakeY,0xF1D9A0);
        if(brakeCount()==0)bodyLine(g,"未识别到制动设备",brakeY+16,0xDCA0A0);
        else for(int i=0;i<brakeCount();i++)bodyLine(g,data.brakeDevices().get(i),brakeY+16+i*14,0xBAC9D0);
        bodyLine(g,"总控标识与自动驾驶参数",top+84+businessOffset()-17-scroll,0xF1D9A0);
        if(maxScroll()>0){g.drawString(font,"滚轮查看更多",left+w-90,top+8,0x9EBCCD,false);
            int range=h-144,bar=Math.max(12,range*range/(range+maxScroll()));int by=top+84+(range-bar)*scroll/Math.max(1,maxScroll());g.fill(left+w-4,by,left+w-2,by+bar,0xFF718B9B);}
        if(result.isBlank()&&data!=null)line(g,"车次匹配 · "+data.serviceMatch(),top+h-42,data.serviceMatch().startsWith("未匹配")?0xE8BC84:0x9EE0C4);
        else line(g,result,top+h-42,0xE8D299);super.render(g,x,y,p);
    }
    private void bodyLine(GuiGraphics g,String s,int y,int color){if(y>=top+84&&y+10<=top+h-54)line(g,s,y,color);}
    private void line(GuiGraphics g,String s,int y,int color){g.drawString(font,font.plainSubstrByWidth(s,w-16),left+8,y,color,false);}
    @Override public void removed(){if(!keepSession&&minecraft!=null&&minecraft.getConnection()!=null)PacketDistributor.sendToServer(new TrainControlPackets.Query(token,0,false,0,1,"",true));super.removed();}
    @Override public boolean isPauseScreen(){return false;}
}

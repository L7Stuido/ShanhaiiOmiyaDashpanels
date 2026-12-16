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

/** Property inspector. Draft fields outlive category changes and telemetry refreshes. */
public final class TrainVehicleScreen extends Screen {
    private static final String[] SOUND={"EF63 · 直流电机","189 系 · 直流电机","京急新 1000 · 西门子 GTO","HXD1B · IGBT","柴油机","静音"};
    private static final String[] LABEL={"物理体质量","额定功率","最大牵引力","400 kPa 制动力","最高速度","牵引建立时间","线路坡度","轮轨黏着系数","总控元件名称","车次","列车名称","司机名称","列车颜色","车头停车基准偏移","最大减速度","牵引元件","制动元件","换向器元件","ATS 输出元件","最大加速度"};
    private static final String[] UNIT={"t","kW","kN","kN","km/h","s","‰","","","","","","","m","m/s²","","","","","m/s²"};
    private static final String[] CHANNEL={"重联模式","自动驾驶","紧急输入","解除确认","录制输入","ATS 确认","ATS 复位","ATS 开关"};
    private static final String[] MAPPING={"数据类型","源通道","量程下限","量程上限"};
    private static final String[] PAGES={"动力与制动","列车信息","驾驶与 ATS","输入映射","实时监测"};
    private final UUID token;
    private final TrainControlScreen monitor;
    private final ControllerWidgets.Field[] fields=new ControllerWidgets.Field[20+4*ControllerInputMapping.CHANNELS.size()];
    private final ControllerWidgets.Action[] tabs=new ControllerWidgets.Action[PAGES.length], channels=new ControllerWidgets.Action[CHANNEL.length];
    private final List<ControllerWidgets.Action> choices=new ArrayList<>();
    private ControllerWidgets.Action choosing;
    private final List<Caption> captions=new ArrayList<>();
    private final List<Slot> slots=new ArrayList<>();
    private record Caption(int x,int y,int width,String text,int color,boolean divider){}
    private record Slot(AbstractWidget widget,int x,int y,int width){}
    private TractionPackets.Data data;
    private TractionSettings loadedSettings;
    private VehicleParameters loadedParameters;
    private boolean keepSession,loaded,internalAts,noTrainNumber;
    private boolean steam;
    private TractionSettings.Mode mode=TractionSettings.Mode.NONE;
    private int profile=3,left,top,w,h,ticks,revision,page,channel,scroll,contentX,contentWidth,viewport,viewHeight,cursor;
    private boolean dragging;
    private AbstractWidget requestedFocus;
    private int dragOffset;
    private ControllerWidgets.Action powerType,atsMode,numberMode,enableButton,soundButton,apply,calibrate,type;
    private String result="";
    private boolean updatingFields;
    public TrainVehicleScreen(UUID token,TrainControlScreen monitor){super(Component.literal("列车总控制器"));this.token=token;this.monitor=monitor;}
    public static void receive(TractionPackets.Data p){if(Minecraft.getInstance().screen instanceof TrainVehicleScreen s&&s.token.equals(p.token()))s.accept(p);}
    private boolean dirty(){return loaded&&(!draft().equals(loadedSettings)||!parameters().equals(loadedParameters));}
    private void accept(TractionPackets.Data p){
        boolean changed=dirty();
        data=p;
        if(!loaded||p.applied()||p.revision()!=revision&&!changed)loadSettings(p);
        if(!p.result().isEmpty())result=p.result();
        fields[10].setHint(Component.literal(p.detectedName().isBlank()?"自动识别":p.detectedName()));
        fields[12].setHint(Component.literal(p.detectedColor().isBlank()?"自动识别":p.detectedColor()));
        fields[0].setValue(format("%.3f",p.status().massT()));
        fields[6].setValue(format("%.1f",p.status().grade()));
        update();layoutPage();
    }
    private static String format(String pattern,Object... args){return String.format(Locale.ROOT,pattern,args);}
    private void loadSettings(TractionPackets.Data p){
        loaded=true;revision=p.revision();loadedSettings=p.settings();loadedParameters=p.parameters();updatingFields=true;
        try{setFields(p.settings(),p.parameters());}finally{updatingFields=false;}
    }
    private ControllerWidgets.Action action(String name,Runnable run){
        return addRenderableWidget(new ControllerWidgets.Action(Component.literal(name),b->run.run()));
    }
    private void place(AbstractWidget widget,int x,int y,int width){
        widget.setRectangle(width,20,x,y);
    }
    @Override protected void init(){
        keepSession=false;choosing=null;choices.clear();
        w=Math.min(744,width-12);h=Math.min(478,height-12);left=(width-w)/2;top=(height-h)/2;
        int side=w<435?79:119;
        contentX=left+side+(w<435?9:17);contentWidth=left+w-14-contentX;
        viewport=top+61;viewHeight=h-96;
        var local=action("本车元件",()->back(false));
        var source=action("源车元件",()->back(true));
        place(local,left+w-145,top+5,66);place(source,left+w-74,top+5,66);
        local.active=source.active=monitor!=null;
        for(int i=0;i<PAGES.length;i++){
            final int id=i;
            tabs[i]=action(PAGES[i],()->{page=id;choosing=null;scroll=0;setFocused(null);layoutPage();});
            tabs[i].navigation=true;
            place(tabs[i],left+4,top+54+i*23,side-8);
        }
        for(int i=0;i<fields.length;i++){
            String value=fields[i]==null?"":fields[i].getValue();
            String label=i<20?LABEL[i]:MAPPING[(i-20)%4];
            fields[i]=addRenderableWidget(new ControllerWidgets.Field(font,Component.literal(label),i<20?UNIT[i]:""));
            fields[i].setMaxLength(128);fields[i].setValue(value);
            if(i!=0&&i!=6)fields[i].setResponder(v->edited());
        }
        fields[9].setResponder(value->{noTrainNumber=value.isBlank();edited();updateNumberMode();});
        for(int i:new int[]{15,16,17})fields[i].setHint(Component.literal("自动识别"));
        enableButton=action("",()->toggleChoices(enableButton));
        powerType=action("",()->{steam=!steam;edited();update();});
        atsMode=action("",()->{internalAts=!internalAts;edited();update();});
        soundButton=action("",()->toggleChoices(soundButton));
        numberMode=action("",()->{boolean next=!noTrainNumber;fields[9].setValue("");noTrainNumber=next;updateNumberMode();});
        for(int i=0;i<CHANNEL.length;i++){
            final int id=i;
            channels[i]=action(CHANNEL[i],()->{channel=id;choosing=null;update();layoutPage();});
        }
        type=action("",()->toggleChoices(type));
        for(int i=0;i<Math.max(SOUND.length,DATA_TYPES.length);i++){
            int index=i;choices.add(action("",()->selectChoice(index)));
        }
        for(var control:List.of(enableButton,soundButton,type))control.selector=true;
        calibrate=action("校准座椅前方",()->send(false,true));
        apply=action("保存更改",this::save);apply.primary=true;
        apply.setTooltip(Tooltip.create(Component.literal("保存车辆配置  ·  Ctrl+S")));
        place(apply,left+w-147,top+h-26,79);place(action("完成",this::onClose),left+w-63,top+h-26,55);
        update();layoutPage();send(false,false);
    }
    private void edited(){if(!updatingFields)result="";}
    @Override public boolean keyPressed(int key,int scan,int mods){
        if(key==org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE&&choosing!=null){toggleChoices(choosing);return true;}
        if(key==org.lwjgl.glfw.GLFW.GLFW_KEY_S&&hasControlDown()&&apply.active){save();return true;}
        if(key==org.lwjgl.glfw.GLFW.GLFW_KEY_TAB){
            int step=hasShiftDown()?-1:1;
            for(int i=0;i<slots.size();i++)if(slots.get(i).widget==getFocused()){
                for(int j=i+step;j>=0&&j<slots.size();j+=step){
                    var next=slots.get(j);
                    if(!next.widget.active||next.widget instanceof ControllerWidgets.Field f&&!f.writable)continue;
                    if(next.y-scroll<12)scroll=Math.max(0,next.y-12);
                    else if(next.y-scroll+20>viewHeight)scroll=next.y+23-viewHeight;
                    layoutPage();setFocused(next.widget);return true;
                }
                break;
            }
        }
        return super.keyPressed(key,scan,mods);
    }
    private void save(){
        if(data!=null&&data.revision()!=revision){loadSettings(data);result="已载入同车最新参数";update();layoutPage();}
        else send(true,false);
    }
    private void updateNumberMode(){
        if(numberMode==null)return;
        numberMode.setMessage(Component.literal(noTrainNumber?"恢复自动":"设为无车次"));
        String n=data==null?"":data.detectedNumber();
        fields[9].setHint(Component.literal(noTrainNumber?"无车次":n.isBlank()?"自动识别":n));
    }
    private void layoutPage(){
        captions.clear();slots.clear();cursor=2;
        for(var f:fields)f.visible=false;
        for(var button:List.of(powerType,atsMode,enableButton,soundButton,calibrate,numberMode,type))button.visible=false;
        for(var b:channels)b.visible=false;
        for(var b:choices)b.visible=false;
        for(int i=0;i<tabs.length;i++)tabs[i].selected=i==page;
        switch(page){
            case 0 -> {
                pair("模拟模式",enableButton,"运行音效",soundButton);
                choiceRows();
                property("动力类型",powerType,contentX,contentWidth);cursor+=26;
                group("牵引");pair(1,2);pair(19,5);pair(4,7);
                group("制动");pair(14,3);
            }
            case 1 -> {
                group("运行标识");property("车次",fields[9],contentX,contentWidth-77);
                slot(numberMode,contentX+contentWidth-73,cursor+12,73);cursor+=39;
                pair(10,12);
                if(data!=null&&!data.seatDriver().isEmpty()){
                    paragraph("当前司机　"+data.seatDriver(),ControllerWidgets.TEXT);
                }else single(11);
                group("控制器");single(8);
                if(data!=null)paragraph(data.serviceMatch(),ControllerWidgets.MUTED);
            }
            case 2 -> {
                group("自动驾驶");pair(15,16);pair(17,13);
                group("ATS 防护");pair("实现方式",atsMode,LABEL[18],fields[18]);
                group("驾驶位方向");slot(calibrate,contentX,cursor,Math.min(140,contentWidth));cursor+=26;
            }
            case 3 -> {
                int cols=contentWidth>=375?4:3;
                int cell=(contentWidth-(cols-1)*4)/cols;
                for(int i=0;i<channels.length;i++){
                    channels[i].selected=i==channel;
                    slot(channels[i],contentX+(i%cols)*(cell+4),cursor+i/cols*24,cell);
                }
                cursor+=((channels.length+cols-1)/cols)*24+7;
                group(CHANNEL[channel]+"  /  "+ControllerInputMapping.CHANNELS.get(channel));
                int id=20+channel*4;
                pair(MAPPING[0],type,MAPPING[1],fields[id+1]);
                choiceRows();
                pair(MAPPING[2],fields[id+2],MAPPING[3],fields[id+3]);
            }
            case 4 -> {
                pair(0,6);
                if(data==null){paragraph("正在读取遥测…",ControllerWidgets.MUTED);break;}
                var s=data.status();
                paragraph(format("速度 %.1f km/h    牵引 %.2f kN    制动 %.2f kN",s.speedKmh(),s.tractionKN(),s.brakeKN()),ControllerWidgets.TEXT);
                paragraph(format("转向架 %d（动力 %d）    BC / IBC %.0f / %.0f kPa",s.bogeys(),s.powered(),s.bc(),s.ibc()),ControllerWidgets.TEXT);
                paragraph("前方 "+s.forward()+"  ·  "+s.message(),ControllerWidgets.MUTED);
                group("驾驶位手柄");
                if(data.handles().isEmpty())paragraph("未识别到手柄，请检查驾驶台的座椅绑定",ControllerWidgets.WARN);
                for(var v:data.handles()){
                    String line=(v.selected()?"★ ":"")+v.role()+"  "+v.name()+"  ["+v.position()+"]  挡位 "+(int)v.positionValue();
                    if(v.role().equals("牵引"))line+=mode==TractionSettings.Mode.FULL?format("  限速 %.1f km/h",v.ceiling()):"  原生应力驱动";
                    paragraph(line,v.selected()?ControllerWidgets.GREEN:ControllerWidgets.MUTED);
                }
                group("本车制动设备");paragraph(data.pressureStatus(),ControllerWidgets.TEXT);
                for(String device:data.brakeDevices())paragraph(device,ControllerWidgets.MUTED);
            }
        }
        scroll=Math.clamp(scroll,0,maxScroll());
        for(var s:slots){
            int y=viewport+s.y-scroll;
            place(s.widget,s.x,y,s.width);
            s.widget.visible=y>=viewport && y+20<=viewport+viewHeight;
        }
        if(getFocused() instanceof AbstractWidget a&&!a.visible)setFocused(null);
    }
    private void group(String title){
        captions.add(new Caption(contentX,cursor+4,contentWidth,title,ControllerWidgets.ACCENT,true));cursor+=23;
    }
    private void paragraph(String value,int color){
        for(var line:font.getSplitter().splitLines(value,contentWidth,net.minecraft.network.chat.Style.EMPTY)){
            captions.add(new Caption(contentX,cursor,contentWidth,line.getString(),color,false));cursor+=13;
        }
        cursor+=4;
    }
    private void slot(AbstractWidget widget,int x,int y,int width){slots.add(new Slot(widget,x,y,width));}
    private void property(String name,AbstractWidget widget,int x,int width){
        captions.add(new Caption(x,cursor,width,name,ControllerWidgets.MUTED,false));
        slot(widget,x,cursor+12,width);
    }
    private void single(int i){property(LABEL[i],fields[i],contentX,contentWidth);cursor+=40;}
    private void pair(int i,int j){pair(LABEL[i],fields[i],LABEL[j],fields[j]);}
    private void pair(String a,AbstractWidget first,String b,AbstractWidget second){
        if(contentWidth<230){
            property(a,first,contentX,contentWidth);cursor+=38;property(b,second,contentX,contentWidth);
        }else{
            int half=(contentWidth-12)/2;
            property(a,first,contentX,half);property(b,second,contentX+half+12,contentWidth-half-12);
        }
        cursor+=40;
    }
    private int maxScroll(){return Math.max(0,cursor-viewHeight+2);}
    private int thumbHeight(){return Math.max(12,viewHeight*viewHeight/(viewHeight+maxScroll()));}
    private int thumbY(){return viewport+(viewHeight-thumbHeight())*scroll/Math.max(1,maxScroll());}
    @Override public boolean mouseScrolled(double x,double y,double horizontal,double vertical){
        if(x<contentX-6||x>left+w||y<viewport||y>viewport+viewHeight)return super.mouseScrolled(x,y,horizontal,vertical);
        scroll-=Math.round(vertical*28);layoutPage();return true;
    }
    @Override public boolean mouseClicked(double x,double y,int button){
        if(button==0&&maxScroll()>0&&x>=left+w-11&&x<left+w&&y>=viewport&&y<=viewport+viewHeight){
            dragging=true;dragOffset=y>=thumbY()&&y<thumbY()+thumbHeight()?(int)y-thumbY():thumbHeight()/2;
            dragScroll(y);return true;
        }
        requestedFocus=null;
        boolean handled=super.mouseClicked(x,y,button);
        if(requestedFocus!=null){setFocused(requestedFocus);requestedFocus=null;}
        return handled;
    }
    private void dragScroll(double y){scroll=(int)((y-viewport-dragOffset)*maxScroll()/Math.max(1,viewHeight-thumbHeight()));layoutPage();}
    @Override public boolean mouseDragged(double x,double y,int b,double dx,double dy){if(dragging){dragScroll(y);return true;}return super.mouseDragged(x,y,b,dx,dy);}
    @Override public boolean mouseReleased(double x,double y,int b){if(dragging){dragging=false;return true;}return super.mouseReleased(x,y,b);}
    private void setFields(TractionSettings s,VehicleParameters p){steam=s.steam();mode=s.mode();profile=s.sound();internalAts=p.internalAts();
        String[] v={"",Double.toString(s.powerKW()),Double.toString(s.forceKN()),Double.toString(s.brakeKN()),Double.toString(s.maxKmh()),Double.toString(s.responseSeconds()),"",Double.toString(s.adhesion()),p.moduleName(),p.trainNumber(),p.trainName(),p.driverName(),p.trainColor(),Double.toString(p.frontOffset()),Double.toString(p.serviceDeceleration()),p.autoThrottle(),p.autoBrake(),p.autoReverser(),p.atsOutput(),Double.toString(s.maxAcceleration())};
        for(int i=0;i<v.length;i++)if(i!=0&&i!=6)fields[i].setValue(v[i]);
        noTrainNumber=p.noTrainNumber();
        for(int m=0;m<CHANNEL.length;m++){final String channel=ControllerInputMapping.CHANNELS.get(m);var input=p.inputs().stream().filter(a->a.channel().equals(channel)).findFirst().orElseThrow();int i=20+m*4;fields[i].setValue(input.type());fields[i+1].setValue(input.source());fields[i+2].setValue(Double.toString(input.minimum()));fields[i+3].setValue(Double.toString(input.maximum()));}}
    private TractionSettings draft(){return new TractionSettings(mode,number(1),number(2),number(3),number(4),number(5),number(7),number(19),profile,steam);}
    private VehicleParameters parameters(){return new VehicleParameters(value(9),value(10),data!=null && !data.seatDriver().isEmpty() ? loadedParameters.driverName() : value(11),value(12),value(15),value(16),value(17),value(18),number(13),number(14),value(8),mappingDraft(),internalAts,noTrainNumber);}
    private List<ControllerInputMapping> mappingDraft(){var list=new ArrayList<ControllerInputMapping>();for(int m=0;m<CHANNEL.length;m++){int i=20+m*4;list.add(new ControllerInputMapping(ControllerInputMapping.CHANNELS.get(m),value(i),value(i+1),number(i+2),number(i+3)));}return List.copyOf(list);}
    private static final com.shanhaii.omiyadashpanels.telemetry.InstrumentChannelConfig.DataType[] DATA_TYPES=
            com.shanhaii.omiyadashpanels.telemetry.InstrumentChannelConfig.DataType.values();
    private static String typeName(String type){return switch(type){
        case "legacy"->"原始 0–15";case "pressure"->"压力 · kPa";case "speed"->"速度 · km/h";
        case "voltage"->"电压 · V";case "current"->"电流 · A";case "custom"->"自定义";default->"正在读取…";
    };}
    private void toggleChoices(ControllerWidgets.Action owner){
        choosing=choosing==owner?null:owner;layoutPage();
    }
    private void choiceRows(){
        if(choosing==null)return;
        String[] labels=choosing==soundButton?SOUND:choosing==enableButton?
                Arrays.stream(TractionSettings.Mode.values()).map(m->m.label).toArray(String[]::new):
                Arrays.stream(DATA_TYPES).map(t->typeName(t.getSerializedName())).toArray(String[]::new);
        int widest=Arrays.stream(labels).mapToInt(font::width).max().orElse(0)+14;
        int cols=Math.clamp((contentWidth+4)/(widest+4),1,labels.length);
        int cell=(contentWidth-(cols-1)*4)/cols;
        for(int i=0;i<labels.length;i++){
            var item=choices.get(i);item.setMessage(Component.literal(labels[i]));item.selected=labels[i].equals(choosing.getMessage().getString());
            slot(item,contentX+i%cols*(cell+4),cursor+i/cols*23,cell);
        }
        cursor+=((labels.length+cols-1)/cols)*23+3;
    }
    private void selectChoice(int index){
        if(choosing==null||!choosing.active)return;
        if(choosing==enableButton)mode=TractionSettings.Mode.values()[index];
        else if(choosing==soundButton)profile=index;
        else{
            int i=20+4*channel;var choice=DATA_TYPES[index];
            if(!choice.getSerializedName().equals(value(i))){
                fields[i].setValue(choice.getSerializedName());fields[i+1].setValue(choice.sourceChannels()[0]);
                fields[i+2].setValue("0");fields[i+3].setValue(Double.toString(choice.defaultMaximum()));
            }
        }
        var owner=choosing;choosing=null;edited();update();layoutPage();focusAfterAction(owner);
    }
    private String value(int i){return fields[i].getValue();}
    private double number(int i){try{return Double.parseDouble(value(i));}catch(NumberFormatException e){return Double.NaN;}}
    private void send(boolean save,boolean calibrate){
        var settings=save?draft():data==null?TractionSettings.DEFAULT:data.settings();
        var p=save?parameters():data==null?VehicleParameters.DEFAULT:data.parameters();
        if(save&&(!settings.valid()||!p.valid())){showInvalid();return;}
        if(minecraft==null||minecraft.getConnection()==null)return;
        PacketDistributor.sendToServer(new TractionPackets.Edit(token,revision,save,calibrate,settings,p));ticks=0;
    }
    private void showInvalid(){
        int field=-1;choosing=null;
        for(int i:new int[]{1,2,19,5,4,7,14,3}){
            if(!Double.isFinite(number(i))||number(i)<=0){field=i;page=0;break;}
        }
        if(field>=0)result=LABEL[field]+"须为大于零的有限数值";
        else if(!Double.isFinite(number(13))){field=13;page=2;result="停车偏移须为有限数值";}
        else{
            for(int i=0;i<CHANNEL.length;i++)if(!mappingDraft().get(i).valid()){
                page=3;channel=i;int lower=20+i*4+2;field=Double.isFinite(number(lower))?lower+1:lower;result=CHANNEL[i]+"的量程须为有限数值，且上限大于下限";break;
            }
        }
        if(field<0){result="请检查列车配置中的无效值";return;}
        scroll=0;update();layoutPage();
        for(var slot:slots)if(slot.widget==fields[field]){scroll=Math.max(0,slot.y-16);break;}
        layoutPage();focusAfterAction(fields[field]);
    }
    private void focusAfterAction(AbstractWidget widget){
        // Mouse dispatch normally returns focus to the button after its callback.
        requestedFocus=widget;
        setFocused(widget);
    }
    private void update(){
        boolean can=data!=null&&data.editable();
        powerType.setMessage(Component.literal(steam?"蒸汽机车 STEAM":"标准牵引"));
        enableButton.setMessage(Component.literal(mode.label));
        enableButton.setTooltip(Tooltip.create(Component.literal(mode.description)));
        atsMode.setMessage(Component.literal(internalAts?"总控内置":"外置接线"));
        atsMode.setTooltip(Tooltip.create(Component.literal("本务驾驶台的保持开关接到 ats_enable，0 关闭，1–15 开启")));
        soundButton.setMessage(Component.literal(SOUND[Math.clamp(profile,0,SOUND.length-1)]));
        boolean stale=data!=null&&data.revision()!=revision;
        apply.setMessage(Component.literal(stale?"载入新参数":"保存更改"));
        apply.active=can||stale;
        calibrate.active=can&&!stale;
        powerType.active=numberMode.active=enableButton.active=soundButton.active=atsMode.active=type.active=can;
        updateNumberMode();
        type.setMessage(Component.literal(typeName(value(20+channel*4))));
        if(!can)choosing=null;
        for(int i=0;i<fields.length;i++){
            boolean used=i>=8||(i==3||i==7?mode!=TractionSettings.Mode.NONE:mode==TractionSettings.Mode.FULL);
            boolean live=i==0||i==6;
            fields[i].setEditable(can&&used&&!live&&(i!=11||data.seatDriver().isEmpty()));
            String help=live?"物理体实时读数":!used?"当前模拟模式不使用此参数":"";
            if(help.isEmpty()&&i==9)help="留空可自动识别，也可明确设为无车次";
            if(help.isEmpty()&&i>=15&&i<=17)help="填入驾驶台元件名称，留空时自动识别";
            fields[i].setTooltip(help.isEmpty()?null:Tooltip.create(Component.literal(help)));
        }
    }
    private void back(boolean source){
        if(monitor!=null){keepSession=true;monitor.vehicleReturn(source);minecraft.setScreen(monitor);}
    }
    @Override public void tick(){
        super.tick();
        if(minecraft==null||minecraft.level==null||minecraft.player==null){onClose();return;}
        if(++ticks>=10)send(false,false);
    }
    @Override public void renderBackground(GuiGraphics g,int x,int y,float p){}
    @Override public void render(GuiGraphics g,int x,int y,float partial){
        int rail=tabs[0].getWidth()+8;
        g.fill(0,0,width,height,0x980d1015);
        g.fill(left+2,top+3,left+w+2,top+h+3,0x66000000);
        g.fill(left,top,left+w,top+h,ControllerWidgets.BODY);
        g.fill(left,top,left+w,top+30,ControllerWidgets.FRAME);
        g.fill(left,top+30,left+rail,top+h-31,ControllerWidgets.HEADER);
        g.fill(left+rail,top+30,left+rail+1,top+h-31,ControllerWidgets.LINE);
        ControllerWidgets.sliders(g,left+11,top+11);
        g.drawString(font,title,left+32,top+11,ControllerWidgets.TEXT,false);
        g.drawString(font,"车辆配置",left+12,top+38,ControllerWidgets.MUTED,false);
        g.drawString(font,PAGES[page],contentX,top+41,ControllerWidgets.TEXT,false);
        g.fill(contentX,top+54,left+w-14,top+55,ControllerWidgets.LINE);
        if(data!=null&&h>275){
            int sy=top+h-81;
            g.fill(left+10,sy-9,left+rail-10,sy-8,ControllerWidgets.LINE);
            String name=value(10).isBlank()?data.detectedName():value(10);
            String service=noTrainNumber?"无车次":value(9).isBlank()?data.detectedNumber():value(9);
            ControllerWidgets.label(g,font,name.isBlank()?data.parameters().moduleName():name,left+12,sy,rail-22,ControllerWidgets.TEXT);
            ControllerWidgets.label(g,font,service,left+12,sy+15,rail-22,ControllerWidgets.MUTED);
        }
        g.enableScissor(contentX,viewport,left+w-11,viewport+viewHeight);
        for(var c:captions){
            int cy=viewport+c.y-scroll;
            if(cy+10<viewport||cy>=viewport+viewHeight)continue;
            ControllerWidgets.label(g,font,c.text,c.x,cy,c.width,c.color);
            int after=c.x+font.width(c.text)+8;
            if(c.divider&&after<c.x+c.width)g.fill(after,cy+4,c.x+c.width,cy+5,ControllerWidgets.LINE);
        }
        g.disableScissor();
        if(maxScroll()>0){
            g.fill(left+w-7,viewport,left+w-4,viewport+viewHeight,ControllerWidgets.HEADER);
            g.fill(left+w-7,thumbY(),left+w-4,thumbY()+thumbHeight(),0xff758296);
        }
        int fy=top+h-31;
        g.fill(left,fy,left+w,top+h,ControllerWidgets.FRAME);
        g.fill(left,fy,left+w,fy+1,ControllerWidgets.LINE);
        boolean changed=dirty(), stale=loaded&&data.revision()!=revision;
        String status=stale?"同车参数已更新，草稿已保留":!loaded?"读取中…":!result.isEmpty()?result:!data.editable()?"只读":changed?"有未保存的更改":"已同步";
        int light=changed||stale?ControllerWidgets.WARN:loaded?ControllerWidgets.GREEN:ControllerWidgets.MUTED;
        g.fill(left+11,fy+14,left+15,fy+18,light);
        ControllerWidgets.label(g,font,status,left+21,fy+12,w-177,ControllerWidgets.MUTED);
        g.renderOutline(left,top,w,h,ControllerWidgets.LINE);
        super.render(g,x,y,partial);
        if(x>=left+6&&x<left+w-153&&y>=fy&&y<top+h&&font.width(status)>w-177)
            g.renderTooltip(font,font.split(Component.literal(status),Math.min(width-20,300)),x,y);
    }
    @Override public void removed(){if(!keepSession&&minecraft!=null&&minecraft.getConnection()!=null)PacketDistributor.sendToServer(new TrainControlPackets.Query(token,0,false,0,1,"",true));super.removed();}
    @Override public boolean isPauseScreen(){return false;}
}

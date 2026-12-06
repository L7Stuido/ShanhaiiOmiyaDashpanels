package com.shanhaii.omiyadashpanels.trainpack;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.rcon.RconConsoleSource;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;

public final class VehiclePackPolicy {
    private final Path dir;
    VehiclePackPolicy(Path dir){this.dir=dir;}
    static VehiclePackPolicy server(){return new VehiclePackPolicy(FMLPaths.CONFIGDIR.get().resolve("omiya-vehicle-packs"));}
    private Path grantFile(UUID user){return dir.resolve("awop").resolve(user+".properties");}
    boolean plain(UUID user){return Files.isRegularFile(grantFile(user));}
    void grant(UUID user,String name)throws IOException{
        if(!plain(user))write(grantFile(user),Map.of("player",name,"uuid",user.toString()));
    }
    void revoke(UUID user)throws IOException{Files.deleteIfExists(grantFile(user));}
    private Path record(UUID id){return dir.resolve("passwords").resolve(id+".properties");}
    private static void write(Path path,Map<String,String> fields)throws IOException{
        var props=new Properties();props.putAll(fields);var out=new StringWriter();props.store(out,null);
        VehiclePackInstaller.writeNew(path,out.toString().getBytes(StandardCharsets.UTF_8));
    }
    byte[] protect(byte[] zip,UUID player,String playerName,String packName)throws IOException{
        if(plain(player))return zip;
        UUID id=UUID.randomUUID();String password=LockedVehiclePack.password();
        byte[] locked=LockedVehiclePack.lock(zip,id,password.toCharArray());
        write(record(id),Map.of("password",password,"name",packName,"player",playerName,"uuid",player.toString(),"created",Instant.now().toString()));
        return locked;
    }
    Properties lookup(UUID id)throws IOException{
        var props=new Properties();try(var in=Files.newBufferedReader(record(id))){props.load(in);}return props;
    }
    static boolean console(CommandSourceStack s){return s.getEntity()==null && (s.source==s.getServer() || s.source instanceof RconConsoleSource);}
    public static void commands(RegisterCommandsEvent e){
        e.getDispatcher().register(Commands.literal("awop").requires(VehiclePackPolicy::console)
                .then(Commands.argument("player",StringArgumentType.word()).executes(ctx->changeGrant(ctx,true))));
        var admin=Commands.literal("awpack").requires(VehiclePackPolicy::console);
        admin.then(Commands.literal("revoke").then(Commands.argument("player",StringArgumentType.word()).executes(ctx->changeGrant(ctx,false))));
        admin.then(Commands.literal("password").then(Commands.argument("id",UuidArgument.uuid()).executes(ctx->{
            try{
                var props=server().lookup(UuidArgument.getUuid(ctx,"id"));
                ctx.getSource().sendSuccess(()->Component.literal(props.getProperty("name")+" · "+props.getProperty("player")+" · 密码 "+props.getProperty("password")),false);
                return 1;
            }catch(IOException ex){ctx.getSource().sendFailure(Component.literal("未找到此车包的密码记录"));return 0;}
        })));
        e.getDispatcher().register(admin);
    }
    private static int changeGrant(CommandContext<CommandSourceStack> ctx,boolean grant){
        String name=StringArgumentType.getString(ctx,"player");var src=ctx.getSource();UUID id;
        try{id=UUID.fromString(name);}
        catch(IllegalArgumentException notUuid){
            var user=src.getServer().getPlayerList().getPlayerByName(name);
            var cache=src.getServer().getProfileCache();
            id=user!=null?user.getUUID():cache==null?null:cache.get(name).map(com.mojang.authlib.GameProfile::getId).orElse(null);
        }
        if(id==null){src.sendFailure(Component.literal("找不到该玩家，请输入玩家 UUID"));return 0;}
        try{
            if(grant)server().grant(id,name);else server().revoke(id);
            src.sendSuccess(()->Component.literal(name+(grant?" 已获准导出无密码车包":" 已恢复导出加密车包")),false);return 1;
        }catch(IOException ex){src.sendFailure(Component.literal("写入车包权限配置失败"));return 0;}
    }
}

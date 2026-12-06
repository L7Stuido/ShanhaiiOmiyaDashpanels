package com.shanhaii.omiyadashpanels.trainpack;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.zip.*;
import javax.crypto.*;
import javax.crypto.spec.*;

/** A ZIP containing only an authenticated ciphertext. No blueprint or asset is published separately. */
public final class LockedVehiclePack {
    private static final String PREFIX="omiya-locked-v1/";
    private static final SecureRandom RANDOM=new SecureRandom();
    public static final int MAX_ARCHIVE=VehiclePack.MAX_ZIP+1024;
    private LockedVehiclePack(){}

    static String password(){
        return Base64.getUrlEncoder().withoutPadding().encodeToString(random(18));
    }
    private static byte[] random(int length){byte[] data=new byte[length];RANDOM.nextBytes(data);return data;}

    public static UUID id(byte[] archive)throws IOException {
        try(var zip=new ZipInputStream(new ByteArrayInputStream(archive))){
            var entry=zip.getNextEntry();
            if(entry==null || !entry.getName().startsWith(PREFIX))return null;
            String text=entry.getName().substring(PREFIX.length());
            try{var id=UUID.fromString(text);if(id.toString().equals(text))return id;}
            catch(IllegalArgumentException ignored){}
            throw new IOException("车包编号无效");
        }
    }
    private static Cipher cipher(int mode,char[] password,UUID id,byte[] salt,byte[] nonce)throws GeneralSecurityException {
        var spec=new PBEKeySpec(password,salt,600000,256);
        byte[] key=null;
        try{
            key=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            var cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,nonce));
            cipher.updateAAD((PREFIX+id).getBytes(StandardCharsets.UTF_8));return cipher;
        }finally{spec.clearPassword();if(key!=null)Arrays.fill(key,(byte)0);}
    }
    static byte[] lock(byte[] plain,UUID id,char[] password)throws IOException {
        if(plain.length>VehiclePack.MAX_ZIP)throw new IOException("车包过大");
        byte[] salt=random(16),nonce=random(12),encrypted;
        try{encrypted=cipher(Cipher.ENCRYPT_MODE,password,id,salt,nonce).doFinal(plain);}
        catch(GeneralSecurityException e){throw new IOException("车包加密失败",e);}
        var crc=new CRC32();crc.update(salt);crc.update(nonce);crc.update(encrypted);
        var out=new ByteArrayOutputStream();
        try(var zip=new ZipOutputStream(out)){
            var entry=new ZipEntry(PREFIX+id);entry.setMethod(ZipEntry.STORED);
            entry.setSize(28L+encrypted.length);entry.setCrc(crc.getValue());
            zip.putNextEntry(entry);zip.write(salt);zip.write(nonce);zip.write(encrypted);zip.closeEntry();
        }
        return out.toByteArray();
    }
    public static byte[] unlock(byte[] archive,char[] password)throws IOException {
        UUID id=id(archive);
        if(id==null || archive.length>MAX_ARCHIVE)throw new IOException("加密车包格式无效");
        try(var zip=new ZipInputStream(new ByteArrayInputStream(archive))){
            var entry=zip.getNextEntry();long size=entry.getSize();
            if(entry.getMethod()!=ZipEntry.STORED || size<44 || size>VehiclePack.MAX_ZIP+44L)throw new IOException("加密车包长度无效");
            byte[] salt=zip.readNBytes(16),nonce=zip.readNBytes(12),encrypted=zip.readNBytes((int)size-28);
            if(encrypted.length!=size-28 || zip.getNextEntry()!=null)throw new IOException("加密车包不完整");
            return cipher(Cipher.DECRYPT_MODE,password,id,salt,nonce).doFinal(encrypted);
        }catch(GeneralSecurityException e){throw new IOException("密码错误或车包已损坏");}
    }
}

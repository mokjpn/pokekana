package dev.kanalink.pocket;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import java.io.*;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** The auth record never enters app backups, shared storage, logs, clipboard or the conversation DB. */
final class PlanVault implements PlanAccount.Store {
    private static final String ALIAS="KanaLink-direct-v1";
    private static final int LIMIT=180000*PlanAccount.MAX_RECORDS;
    private final AtomicFile file;
    PlanVault(Context c) {file=new AtomicFile(new File(c.getNoBackupFilesDir(),"private.auth"));}
    private SecretKey key(boolean create)throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(ks.containsAlias(ALIAS))return (SecretKey)ks.getKey(ALIAS,null);
        if(!create)throw new Plan.Fault("端末の認証記録を開けません。端末の保護設定を確認してください。");
        KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setRandomizedEncryptionRequired(true).build());
        return generator.generateKey();
    }
    @Override public String read()throws Exception {
        byte[] data;
        try(InputStream in=file.openRead()){
            ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[2048];
            for(int n;(n=in.read(buf))!=-1;){Plan.require(n>0&&out.size()+n<=LIMIT);out.write(buf,0,n);}
            data=out.toByteArray();
        }catch(FileNotFoundException empty){if(!file.getBaseFile().exists())return null;throw empty;}
        Plan.require(data.length>29&&data[0]==1);
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,data,1,12));
        cipher.updateAAD(ALIAS.getBytes(StandardCharsets.US_ASCII));
        byte[] clear=cipher.doFinal(data,13,data.length-13);
        try{return Plan.decode(clear);}finally{Arrays.fill(clear,(byte)0);}
    }
    @Override public void write(String text)throws Exception {
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,key(true));
        cipher.updateAAD(ALIAS.getBytes(StandardCharsets.US_ASCII));
        byte[] plain=text.getBytes(StandardCharsets.UTF_8),encrypted;
        try{encrypted=cipher.doFinal(plain);}finally{Arrays.fill(plain,(byte)0);}
        Plan.require(cipher.getIV().length==12&&encrypted.length+13<=LIMIT);
        FileOutputStream out=file.startWrite();
        try{
            out.write(1);out.write(cipher.getIV());out.write(encrypted);
            file.finishWrite(out);
        }catch(Exception e){file.failWrite(out);throw e;}
        Plan.require(text.equals(read()));
    }
}

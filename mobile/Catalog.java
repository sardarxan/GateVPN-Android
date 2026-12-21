// GPL-2.0-or-later with upstream exceptions
package de.blinkt.openvpn;

import android.content.Context;
import android.util.AtomicFile;
import android.util.Base64;
import org.json.*;
import java.util.*;
import java.util.regex.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;
import de.blinkt.openvpn.core.ConfigParser;

final class Catalog {
    static final String URL_RAW="https://raw.githubusercontent.com/sardarxan/GateVPN-Android/main/data/servers.json";
    final List<Node> nodes=new ArrayList<>();
    final String date;
    static final class Node {
        final String ip,name,proto,config;
        final double speed;
        Node(JSONObject j) throws Exception {
            ip=j.getString("ip");
            if(!ip.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))throw new IOException();
            InetAddress addr=InetAddress.getByName(ip);
            if(addr.isLoopbackAddress()||addr.isSiteLocalAddress()||addr.isMulticastAddress()||addr.isLinkLocalAddress()||addr.isAnyLocalAddress())throw new IOException();
            name=j.getString("country").replaceAll("[^A-Za-z .()-]","")+"   ·   "+ip;
            speed=j.getLong("speed")/1e6;
            String b=j.getString("config_base64");
            if(b.length()>140000)throw new IOException();
            String raw=new String(Base64.decode(b,Base64.DEFAULT),StandardCharsets.US_ASCII).replace("\r","");
            Matcher r=Pattern.compile("(?m)^remote +"+Pattern.quote(ip)+" +(\\d{1,5}) *$").matcher(raw);
            Matcher t=Pattern.compile("(?m)^proto +(tcp(?:-client)?|udp) *$").matcher(raw);
            if(!r.find()||!t.find())throw new IOException();
            int port=Integer.parseInt(r.group(1));
            if(port<1||port>65535)throw new IOException();
            proto=t.group(1).startsWith("tcp")?"TCP":"UDP";
            // Reconstruct rather than executing arbitrary directives from the feed.
            StringBuilder c=new StringBuilder("client\ndev tun\nnobind\npersist-key\npersist-tun\nverb 3\nproto ")
                .append(proto.equals("TCP")?"tcp-client":"udp").append("\nremote ").append(ip).append(' ').append(port).append('\n');
            for(String line:raw.split("\n")){
                if(line.matches("(cipher|data-ciphers) AES-(128|192|256)-(CBC|GCM)|auth SHA(1|256|384|512)"))
                    c.append(line).append('\n');
            }
            for(String tag:new String[]{"ca","cert","key"}){
                String kind=tag.equals("key")?"(?:RSA )?PRIVATE KEY":"CERTIFICATE";
                Matcher m=Pattern.compile("(?m)^<"+tag+">\\s*(-----BEGIN ("+kind+")-----\\n[A-Za-z0-9+/=\\n]+-----END \\2-----)\\s*</"+tag+"> *$").matcher(raw);
                if(!m.find())throw new IOException();
                c.append("<"+tag+">\n"+m.group(1)+"\n</"+tag+">\n");
            }
            config=c.toString();
        }
        VpnProfile profile() throws Exception {
            ConfigParser parser=new ConfigParser();
            parser.parseConfig(new StringReader(config));
            VpnProfile p=parser.convertProfile();
            p.mName=name;
            p.mUseDefaultRoute=true;
            p.mAllowLocalLAN=false;
            p.mConnectRetryMax="2";
            return p;
        }
    }
    Catalog(byte[] data)throws Exception{
        JSONObject root=new JSONObject(new String(data,StandardCharsets.UTF_8));
        if(root.getInt("version")!=1)throw new IOException();
        date=root.getString("updated_at").substring(0,16).replace('T',' ');
        JSONArray rows=root.getJSONArray("servers");
        for(int i=0;i<Math.min(300,rows.length());i++){
            try{nodes.add(new Node(rows.getJSONObject(i)));}catch(Exception ignored){}
        }
        if(nodes.isEmpty())throw new IOException();
    }
    static byte[] read(InputStream stream,int max)throws IOException{
        try(InputStream in=stream; ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[16384];int n;
            while((n=in.read(buf))!=-1){
                if(out.size()+n>max)throw new IOException();
                out.write(buf,0,n);
            }
            return out.toByteArray();
        }
    }
    static Catalog load(Context ctx,boolean online)throws Exception{
        AtomicFile file=new AtomicFile(new File(ctx.getFilesDir(),"catalog.json"));
        if(!online){
            try{return new Catalog(file.readFully());}
            catch(Exception ignored){return new Catalog(read(ctx.getAssets().open("seed.json"),6000000));}
        }
        HttpsURLConnection c=(HttpsURLConnection)new URL(URL_RAW).openConnection();
        c.setConnectTimeout(9000);c.setReadTimeout(14000);c.setInstanceFollowRedirects(false);
        try{
            if(c.getResponseCode()!=200)throw new IOException();
            byte[] bytes=read(c.getInputStream(),6000000);
            Catalog catalog=new Catalog(bytes);
            FileOutputStream out=file.startWrite();
            try{out.write(bytes);file.finishWrite(out);}catch(IOException e){file.failWrite(out);throw e;}
            return catalog;
        }finally{c.disconnect();}
    }
}
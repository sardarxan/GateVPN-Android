package com.gatevpn.client;
import android.app.Activity;
import android.os.Bundle;
import android.widget.*;
import org.json.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
public class MainActivity extends Activity {
 private final ExecutorService io=Executors.newSingleThreadExecutor();
 private TextView status;
 private ArrayAdapter<String> adapter;
 private Button refresh;
 private static final String URL="https://raw.githubusercontent.com/sardarxan/GateVPN-Android/main/data/servers.json";
 @Override public void onCreate(Bundle b){super.onCreate(b);
 LinearLayout layout=new LinearLayout(this);layout.setOrientation(1);layout.setPadding(24,24,24,24);
 status=new TextView(this);status.setText("GateVPN — catalog preview; VPN engine not integrated");
 refresh=new Button(this);refresh.setText("Refresh servers");refresh.setOnClickListener(v->load());
 ListView list=new ListView(this);adapter=new ArrayAdapter<>(this,android.R.layout.simple_list_item_1);list.setAdapter(adapter);
 layout.addView(status);layout.addView(refresh);layout.addView(list,new LinearLayout.LayoutParams(-1,0,1));setContentView(layout);load();}
 private void load(){refresh.setEnabled(false);io.execute(()->{try{
 HttpURLConnection c=(HttpURLConnection)new URL(URL).openConnection();c.setConnectTimeout(15000);c.setReadTimeout(20000);
 byte[] data;try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(out.size()+n>20000000)throw new IOException("Catalog too large");out.write(buf,0,n);}data=out.toByteArray();}finally{c.disconnect();}
 JSONObject root=new JSONObject(new String(data,StandardCharsets.UTF_8));JSONArray a=root.getJSONArray("servers");java.util.ArrayList<String> names=new java.util.ArrayList<>();
 for(int i=0;i<a.length();i++){JSONObject s=a.getJSONObject(i);names.add(s.getString("country")+" • "+s.getString("ip"));}
 runOnUiThread(()->{if(isDestroyed())return;adapter.clear();adapter.addAll(names);status.setText(names.size()+" servers — catalog only, VPN unavailable");refresh.setEnabled(true);});
 }catch(Exception e){runOnUiThread(()->{if(isDestroyed())return;status.setText("Catalog download failed");refresh.setEnabled(true);});}});}
 @Override protected void onDestroy(){io.shutdownNow();super.onDestroy();}
}

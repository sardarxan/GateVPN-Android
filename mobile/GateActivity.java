// GPL-2.0-or-later with the exceptions in engine/doc/LICENSE.txt
package de.blinkt.openvpn;

import android.app.Activity;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.VpnService;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;
import java.io.*;
import java.net.*;
import de.blinkt.openvpn.core.*;

public final class GateActivity extends Activity implements VpnStatus.StateListener {
    static final ExecutorService catalogIO=Executors.newSingleThreadExecutor();
    final ExecutorService probes=Executors.newFixedThreadPool(12);
    final Handler ui=new Handler(Looper.getMainLooper());
    final ArrayList<Catalog.Node> rows=new ArrayList<>(),queue=new ArrayList<>();
    final Map<String,Integer> timings=new HashMap<>();
    final Set<String> started=new HashSet<>();
    final int mint=0xff75f4d5, idle=0xffa4bbcd;
    static final int TIMEOUT=Integer.MAX_VALUE;
    String manual="",using="";
    boolean visible,active,connected,starting,stopping,waiting,bound,loading,dirty,scrolling;
    long nextRefresh;
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    TextView button;
    ListView list;
    IOpenVPNServiceInternal service;
    static String key(Catalog.Node n){return n.proto+":"+n.ip+":"+n.port;}
    GradientDrawable glass(int a,int b,int r){
        GradientDrawable shape=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{a,b});
        shape.setCornerRadius(dp(r));shape.setStroke(dp(1),0x38ffffff);return shape;
    }
    TextView text(int size,int color){
        TextView t=new TextView(this);t.setTextColor(color);t.setTextSize(size);t.setSingleLine();
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);return t;
    }
    final class Row extends LinearLayout {
        final TextView name=text(16,Color.WHITE),ip=text(12,idle),ms=text(15,mint);
        String id;
        Row(){
            super(GateActivity.this);setGravity(Gravity.CENTER_VERTICAL);setLayoutDirection(LAYOUT_DIRECTION_LTR);
            setPadding(dp(18),dp(13),dp(18),dp(13));
            LinearLayout body=new LinearLayout(getContext());body.setOrientation(VERTICAL);
            body.addView(name);body.addView(ip);addView(body,new LayoutParams(0,-2,1));
            ip.setTypeface(Typeface.MONOSPACE);ms.setTypeface(Typeface.DEFAULT_BOLD);
            addView(ms);setMinimumHeight(dp(70));
        }
    }
    final BaseAdapter adapter=new BaseAdapter(){
        public int getCount(){return rows.size();}
        public Catalog.Node getItem(int i){return rows.get(i);}
        public long getItemId(int i){return i;}
        public View getView(int i,View recycled,ViewGroup parent){
            Row r=recycled==null?new Row():(Row)recycled;
            Catalog.Node n=getItem(i);r.id=key(n);
            boolean picked=active?r.id.equals(using):manual.isEmpty()?i==0:r.id.equals(manual);
            r.setBackground(picked?glass(0x5050e5c4,0x231da7ba,20):glass(0x24ffffff,0x0bffffff,20));
            r.name.setText((picked?"●  ":"")+n.name.split("·")[0].trim());
            r.name.setTextColor(picked?mint:Color.WHITE);
            r.ip.setText(n.ip+":"+n.port+"  /  "+n.proto);
            Integer m=timings.get(r.id);
            r.ms.setText(m==null?"…":m==TIMEOUT?"—":m+" ms");
            r.ms.setTextColor(m==null||m==TIMEOUT?idle:mint);
            return r;
        }
    };
    void paint(){
        boolean busy=waiting||stopping;
        button.setEnabled(!busy&&(active||!rows.isEmpty()||!loading));
        button.setText(stopping?"در حال قطع…":waiting?"تأیید مجوز":connected?"قطع اتصال":active?"لغو اتصال":rows.isEmpty()?(loading?"در حال دریافت…":"تلاش دوباره"):"اتصال");
        button.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x50ffffff),
            active?glass(0xffffd6ca,0xffff998b,31):glass(0xffa1ffe7,0xff44daba,31),null));
        button.setAlpha(button.isEnabled()?1f:0.65f);
        adapter.notifyDataSetChanged();
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        LinearLayout page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);
        page.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff144456,0xff091626,0xff221b40}));
        if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
        page.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),
                i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;});
        list=new ListView(this);list.setDivider(new ColorDrawable(Color.TRANSPARENT));list.setDividerHeight(dp(9));
        list.setSelector(new ColorDrawable(0x19ffffff));list.setPadding(dp(16),dp(16),dp(16),dp(10));
        list.setClipToPadding(false);list.setAdapter(adapter);
        list.setOnItemClickListener((a,v,i,id)->{
            if(active||waiting)return;
            String k=((Row)v).id;manual=k.equals(manual)?"":k;paint();
        });
        list.setOnScrollListener(new AbsListView.OnScrollListener(){
            public void onScroll(AbsListView a,int i,int count,int total){}
            public void onScrollStateChanged(AbsListView a,int state){
                scrolling=state!=0;if(!scrolling)resort();
            }
        });
        page.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        button=text(21,0xff072529);button.setGravity(Gravity.CENTER);button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setElevation(dp(6));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,dp(62));
        p.setMargins(dp(17),dp(12),dp(17),dp(18));page.addView(button,p);
        button.setOnClickListener(v->{if(active)stop();else if(rows.isEmpty())load(true);else begin();});
        setContentView(page);active=VpnStatus.isVPNActive();load(false);
    }
    void load(boolean online){
        if(loading)return;loading=true;paint();
        if(online)nextRefresh=SystemClock.elapsedRealtime()+3600000;
        catalogIO.execute(()->{
            Catalog c=null;
            try{c=Catalog.load(getApplicationContext(),online);}catch(Exception ignored){}
            Catalog found=c;
            ui.post(()->{
                if(isDestroyed())return;loading=false;
                if(found!=null){
                    rows.clear();Set<String> seen=new HashSet<>();
                    for(Catalog.Node n:found.nodes)if(seen.add(key(n)))rows.add(n);
                    if(!seen.contains(manual))manual="";
                    resort();
                    for(Catalog.Node n:rows)if(started.add(key(n)))probes.execute(()->{
                        int ms=measure(n);
                        ui.post(()->{
                            if(isDestroyed())return;
                            timings.put(key(n),ms);
                            if(!dirty){dirty=true;ui.postDelayed(this::resort,150);}
                        });
                    });
                }
                paint();if(!online)load(true);
            });
        });
    }
    // TCP measures a completed handshake. UDP uses ICMP echo to the host;
    // a UDP socket connect alone is local and gives no latency measurement.
    static final Pattern TIME=Pattern.compile("time[=<]([0-9.]+)");
    static int measure(Catalog.Node n){
        if(n.proto.equals("TCP")){
            try(Socket s=new Socket()){
                InetSocketAddress endpoint=new InetSocketAddress(n.ip,n.port);
                long t=SystemClock.elapsedRealtimeNanos();
                s.connect(endpoint,1250);
                return (int)Math.max(1,(SystemClock.elapsedRealtimeNanos()-t+500000)/1000000);
            }catch(IOException|SecurityException ignored){return TIMEOUT;}
        }
        java.lang.Process ping=null;
        try{
            ping=new ProcessBuilder("/system/bin/ping","-n","-c","1","-W","1","-w","2",n.ip).redirectErrorStream(true).start();
            try(BufferedReader r=new BufferedReader(new InputStreamReader(ping.getInputStream()))){
                String line;while((line=r.readLine())!=null){
                    Matcher m=TIME.matcher(line);if(m.find())return Math.max(1,Math.round(Float.parseFloat(m.group(1))));
                }
            }
        }catch(Exception ignored){}finally{if(ping!=null)ping.destroy();}
        return TIMEOUT;
    }
    void resort(){
        dirty=false;
        if(!scrolling)rows.sort(Comparator.comparingInt(n->timings.getOrDefault(key(n),TIMEOUT-1)));
        adapter.notifyDataSetChanged();
    }
    void begin(){
        Intent ask=VpnService.prepare(this);
        if(ask!=null){waiting=true;paint();startActivityForResult(ask,4);}else dial();
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);if(request!=4)return;
        waiting=false;paint();if(result==RESULT_OK)dial();
    }
    void dial(){
        queue.clear();
        for(Catalog.Node n:rows)if(manual.isEmpty()||key(n).equals(manual)){
            queue.add(n);if(queue.size()==5)break;
        }
        launch();
    }
    void launch(){
        ui.removeCallbacks(timeout);starting=true;active=true;connected=false;
        while(!queue.isEmpty()){
            Catalog.Node n=queue.remove(0);using=key(n);paint();
            try{
                VpnProfile profile=n.profile();
                ProfileManager.setTemporaryProfile(this,profile);
                VPNLaunchHelper.startOpenVpn(profile,this,"GateVPN",true);
                ui.postDelayed(timeout,22000);return;
            }catch(Exception ignored){}
        }
        failed();
    }
    final Runnable timeout=()->{
        if(!active||connected||stopping)return;
        if(visible&&!queue.isEmpty())launch();else stop();
    };
    void failed(){
        end();Toast.makeText(this,"اتصال برقرار نشد؛ سرور دیگری انتخاب کنید",Toast.LENGTH_SHORT).show();
    }
    void end(){
        ui.removeCallbacks(timeout);active=starting=connected=stopping=false;queue.clear();using="";paint();
    }
    void stop(){
        queue.clear();ui.removeCallbacks(timeout);starting=false;
        try{
            if(service!=null&&service.stopVPN(false)){
                stopping=true;paint();
                ui.postDelayed(()->{if(stopping){stopping=false;if(!VpnStatus.isVPNActive())end();else paint();}},4000);return;
            }
        }catch(RemoteException ignored){}
        if(!VpnStatus.isVPNActive())end();
        else startActivity(new Intent(this,de.blinkt.openvpn.activities.DisconnectVPN.class));
    }
    final ServiceConnection binding=new ServiceConnection(){
        public void onServiceConnected(ComponentName n,IBinder b){service=IOpenVPNServiceInternal.Stub.asInterface(b);}
        public void onServiceDisconnected(ComponentName n){service=null;}
    };
    final Runnable hourly=new Runnable(){
        public void run(){
            if(nextRefresh!=0&&SystemClock.elapsedRealtime()>=nextRefresh)load(true);
            ui.postDelayed(this,60000);
        }
    };
    @Override protected void onStart(){
        super.onStart();visible=true;
        bound=bindService(new Intent(this,OpenVPNService.class).setAction(OpenVPNService.START_SERVICE),binding,BIND_AUTO_CREATE);
        VpnStatus.addStateListener(this);ui.post(hourly);
    }
    @Override protected void onStop(){
        visible=false;ui.removeCallbacks(hourly);VpnStatus.removeStateListener(this);
        if(bound)unbindService(binding);service=null;bound=false;super.onStop();
    }
    @Override protected void onDestroy(){
        probes.shutdownNow();ui.removeCallbacksAndMessages(null);super.onDestroy();
    }
    public void setConnectedVPN(String id){}
    public void updateState(String state,String log,int id,ConnectionStatus level,Intent intent){
        ui.post(()->{
            if(isDestroyed())return;
            switch(level){
                case LEVEL_CONNECTED:
                    active=connected=true;starting=false;queue.clear();ui.removeCallbacks(timeout);paint();break;
                case LEVEL_NOTCONNECTED:case LEVEL_AUTH_FAILED:
                    if(stopping||connected||!active)end();
                    else if(!starting&&visible&&!queue.isEmpty())launch();
                    else if(!starting)failed();
                    break;
                case LEVEL_START:case LEVEL_CONNECTING_SERVER_REPLIED:case LEVEL_CONNECTING_NO_SERVER_REPLY_YET:
                    active=true;starting=connected=false;paint();break;
                case LEVEL_NONETWORK:case LEVEL_VPNPAUSED:connected=false;paint();break;
                default:break;
            }
        });
    }
}
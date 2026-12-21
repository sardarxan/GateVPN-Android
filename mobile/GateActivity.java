// GPL-2.0-or-later with the exceptions in engine/doc/LICENSE.txt
package de.blinkt.openvpn;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import java.io.*;
import com.wireguard.android.backend.*;
import com.wireguard.config.Config;
import de.blinkt.openvpn.core.*;

public final class GateActivity extends Activity implements VpnStatus.StateListener,VpnStatus.ByteCountListener {
    static final ExecutorService worker=Executors.newSingleThreadExecutor();
    static final ExecutorService network=Executors.newSingleThreadExecutor();
    static GoBackend wg;
    static final Tunnel tunnel=new Tunnel(){
        public String getName(){return "GateVPN";}
        public void onStateChange(State state){}
    };
    static Config local;
    final Handler ui=new Handler(Looper.getMainLooper());
    final int mint=0xff72f1d2, muted=0xffb5c5d9;
    TextView title,status,button,choice,method,info,rate,clock;
    LinearLayout page;
    Catalog catalog;
    Catalog.Node selected,current;
    ArrayList<Catalog.Node> queue=new ArrayList<>();
    boolean active,ready,visible,attempt,waiting,loading;
    int mode=0;
    long since,bytesAt,nextRefresh;
    int wgPending;
    boolean wgStarted;
    String filter="";
    int dp(int x){return Math.round(x*getResources().getDisplayMetrics().density);}
    GradientDrawable glass(int a,int b,int radius){
        GradientDrawable g=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{a,b});
        g.setCornerRadius(dp(radius));g.setStroke(dp(1),0x39ffffff);return g;
    }
    TextView label(String s,int size,int color,int h,int space){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);
        t.setGravity(Gravity.CENTER);t.setPadding(dp(8),0,dp(8),0);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,h==0?-2:dp(h));
        lp.topMargin=dp(space);page.addView(t,lp);return t;
    }
    TextView card(String text){
        TextView t=label(text,16,Color.WHITE,62,10);
        t.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x2672f1d2),glass(0x24ffffff,0x0affffff,21),null));return t;
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        if(wg==null)wg=new GoBackend(getApplicationContext());
        ScrollView scroll=new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff144557,0xff0a1729,0xff201c40}));
        page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER);page.setPadding(dp(22),dp(26),dp(22),dp(24));
        scroll.addView(page);setContentView(scroll);
        if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
        scroll.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(0,i.getSystemWindowInsetTop(),0,i.getSystemWindowInsetBottom());return i;});
        title=label("G A T E   /   VPN",20,Color.WHITE,38,0);title.setTypeface(Typeface.DEFAULT_BOLD);
        status=label("آماده‌سازی",15,muted,48,4);
        button=label("START",25,0xff05222b,164,10);
        button.getLayoutParams().width=dp(164);button.setElevation(dp(9));button.setLetterSpacing(0.06f);button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setOnClickListener(v->{if(active)stop();else begin();});
        clock=label("00:00:00",18,Color.WHITE,38,16);clock.setTypeface(Typeface.MONOSPACE);
        rate=label("↓  —      ↑  —",14,mint,36,0);
        method=card("OpenVPN   /   TCP + UDP     ⌄");method.setOnClickListener(v->protocol());
        choice=card("انتخاب هوشمند     ⌄");choice.setOnClickListener(v->pick());
        info=label("دریافت فهرست…",13,muted,56,6);info.setOnClickListener(v->refresh(true));
        label("سرورها داوطلبانه‌اند و ممکن است ترافیک را ثبت کنند. برای اطلاعات حساس از این سرویس استفاده نکنید.",13,muted,0,6);
        label("درباره و مجوزها",14,mint,48,6).setOnClickListener(v->about());
        if(wg.getState(tunnel)==Tunnel.State.UP){mode=1;active=true;wgStarted=true;}
        if(Build.VERSION.SDK_INT>=33 && Ike.running(this)){mode=2;active=true;}
        if(VpnStatus.isVPNActive() && mode==0)active=true;
        paint();refresh(false);
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0&&
           !getPreferences(0).getBoolean("asked",false)){
            getPreferences(0).edit().putBoolean("asked",true).apply();
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},88);
        }
    }
    void about(){
        try{
            String license=new String(Catalog.read(getAssets().open("openvpn-license.txt"),50000),"UTF-8");
            new AlertDialog.Builder(this).setTitle("GateVPN").setMessage("GateVPN • GPL v2+\nWireGuard Android tunnel • Apache 2.0\nhttps://github.com/sardarxan/GateVPN-Android\n\n"+license)
                .setPositiveButton("بستن",null).show();
        }catch(Exception e){note("خطای خواندن مجوز");}
    }
    void note(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    void refresh(boolean online){
        if(loading)return;loading=true;
        if(online)nextRefresh=SystemClock.elapsedRealtime()+3600000;
        network.execute(()->{
            Catalog found=null;
            try{found=Catalog.load(getApplicationContext(),online);}catch(Exception ignored){}
            Catalog next=found;
            ui.post(()->{
                if(isDestroyed())return;loading=false;
                if(next!=null){
                    catalog=next;
                    info.setText("↻   "+catalog.nodes.size()+" سرور   ·   "+catalog.date+" UTC"+(online?"":"   ·   ذخیره‌شده"));
                    if(selected!=null){
                        Catalog.Node old=selected;selected=null;
                        for(Catalog.Node n:catalog.nodes)if(n.ip.equals(old.ip)&&n.proto.equals(old.proto))selected=n;
                    }
                }else info.setText(catalog==null?"تلاش دوباره برای دریافت فهرست  ↻":"فهرست ذخیره‌شده  ·  تلاش دوباره  ↻");
                paint();if(!online)refresh(true);
            });
        });
    }
    void paint(){
        method.setText(mode==0?"OpenVPN   /   "+(filter.isEmpty()?"TCP + UDP":filter)+"     ⌄":mode==1?"WireGuard     ⌄":"IKEv2 / IPSec     ⌄");
        method.setEnabled(!active&&!waiting);choice.setEnabled(!active&&!waiting);
        choice.setText(mode==1?(local==null?"انتخاب فایل WireGuard  ‎.conf":"فایل شخصی  ·  تغییر فایل"):mode==2?"تنظیم اتصال شخصی با PSK":
          active&&current!=null?current.name:selected==null?"انتخاب هوشمند سرور     ⌄":selected.name);
        button.setText(active?"STOP":"START");button.setEnabled(!waiting&&(active||mode!=0||catalog!=null));
        GradientDrawable core=active?glass(0xffffddd4,0xfff19893,100):glass(0xffc6fff5,0xff42ddba,100);
        LayerDrawable layers=new LayerDrawable(new Drawable[]{glass(0x31ffffff,0x0affffff,100),core});
        layers.setLayerInset(1,dp(9),dp(9),dp(9),dp(9));button.setBackground(layers);
        button.setAlpha(button.isEnabled()?1f:0.5f);
        status.setText(ready?"متصل":active?"در حال برقراری تونل…":waiting?"در انتظار مجوز":"قطع");
        status.setTextColor(ready?mint:muted);
        if(!active){clock.setText("00:00:00");rate.setText("↓  —      ↑  —");}
    }
    void protocol(){
        String[] options=Build.VERSION.SDK_INT>=33?new String[]{"OpenVPN • Auto","OpenVPN • TCP","OpenVPN • UDP","WireGuard • .conf","IKEv2 • PSK"}:
            new String[]{"OpenVPN • Auto","OpenVPN • TCP","OpenVPN • UDP","WireGuard • .conf"};
        new AlertDialog.Builder(this).setTitle("پروتکل").setItems(options,(d,i)->{
            mode=i<3?0:i-2;filter=i==1?"TCP":i==2?"UDP":"";selected=null;paint();
        }).show();
    }
    void pick(){
        if(mode==1){startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),5);return;}
        if(mode==2){ikeSetup();return;}
        if(catalog==null)return;
        ArrayList<Catalog.Node> nodes=new ArrayList<>();
        ArrayList<String> labels=new ArrayList<>();labels.add("انتخاب هوشمند");
        for(Catalog.Node n:catalog.nodes)if(filter.isEmpty()||filter.equals(n.proto)){
            nodes.add(n);labels.add(n.name+"\n"+n.proto+"   ·   "+Math.round(n.speed)+" Mbps");
        }
        new AlertDialog.Builder(this).setTitle("سرور  ·  سرعت اعلام‌شده").setItems(labels.toArray(new String[0]),(d,i)->{
            selected=i==0?null:nodes.get(i-1);paint();
        }).show();
    }
    void begin(){
        if(mode==2){ikeSetup();return;}
        if(mode==1&&local==null){pick();return;}
        queue.clear();
        if(mode==0){
            if(catalog==null)return;
            if(selected!=null)queue.add(selected);
            else for(Catalog.Node n:catalog.nodes)if((filter.isEmpty()||filter.equals(n.proto))&&queue.size()<5)queue.add(n);
            if(queue.isEmpty()){note("در فهرست فعلی سرور سازگار وجود ندارد");return;}
        }
        Intent request=VpnService.prepare(this);
        if(request!=null){waiting=true;paint();startActivityForResult(request,4);}else launch();
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);waiting=false;paint();
        if(result!=RESULT_OK){note("درخواست لغو شد");return;}
        if(request==4)launch();
        else if(request==6)startIke();
        else if(request==5&&data!=null){
            waiting=true;paint();
            worker.execute(()->{
                try{
                    byte[] bytes=Catalog.read(getContentResolver().openInputStream(data.getData()),131072);
                    Config config=Config.parse(new ByteArrayInputStream(bytes));
                    if(config.getPeers().isEmpty())throw new IOException();
                    ui.post(()->{local=config;waiting=false;paint();});
                }catch(Exception e){ui.post(()->{waiting=false;local=null;paint();note("فایل WireGuard معتبر نیست");});}
            });
        }
    }
    void launch(){
        active=true;ready=false;attempt=false;paint();
        if(mode==1){
            wgStarted=false;wgPending=0;
            worker.execute(()->{
                try{wg.setState(tunnel,Tunnel.State.UP,local);ui.post(()->wgStarted=true);}
                catch(Exception e){ui.post(()->end("اتصال WireGuard ناموفق بود"));}
            });return;
        }
        if(queue.isEmpty()){end("سرورهای انتخابی پاسخ ندادند");return;}
        current=queue.remove(0);paint();
        try{
            VpnProfile profile=current.profile();
            ProfileManager.setTemporaryProfile(this,profile);
            VPNLaunchHelper.startOpenVpn(profile,this,"GateVPN",true);
            ui.removeCallbacks(timeout);ui.postDelayed(timeout,25000);
        }catch(Exception e){launch();}
    }
    final Runnable timeout=()->{if(active&&!ready&&mode==0)retry();};
    void retry(){
        ui.removeCallbacks(timeout);
        if(queue.isEmpty()||!visible){stop();note("اتصال برقرار نشد");}
        else launch();
    }
    void connected(){
        if(!ready){since=SystemClock.elapsedRealtime();ready=true;active=true;ui.removeCallbacks(timeout);paint();}
    }
    void end(String reason){
        ui.removeCallbacks(timeout);active=ready=attempt=waiting=false;queue.clear();current=null;paint();
        if(reason!=null)status.setText(reason);
    }
    void stop(){
        queue.clear();ui.removeCallbacks(timeout);attempt=false;
        if(mode==0){
            if(service==null){startActivity(new Intent(this,de.blinkt.openvpn.activities.DisconnectVPN.class));return;}
            try{service.stopVPN(false);}catch(Exception e){note("قطع را از اعلان VPN انجام دهید");return;}
            status.setText("در حال قطع…");
        }else if(mode==1){
            worker.execute(()->{
                try{wg.setState(tunnel,Tunnel.State.DOWN,null);ui.post(()->end(null));}
                catch(Exception e){ui.post(()->note("قطع تونل ناموفق بود"));}
            });
        }else try{Ike.stop(this);end(null);}catch(Exception e){note("قطع از تنظیمات VPN");}
    }
    IOpenVPNServiceInternal service;
    boolean bound;
    final ServiceConnection binding=new ServiceConnection(){
        public void onServiceConnected(ComponentName n,IBinder b){service=IOpenVPNServiceInternal.Stub.asInterface(b);}
        public void onServiceDisconnected(ComponentName n){service=null;}
    };
    @Override protected void onStart(){
        super.onStart();visible=true;
        bound=bindService(new Intent(this,OpenVPNService.class).setAction(OpenVPNService.START_SERVICE),binding,BIND_AUTO_CREATE);
        VpnStatus.addStateListener(this);VpnStatus.addByteCountListener(this);ui.post(tick);
    }
    @Override protected void onStop(){
        visible=false;ui.removeCallbacks(tick);
        VpnStatus.removeStateListener(this);VpnStatus.removeByteCountListener(this);
        if(bound)unbindService(binding);service=null;bound=false;super.onStop();
    }
    @Override protected void onDestroy(){ui.removeCallbacksAndMessages(null);super.onDestroy();}
    public void setConnectedVPN(String id){}
    public void updateState(String state,String log,int id,ConnectionStatus level,Intent intent){
        ui.post(()->{
            if(isDestroyed()||mode!=0)return;
            switch(level){
                case LEVEL_CONNECTED: connected();queue.clear();break;
                case LEVEL_NOTCONNECTED:case LEVEL_AUTH_FAILED:
                    if(active&&attempt&&!queue.isEmpty()&&visible)retry();
                    else if(active&&(attempt||ready||queue.isEmpty()))end(null);
                    break;
                case LEVEL_START:case LEVEL_CONNECTING_SERVER_REPLIED:case LEVEL_CONNECTING_NO_SERVER_REPLY_YET:
                    active=true;attempt=true;ready=false;paint();break;
                case LEVEL_NONETWORK:case LEVEL_VPNPAUSED:ready=false;paint();status.setText("در انتظار شبکه");break;
                default:break;
            }
        });
    }
    public void updateByteCount(long in,long out,long di,long dout){
        ui.post(()->{
            long now=SystemClock.elapsedRealtime(),ms=now-bytesAt;bytesAt=now;
            if(ready&&mode==0&&ms>0)rate.setText(String.format(Locale.US,"↓ %.2f     ↑ %.2f  Mbps",di*.008/ms,dout*.008/ms));
        });
    }
    final Runnable tick=new Runnable(){
        public void run(){
            if(!visible)return;
            if(nextRefresh!=0&&SystemClock.elapsedRealtime()>=nextRefresh)refresh(true);
            if(active&&mode==1&&wgStarted&&wg.getState(tunnel)==Tunnel.State.DOWN)end("تونل WireGuard قطع شد");
            if(active&&mode==1&&wg.getState(tunnel)==Tunnel.State.UP){
                Statistics s=wg.getStatistics(tunnel);
                if(s.totalRx()>0)connected();
                else status.setText(++wgPending>30?"پاسخی دریافت نشد؛ مسیر و کلید را بررسی کنید":"تونل فعال است؛ منتظر پاسخ همتا");
                rate.setText(String.format(Locale.US,"↓ %.2f     ↑ %.2f  MB",s.totalRx()/1e6,s.totalTx()/1e6));
            }
            if(active&&mode==2)Ike.poll(GateActivity.this);
            if(ready){
                long n=(SystemClock.elapsedRealtime()-since)/1000;
                clock.setText(String.format(Locale.US,"%02d:%02d:%02d",n/3600,n/60%60,n%60));
            }
            ui.postDelayed(this,1000);
        }
    };
    void ikeSetup(){
        LinearLayout fields=new LinearLayout(this);fields.setOrientation(1);
        EditText[] e=new EditText[3];String[] hints={"Server hostname","Identity","Pre-shared key (Base64)"};
        for(int i=0;i<3;i++){e[i]=new EditText(this);e[i].setHint(hints[i]);e[i].setSingleLine();fields.addView(e[i]);}
        e[2].setInputType(129);
        new AlertDialog.Builder(this).setTitle("IKEv2 / IPSec").setView(fields).setNegativeButton("لغو",null)
          .setPositiveButton("اتصال",(d,k)->{
            try{
                Intent ask=Ike.provision(this,e[0].getText().toString().trim(),e[1].getText().toString(),e[2].getText().toString());
                if(ask==null)startIke();else{waiting=true;paint();startActivityForResult(ask,6);}
            }catch(Exception ex){note("اطلاعات یا پشتیبانی IKEv2 را بررسی کنید");}
          }).show();
    }
    void startIke(){
        try{Ike.start(this);active=true;paint();}catch(Exception e){end("خطای شروع IKEv2");}
    }
    @android.annotation.TargetApi(33)
    static class Ike {
        static VpnManager manager(Context c){return c.getSystemService(VpnManager.class);}
        static Intent provision(Context c,String host,String id,String key){
            return manager(c).provisionVpnProfile(new Ikev2VpnProfile.Builder(host,id)
                .setAuthPsk(android.util.Base64.decode(key,0)).build());
        }
        static void start(Context c){manager(c).startProvisionedVpnProfileSession();}
        static void stop(Context c){manager(c).stopProvisionedVpnProfile();}
        static int state(Context c){
            try{VpnProfileState s=manager(c).getProvisionedVpnProfileState();return s==null?-1:s.getState();}
            catch(Exception e){return -1;}
        }
        static boolean running(Context c){int s=state(c);return s==VpnProfileState.STATE_CONNECTED||s==VpnProfileState.STATE_CONNECTING;}
        static void poll(GateActivity a){
            int s=state(a);
            if(s==VpnProfileState.STATE_CONNECTED)a.connected();
            else if(s!=VpnProfileState.STATE_CONNECTING)a.end("تونل IKEv2 قطع است");
            else if(a.ready){a.ready=false;a.paint();}
        }
    }
}
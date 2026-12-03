package tw.keyboard.beautifier;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.List;

public class BorderService extends AccessibilityService {
    static volatile String status = "服務未啟用：請先開啟無障礙設定";
    private static BorderService instance;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private SharedPreferences prefs;
    private FrameView frame;
    private final Rect last = new Rect();
    private final Runnable poll = new Runnable(){public void run(){update(); handler.postDelayed(this, 350);}};
    static void refreshNow(){ BorderService s=instance; if(s!=null) s.handler.post(s::update); }
    @Override protected void onServiceConnected(){super.onServiceConnected(); instance=this; wm=(WindowManager)getSystemService(WINDOW_SERVICE); prefs=getSharedPreferences("visual",MODE_PRIVATE); handler.removeCallbacks(poll); handler.post(poll);}
    @Override public void onAccessibilityEvent(AccessibilityEvent event){
        // Intentionally do not read event source, text, nodes, package or content.
        if(MainActivity.testVisible) update();
    }
    private void removeFrame(){
        if(frame!=null){try{wm.removeViewImmediate(frame);}catch(RuntimeException ignored){} frame=null;} last.setEmpty();
    }
    private void update(){
        if(prefs==null || wm==null)return;
        if(!MainActivity.testVisible || !prefs.getBoolean("enabled",false)) {removeFrame(); status="服務已啟用｜外框關閉或已離開測試頁"; return;}
        Rect ime=new Rect();
        String detection="視窗清單";
        try {
            List<AccessibilityWindowInfo> windows=getWindows();
            if(windows!=null) for(AccessibilityWindowInfo w:windows){
                if(w.getType()==AccessibilityWindowInfo.TYPE_INPUT_METHOD){w.getBoundsInScreen(ime); if(!ime.isEmpty())break;}
            }
        } catch(RuntimeException e){ime.setEmpty();}
        if(ime.isEmpty()){
            ime.set(MainActivity.getInsetIme());
            detection="系統鍵盤高度備援";
        }
        if(ime.isEmpty()){removeFrame();status="等待鍵盤彈出｜視窗及高度皆未偵測";return;}
        Rect screen;
        if(Build.VERSION.SDK_INT>=30) screen=wm.getCurrentWindowMetrics().getBounds();
        else {android.util.DisplayMetrics dm=new android.util.DisplayMetrics();wm.getDefaultDisplay().getRealMetrics(dm);screen=new Rect(0,0,dm.widthPixels,dm.heightPixels);}
        if(!ime.intersect(screen)||ime.height()<40||ime.height()>screen.height()*0.90f){removeFrame();status="鍵盤範圍異常，已停止外框";return;}
        if(frame==null){
            frame=new FrameView(this,prefs); frame.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            WindowManager.LayoutParams lp=new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT,WindowManager.LayoutParams.MATCH_PARENT,WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE|WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT);
            lp.gravity=Gravity.TOP|Gravity.LEFT;
            if(Build.VERSION.SDK_INT>=30){lp.setFitInsetsTypes(0);lp.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;}
            try {wm.addView(frame,lp);} catch(RuntimeException e){frame=null;status="系統拒絕外框視窗";return;}
        }
        if(!last.equals(ime)){last.set(ime);frame.setBounds(ime);}
        status="已偵測鍵盤："+ime.width()+" × "+ime.height()+" px｜"+detection+"｜外框已送出";
    }
    @Override public void onConfigurationChanged(Configuration config){super.onConfigurationChanged(config);removeFrame();refreshNow();}
    @Override public void onInterrupt(){removeFrame();}
    @Override public boolean onUnbind(android.content.Intent intent){cleanup();return super.onUnbind(intent);}
    private void cleanup(){handler.removeCallbacksAndMessages(null);removeFrame();if(instance==this)instance=null;status="服務未啟用：請先開啟無障礙設定";}
    @Override public void onDestroy(){cleanup();super.onDestroy();}
    private static class FrameView extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG); private final Rect bounds=new Rect(); private final RectF draw=new RectF(); private final int[] loc=new int[2]; private final Matrix rotate=new Matrix(); private final SharedPreferences prefs;
        private final int[] colors={0xffff3232,0xffffc900,0xff4cff47,0xff00e5ff,0xff5966ff,0xffff38d8,0xffff3232};
        FrameView(Context c,SharedPreferences prefs){super(c);this.prefs=prefs; p.setStyle(Paint.Style.STROKE);}
        void setBounds(Rect b){bounds.set(b);invalidate();}
        @Override protected void onDraw(Canvas c){super.onDraw(c);if(bounds.isEmpty())return; getLocationOnScreen(loc);float w=prefs.getInt("width",3)*getResources().getDisplayMetrics().density;
            draw.set(bounds.left-loc[0]+w/2+1,bounds.top-loc[1]+w/2+1,bounds.right-loc[0]-w/2-1,bounds.bottom-loc[1]-w/2-1);
            if(draw.isEmpty())return;float x=draw.centerX(),y=draw.centerY();int speed=prefs.getInt("speed",4);float angle=speed==0?0:(SystemClock.uptimeMillis()%600000L)*speed*0.025f%360;
            SweepGradient g=new SweepGradient(x,y,colors,null);rotate.setRotate(angle,x,y);g.setLocalMatrix(rotate);p.setShader(g);p.setStrokeWidth(w); c.drawRoundRect(draw,Math.max(w,8),Math.max(w,8),p);
            if(speed>0)postInvalidateOnAnimation();else postInvalidateDelayed(300);
        }
    }
}

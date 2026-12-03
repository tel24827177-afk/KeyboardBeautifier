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
    private static boolean keyDrawingAllowed=false;
    // 0=off, 1/2=Zhuyin inner/outer, 3/4=English inner/outer, 5/6=numeric inner/outer.
    private static int keyLayout=0;
    static volatile String keyLayoutStatus="按鍵布局：等待鍵盤";
    static volatile String keyCrossStatus="跨 APP 個別按鍵：尚未測試";
    private boolean baiduSelected(){
        String ime=android.provider.Settings.Secure.getString(getContentResolver(),android.provider.Settings.Secure.DEFAULT_INPUT_METHOD);
        return ime!=null && ime.startsWith("com.baidu.input/");
    }
    // Public Android metadata only: no keyboard nodes, text or input events.
    static String currentSubtype(Context context){
        try{
            android.view.inputmethod.InputMethodManager imm=(android.view.inputmethod.InputMethodManager)
                context.getSystemService(Context.INPUT_METHOD_SERVICE);
            android.view.inputmethod.InputMethodSubtype sub=imm==null?null:imm.getCurrentInputMethodSubtype();
            return sub==null?"":sub.getLanguageTag()+"|"+sub.getLocale()+"|"+sub.getMode()+"|"+sub.hashCode();
        }catch(RuntimeException ex){return "";}
    }
    static volatile String liveStatus="即時辨識：尚未啟動";
    static volatile String liveDisplayStatus="多顯示器：尚未測試";
    // TEST18: inspect window metadata only during the explicit own-page experiment.
    // Never select an IME from a different display or capture an entire display.
    private List<AccessibilityWindowInfo> liveDisplayWindows(){
        if(!liveEligible())return null;
        int current=MainActivity.liveDisplayId;
        if(current<0){liveDisplayStatus="多顯示器：本頁顯示器未確認";return null;}
        try{
            android.util.SparseArray<List<AccessibilityWindowInfo>> all=getWindowsOnAllDisplays();
            StringBuilder report=new StringBuilder("多顯示器｜本頁 ID="+current);
            if(all!=null){
                for(int i=0;i<all.size();i++){
                    List<AccessibilityWindowInfo> list=all.valueAt(i);
                    int count=0;
                    if(list!=null)for(AccessibilityWindowInfo w:list)
                        if(w.getType()==AccessibilityWindowInfo.TYPE_INPUT_METHOD)count++;
                    report.append("\n顯示器 ").append(all.keyAt(i)).append("：視窗 ")
                        .append(list==null?0:list.size()).append("，IME ").append(count);
                }
            }
            liveDisplayStatus=report.toString();
            return all==null?null:all.get(current);
        }catch(RuntimeException e){liveDisplayStatus="多顯示器：系統查詢失敗";return null;}
    }
    private AccessibilityWindowInfo findLiveIme(){
        List<AccessibilityWindowInfo> list=liveDisplayWindows();
        if(list==null)return null;
        AccessibilityWindowInfo target=null;
        for(AccessibilityWindowInfo w:list){
            int type=w.getType();
            if(type==AccessibilityWindowInfo.TYPE_SYSTEM && (w.isActive()||w.isFocused()))return null;
            if(type==AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER)return null;
            if(type==AccessibilityWindowInfo.TYPE_INPUT_METHOD){
                if(target!=null || w.getDisplayId()!=MainActivity.liveDisplayId)return null;
                target=w;
            }
        }
        return target;
    }
    private int liveType=0,liveSampleCount=0,livePrevious=0;
    private long liveNext=0;
    private boolean livePending=false;
    private final Rect liveBounds=new Rect();
    static void beginLiveTest(){
        BorderService s=instance;
        liveStatus=s==null?"請先啟用無障礙服務":"等待空白測試鍵盤";
        liveDisplayStatus="多顯示器：等待採樣";
        if(s!=null){s.liveType=0;s.livePrevious=0;s.liveSampleCount=0;s.liveNext=0;s.liveBounds.setEmpty();s.handler.post(s::update);}
    }
    static void endLiveTest(){
        liveStatus="即時辨識：已停止｜最後結果："+liveStatus;
        BorderService s=instance;
        if(s!=null){s.liveType=0;s.livePrevious=0;s.liveSampleCount=0;s.liveBounds.setEmpty();s.handler.post(s::update);}
    }
    private boolean liveEligible(){
        return Build.VERSION.SDK_INT>=34 && MainActivity.liveTest && MainActivity.testVisible &&
            MainActivity.keyPreviewReady && MainActivity.liveFieldReady && unlocked() && baiduSelected() &&
            SystemClock.uptimeMillis()<MainActivity.liveDeadline;
    }
    private boolean validLiveWindow(int id,int displayId,Rect expected){
        if(!liveEligible() || id<0 || displayId!=MainActivity.liveDisplayId)return false;
        try{
            AccessibilityWindowInfo w=findLiveIme();
            if(w==null || w.getId()!=id || w.getDisplayId()!=displayId)return false;
            Rect r=new Rect();w.getBoundsInScreen(r);
            if(!r.equals(expected))return false;
            android.view.accessibility.AccessibilityNodeInfo root=w.getRoot();
            if(root==null)return false;
            try{
                CharSequence pkg=root.getPackageName();
                return pkg!=null && "com.baidu.input".contentEquals(pkg);
            }finally{root.recycle();}
        }catch(RuntimeException e){return false;}
    }
    private int liveLayout(Rect screen,Rect ime,int id,int displayId){
        if(!liveEligible() || !validLiveWindow(id,displayId,ime)){
            liveType=0;livePrevious=0;liveSampleCount=0;liveBounds.setEmpty();
            liveStatus=id<0?"即時辨識：系統未提供 IME 視窗；僅保留整體外框":"即時辨識：視窗或測試條件未確認";
            return 0;
        }
        float aspect=screen.width()/(float)screen.height();
        boolean inner=aspect>.72f && aspect<.99f,outer=aspect>.37f && aspect<.49f;
        float height=ime.height()/(float)screen.height();
        if((!inner&&!outer) || Math.abs(ime.left-screen.left)>screen.width()*.008f ||
            Math.abs(ime.right-screen.right)>screen.width()*.008f ||
            Math.abs(screen.bottom-ime.bottom)>screen.height()*.008f ||
            !(inner?(Math.abs(height-.3882f)<.011f||Math.abs(height-.362f)<.011f):Math.abs(height-.433f)<.018f)){
            liveType=0;livePrevious=0;liveSampleCount=0;liveBounds.setEmpty();
            liveStatus="即時辨識：非標準中英文尺寸，保留整體外框";return 0;
        }
        if(!liveBounds.equals(ime)){liveType=0;livePrevious=0;liveSampleCount=0;liveBounds.set(ime);}
        long now=SystemClock.uptimeMillis();
        if(!livePending && now>=liveNext){
            liveNext=now+1100;livePending=true;
            final int generation=MainActivity.liveGeneration;
            final Rect expected=new Rect(ime);
            try{
                takeScreenshotOfWindow(id,getMainExecutor(),new AccessibilityService.TakeScreenshotCallback(){
                    @Override public void onSuccess(AccessibilityService.ScreenshotResult result){
                        livePending=false;
                        android.hardware.HardwareBuffer buffer=result.getHardwareBuffer();
                        Bitmap hw=null,software=null;
                        try{
                            if(generation!=MainActivity.liveGeneration || !validLiveWindow(id,displayId,expected) || !liveBounds.equals(expected))return;
                            hw=Bitmap.wrapHardwareBuffer(buffer,result.getColorSpace());
                            if(hw==null || Math.abs(hw.getWidth()-expected.width())>3 || Math.abs(hw.getHeight()-expected.height())>3){
                                liveType=0;livePrevious=0;liveSampleCount=0;liveStatus="即時辨識：視窗圖像尺寸不符";return;
                            }
                            software=hw.copy(Bitmap.Config.ARGB_8888,false);
                            if(software==null){liveType=0;livePrevious=0;liveSampleCount=0;liveStatus="即時辨識：圖像無法讀取";return;}
                            int type=GeometryProbe.layoutType(GeometryProbe.analyzeWindow(software,inner));
                            if(type==0){liveType=0;livePrevious=0;liveSampleCount=0;liveStatus="即時辨識：未知布局，保留整體外框";}
                            else{
                                if(type!=livePrevious){livePrevious=type;liveSampleCount=1;liveType=0;}
                                else if(liveSampleCount<2)liveSampleCount++;
                                if(liveSampleCount>=2)liveType=type;
                                liveStatus="即時辨識："+(type==1?"中文注音":"英文 QWERTY")+"｜"+(liveType==0?"等待第二次確認":"已確認，測試頁套用格子");
                            }
                        }catch(RuntimeException e){liveType=0;livePrevious=0;liveSampleCount=0;liveStatus="即時辨識：圖像處理失敗";}
                        finally{if(software!=null)software.recycle();if(hw!=null)hw.recycle();buffer.close();handler.post(BorderService.this::update);}
                    }
                    @Override public void onFailure(int errorCode){
                        livePending=false;
                        if(generation!=MainActivity.liveGeneration)return;
                        liveType=0;livePrevious=0;liveSampleCount=0;
                        liveStatus="即時辨識：指定視窗擷取失敗，代碼 "+errorCode;
                        handler.post(BorderService.this::update);
                    }
                });
            }catch(RuntimeException e){livePending=false;liveType=0;livePrevious=0;liveSampleCount=0;liveStatus="即時辨識：指定視窗擷取不可用";}
        }
        return liveType==1?(inner?1:2):liveType==2?(inner?3:4):0;
    }
    private int calibratedLayout(Rect screen,Rect ime){
        if(screen.isEmpty() || ime.isEmpty() || screen.height()<=screen.width() ||
            Math.abs(ime.left-screen.left)>screen.width()*.008f ||
            Math.abs(ime.right-screen.right)>screen.width()*.008f)return 0;
        float aspect=screen.width()/(float)screen.height();
        float height=ime.height()/(float)screen.height();
        float bottomGap=(screen.bottom-ime.bottom)/(float)screen.height();
        boolean inner=aspect>.72f && aspect<.99f,outer=aspect>.37f && aspect<.49f;
        // TEST19: explicit template selection shared across fold profiles.
        // The foreground and visibility checks still gate every drawing.
        int quick=prefs.getInt("quick_layout19",0);
        if(quick==1)return 0;
        if(quick==4){
            if(!prefs.getBoolean("keys_numeric",true) || bottomGap<=.035f || bottomGap>=.07f)return 0;
            if(inner && Math.abs(height-.312f)<.013f)return 5;
            if(outer && Math.abs(height-.379f)<.014f)return 6;
            return 0;
        }
        if(quick==2 || quick==3){
            if(Math.abs(bottomGap)>.008f)return 0;
            if(inner && quick==2 && Math.abs(height-.3882f)<.011f)return 1;
            if(inner && quick==3 && Math.abs(height-.362f)<.011f)return 3;
            if(outer && Math.abs(height-.433f)<.018f)return quick==2?2:4;
            return 0;
        }
        // TEST15: numeric and symbols share this geometry. Only a deliberate,
        // foreground test-page preview may use the numeric template.
        if(MainActivity.testVisible && MainActivity.keyPreviewReady && MainActivity.numericPreview
                && prefs.getBoolean("keys_numeric",true) && bottomGap>.035f && bottomGap<.07f){
            if(inner && Math.abs(height-.312f)<.013f)return 5;
            if(outer && Math.abs(height-.379f)<.014f)return 6;
        }
        if(Math.abs(bottomGap)>.008f)return 0;
        if(aspect>.72f && aspect<.99f){
            int mode=prefs.getInt("key_mode_inner",0); // auto / Zhuyin / English / off
            if(mode==3)return 0;
            // Non-overlapping measured bands; this is an estimate, not language detection.
            if(Math.abs(height-.3882f)<.011f && (mode==0||mode==1))return 1;
            if(Math.abs(height-.362f)<.011f && (mode==0||mode==2))return 3;
        }
        if(aspect>.37f && aspect<.49f && Math.abs(height-.433f)<.018f){
            // Outer Zhuyin and English have identical geometry. Never infer the language.
            int mode=prefs.getInt("key_mode_outer",0); // off / Zhuyin / English
            if(mode==1)return 2;
            if(mode==2)return 4;
            if(mode==3){
                String zh=prefs.getString("subtype_zh",""),en=prefs.getString("subtype_en","");
                if(zh.isEmpty() || en.isEmpty() || zh.equals(en))return 0;
                String current=currentSubtype(this);
                if(current.equals(zh))return 2;
                if(current.equals(en))return 4;
            }
        }
        return 0;
    }
    // Single user-initiated sample, only on the assistant's own dummy field.
    // Aggregate geometry only; never access text, descriptions, input events,
    // screenshots, active application roots or network. No background sampling.
    static String sampleLayout(){
        BorderService svc=instance;
        if(svc==null)return "無障礙服務未啟用";
        if(!MainActivity.testVisible || !MainActivity.keyPreviewReady ||
                !svc.unlocked() || !svc.baiduSelected())return "請在本頁開啟百度測試鍵盤";
        try{
            List<AccessibilityWindowInfo> windows=svc.getWindows();
            if(windows==null)return "系統未提供視窗清單";
            AccessibilityWindowInfo keyboard=null;
            int count=0;
            for(AccessibilityWindowInfo w:windows){
                if(w.getType()==AccessibilityWindowInfo.TYPE_SYSTEM && (w.isFocused()||w.isActive()))
                    return "系統面板開啟，已停止採樣";
                if(w.getType()==AccessibilityWindowInfo.TYPE_INPUT_METHOD){keyboard=w;count++;}
            }
            if(count!=1)return "IME 視窗數："+count+"；無法確認單一鍵盤結構";
            Rect bounds=new Rect();keyboard.getBoundsInScreen(bounds);
            if(bounds.isEmpty())return "IME 視窗範圍無效";
            android.view.accessibility.AccessibilityNodeInfo node=keyboard.getRoot();
            if(node==null)return "IME 視窗存在，但未提供根節點";
            try{
                CharSequence pkg=node.getPackageName();
                if(pkg==null || !"com.baidu.input".contentEquals(pkg))
                    return "IME 根節點來源未確認，停止採樣";
                int[] counts=new int[3]; // visited, visible geometric leaves, truncated
                int[] bins=new int[20];
                sampleGeometry(node,bounds,0,counts,bins);
                return "IME "+bounds.width()+"×"+bounds.height()+"｜根子節點 "+node.getChildCount()+
                    "｜節點總數 "+counts[0]+"｜可見末端 "+counts[1]+
                    "｜高度分區計數 "+java.util.Arrays.toString(bins)+
                    (counts[2]!=0?"｜已達採樣上限":"");
            }finally{node.recycle();}
        }catch(RuntimeException e){return "系統未提供可用結構或採樣失敗";}
    }
    private static void sampleGeometry(android.view.accessibility.AccessibilityNodeInfo node,
            Rect bounds,int depth,int[] counts,int[] bins){
        if(!MainActivity.testVisible || !MainActivity.keyPreviewReady || counts[0]>=160 || depth>7){
            counts[2]=1;return;
        }
        CharSequence pkg=node.getPackageName();
        if(pkg==null || !"com.baidu.input".contentEquals(pkg))return;
        counts[0]++;
        int children=node.getChildCount();
        if(children==0){
            Rect r=new Rect();node.getBoundsInScreen(r);
            if(node.isVisibleToUser() && bounds.contains(r) && r.width()>0 && r.height()>0){
                counts[1]++;
                int bin=Math.max(0,Math.min(19,(int)(20L*(r.centerY()-bounds.top)/bounds.height())));
                bins[bin]++;
            }
            return;
        }
        for(int i=0;i<children;i++){
            if(counts[0]>=160 || i>=80){counts[2]=1;break;}
            android.view.accessibility.AccessibilityNodeInfo child=node.getChild(i);
            if(child!=null){try{sampleGeometry(child,bounds,depth+1,counts,bins);}finally{child.recycle();}}
        }
    }
    private View insetProbe;
    private SurfaceControlViewHost attachedHost;
    private SurfaceControlViewHost.SurfacePackage attachedPackage;
    private SurfaceControl attachedSurface;
    private FrameView attachedFrame;
    private int attachedId=-1, attachedDisplay=-1;
    private final Rect attachedBounds=new Rect();
    private long attachmentRetryAfter=0;
    private boolean displayAttached=false;
    static volatile String displayStatus="顯示器附加：尚未測試";
    private boolean displayEnabled(){return prefs!=null && prefs.getBoolean("attach_display",false);}
    @android.annotation.TargetApi(34)
    private boolean drawDisplayAttached(Rect screen,Rect ime,Rect clip,java.util.List<Rect> cuts){
        if(Build.VERSION.SDK_INT<34 || !displayEnabled() || screen.left!=0 || screen.top!=0)return false;
        // Reuse only the current default display, never draw on another physical display.
        android.hardware.display.DisplayManager dm=(android.hardware.display.DisplayManager)getSystemService(DISPLAY_SERVICE);
        Display display=dm==null?null:dm.getDisplay(Display.DEFAULT_DISPLAY);
        if(display==null)return false;
        android.util.DisplayMetrics metrics=new android.util.DisplayMetrics();
        display.getRealMetrics(metrics);
        if(metrics.widthPixels!=screen.width() || metrics.heightPixels!=screen.height()){
            displayStatus="顯示器附加：尺寸不一致，使用原外框";return false;
        }
        if(displayAttached && attachedHost!=null && attachedBounds.equals(screen)){
            attachedFrame.setGeometry(ime,clip,cuts);return true;
        }
        releaseAttached();
        if(SystemClock.uptimeMillis()<attachmentRetryAfter)return false;
        try{
            Context dc=createDisplayContext(display);
            attachedHost=new SurfaceControlViewHost(dc,display,(IBinder)null);
            attachedFrame=new FrameView(dc,prefs,true);
            attachedFrame.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            attachedFrame.setFocusable(false);attachedFrame.setClickable(false);
            // Keep content blank until the empty touch region is configured.
            attachedHost.setView(attachedFrame,screen.width(),screen.height());
            AttachedSurfaceControl rootSurface=attachedFrame.getRootSurfaceControl();
            if(rootSurface==null)throw new IllegalStateException("Touchable region unavailable");
            rootSurface.setTouchableRegion(new Region());
            attachedPackage=attachedHost.getSurfacePackage();
            if(attachedPackage==null)throw new IllegalStateException("Surface package unavailable");
            attachedSurface=attachedPackage.getSurfaceControl();
            if(attachedSurface==null || !attachedSurface.isValid())throw new IllegalStateException("Surface unavailable");
            attachAccessibilityOverlayToDisplay(display.getDisplayId(),attachedSurface);
            displayAttached=true;attachedDisplay=display.getDisplayId();attachedBounds.set(screen);
            attachedFrame.setGeometry(ime,clip,cuts);
            return true;
        }catch(RuntimeException|LinkageError ex){
            releaseAttached();attachmentRetryAfter=SystemClock.uptimeMillis()+3000;
            displayStatus="顯示器附加：建立失敗，使用原外框";return false;
        }
    }
    private long shadeProbeUntil=0;
    static volatile String attachStatus="視窗附加：尚未測試";
    private boolean attachEnabled(){return prefs!=null && prefs.getBoolean("attach_ime",false);}
    private void releaseAttached(){
        if(attachedFrame!=null){attachedFrame.setBounds(new Rect());attachedFrame=null;}
        if(attachedSurface!=null){
            try(SurfaceControl.Transaction tx=new SurfaceControl.Transaction()){
                tx.reparent(attachedSurface,null).apply();
            }catch(RuntimeException ignored){}
        }
        if(attachedPackage!=null){try{attachedPackage.release();}catch(RuntimeException ignored){}}
        if(attachedHost!=null){try{attachedHost.release();}catch(RuntimeException ignored){}}
        attachedHost=null;attachedPackage=null;attachedSurface=null;
        attachedId=attachedDisplay=-1;attachedBounds.setEmpty();displayAttached=false;
    }
    @android.annotation.TargetApi(34)
    private boolean drawAttached(int id,int displayId,Rect ime){
        if(Build.VERSION.SDK_INT<34 || !attachEnabled() || id<0 || ime.isEmpty())return false;
        if(!displayAttached && attachedHost!=null && attachedId==id && attachedDisplay==displayId && attachedBounds.equals(ime)){
            attachedFrame.invalidate();return true;
        }
        releaseAttached();
        if(SystemClock.uptimeMillis()<attachmentRetryAfter)return false;
        try{
            android.hardware.display.DisplayManager dm=(android.hardware.display.DisplayManager)getSystemService(DISPLAY_SERVICE);
            Display display=dm==null?null:dm.getDisplay(displayId);
            if(display==null)throw new IllegalStateException("Display unavailable");
            // A non-interactive surface, parented only to an OS-reported IME window.
            Context dc=createDisplayContext(display);
            attachedHost=new SurfaceControlViewHost(dc,display,(IBinder)null);
            attachedFrame=new FrameView(dc,prefs,true);
            attachedFrame.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            attachedFrame.setBounds(new Rect(0,0,ime.width(),ime.height()));
            // SDK 35 exposes the three-argument overload only.
            attachedFrame.setFocusable(false);
            attachedFrame.setClickable(false);
            attachedHost.setView(attachedFrame,ime.width(),ime.height());
            // Require an empty touchable region before exposing the surface.
            // If the public API cannot provide it, fall back to the legacy overlay.
            AttachedSurfaceControl rootSurface=attachedFrame.getRootSurfaceControl();
            if(rootSurface==null)throw new IllegalStateException("Touchable region unavailable");
            rootSurface.setTouchableRegion(new Region());
            attachedPackage=attachedHost.getSurfacePackage();
            if(attachedPackage==null)throw new IllegalStateException("Surface package unavailable");
            attachedSurface=attachedPackage.getSurfaceControl();
            if(attachedSurface==null || !attachedSurface.isValid())throw new IllegalStateException("Surface unavailable");
            attachAccessibilityOverlayToWindow(id,attachedSurface);
            attachedId=id;attachedDisplay=displayId;attachedBounds.set(ime);
            return true;
        }catch(RuntimeException|LinkageError ex){
            releaseAttached();attachmentRetryAfter=SystemClock.uptimeMillis()+3000;
            attachStatus="視窗附加：系統拒絕或不相容，使用原外框";
            return false;
        }
    }
    // Only window identity and package metadata; never read nodes or typed text.
    private int allowedWindow = -1;
    private final android.util.SparseBooleanArray systemUiWindows=new android.util.SparseBooleanArray();
    static volatile String shadeStatus="通知欄同時顯示：尚未測試";
    // Only numeric geometry and boolean decisions, in memory. No package names,
    // notification contents, titles, text, screenshots or node inspection.
    // Separate pinned slots: ordinary foreground transitions cannot overwrite panel samples.
    private static String firstPanel="",lastPanel="",lastRecovery="",lastForeground="",ownPanel="";
    static volatile String shadeDiagnostics="尚無診斷紀錄";
    static void clearShadeDiagnostics(){
        firstPanel=lastPanel=lastRecovery=lastForeground=ownPanel="";
        shadeDiagnostics="尚無診斷紀錄";
    }
    private static void publishShade(){
        String s="【跨 APP 首次系統面板】\n"+(firstPanel.isEmpty()?"尚未捕捉":firstPanel)+
            "\n\n【跨 APP 最近系統面板】\n"+(lastPanel.isEmpty()?"尚未捕捉":lastPanel)+
            "\n\n【最近恢復】\n"+(lastRecovery.isEmpty()?"尚未捕捉":lastRecovery)+
            "\n\n【助手內部對照】\n"+(ownPanel.isEmpty()?"尚未捕捉":ownPanel)+
            "\n\n【最近一般前景切換】\n"+(lastForeground.isEmpty()?"尚未捕捉":lastForeground);
        if(!s.equals(shadeDiagnostics))shadeDiagnostics=s;
    }
    private static void recordShade(String s){
        if(s.startsWith("前景暫停"))lastForeground=s;
        else if(s.startsWith("收起系統視窗"))lastRecovery=s;
        else {if(firstPanel.isEmpty())firstPanel=s;lastPanel=s;}
        publishShade();
    }
    private static void recordOwnPanel(String s){ownPanel=s;publishShade();}
    private static String regionInfo(AccessibilityWindowInfo w){
        if(Build.VERSION.SDK_INT<30)return "區域API不支援";
        Region r=new Region();w.getRegionInScreen(r);
        if(r.isEmpty())return "觸控區域空";
        int count=0;RegionIterator it=new RegionIterator(r);Rect piece=new Rect();
        while(count<128 && it.next(piece))count++;
        return "觸控區域矩形="+count+(count==128?"+":"")+"；層級="+w.getLayer();
    }
    private String probeDiagnostic(){
        if(Build.VERSION.SDK_INT<30 || insetProbe==null || !insetProbe.isAttachedToWindow())return "備援未就緒";
        WindowInsets insets=insetProbe.getRootWindowInsets();
        if(insets==null)return "備援無資料";
        return "IME可見="+insets.isVisible(WindowInsets.Type.ime())+
            " 高度="+insets.getInsets(WindowInsets.Type.ime()).bottom;
    }
    private static String dims(Rect r){return r.isEmpty()?"無":r.width()+"×"+r.height()+"，頂="+r.top+"，底="+r.bottom;}
    private boolean shadeEnabled(){return prefs!=null && prefs.getBoolean("shade_partial",false);}
    private void shadeReport(String s){shadeStatus="通知欄同時顯示："+s;}
    private boolean systemPaused=false;
    private long recoveryUntil=0;
    private int systemPauses=0, recoveries=0;
    static volatile String recoveryStatus="系統視窗暫停 0 次｜恢復 0 次";
    private void reportRecovery(){
        recoveryStatus="系統視窗暫停 "+systemPauses+" 次｜恢復 "+recoveries+" 次";
    }
    private void clearRecovery(){systemPaused=false;recoveryUntil=0;shadeProbeUntil=0;}
    private boolean recovering(){return SystemClock.uptimeMillis()<recoveryUntil;}
    private void wakeRecovery(){recoveryUntil=SystemClock.uptimeMillis()+2200L;}
    private final android.util.SparseBooleanArray allowedWindows = new android.util.SparseBooleanArray();
    static volatile String lastCrossStatus = "尚未測試跨 APP";
    private void crossStatus(String s){status=s;lastCrossStatus=s;}
    private void resetIdentity(){allowedWindow=-1;allowedWindows.clear();systemUiWindows.clear();clearRecovery();}
    private boolean isAllowedWindow(AccessibilityWindowInfo w){
        return w!=null && allowedWindows.get(w.getId(),false);
    }
    private void suspendDrawing(){
        keyDrawingAllowed=false;
        releaseAttached();
        if(frame!=null){last.setEmpty();frame.setBounds(last);}
    }
    private boolean crossEnabled(){return prefs!=null && prefs.getBoolean("global",false);}
    private static boolean allowedPackage(String p){
        return "com.openai.chatgpt".equals(p) || "jp.naver.line.android".equals(p)
            || "com.google.android.apps.messaging".equals(p);
    }
    private boolean unlocked(){
        android.app.KeyguardManager k=(android.app.KeyguardManager)getSystemService(KEYGUARD_SERVICE);
        PowerManager p=(PowerManager)getSystemService(POWER_SERVICE);
        return k!=null && p!=null && p.isInteractive() && !k.isKeyguardLocked();
    }
    private void removeProbe(){
        if(insetProbe!=null){try{wm.removeViewImmediate(insetProbe);}catch(RuntimeException ignored){} insetProbe=null;}
    }
    private void ensureProbe(){
        if(insetProbe!=null || Build.VERSION.SDK_INT<30)return;
        View v=new View(this);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        v.setBackgroundColor(Color.TRANSPARENT);
        // Wake the normal guarded update when the OS reports new keyboard geometry.
        v.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener(){
            private int lastBottom=-1;
            private boolean lastVisible=false;
            @Override public WindowInsets onApplyWindowInsets(View view,WindowInsets insets){
                int bottom=insets.getInsets(WindowInsets.Type.ime()).bottom;
                boolean visible=insets.isVisible(WindowInsets.Type.ime());
                if(bottom!=lastBottom || visible!=lastVisible){
                    lastBottom=bottom;lastVisible=visible;
                    handler.removeCallbacks(refreshTask);handler.postDelayed(refreshTask,45);
                }
                return insets;
            }
        });
        WindowManager.LayoutParams lp=new WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE|WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|
            WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM|WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT);
        lp.gravity=Gravity.TOP|Gravity.LEFT;
        lp.setFitInsetsTypes(0);
        lp.softInputMode=WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
        lp.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        try{wm.addView(v,lp);insetProbe=v;v.requestApplyInsets();}catch(RuntimeException ignored){removeProbe();}
    }
    private Rect probeBounds(Rect screen){
        Rect r=new Rect();
        if(Build.VERSION.SDK_INT<30 || insetProbe==null || !insetProbe.isAttachedToWindow())return r;
        WindowInsets insets=insetProbe.getRootWindowInsets();
        if(insets==null || !insets.isVisible(WindowInsets.Type.ime()))return r;
        int bottom=insets.getInsets(WindowInsets.Type.ime()).bottom;
        int nav=insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
        if(bottom>nav+32*getResources().getDisplayMetrics().density && bottom<screen.height()*0.90f)
            r.set(screen.left,screen.bottom-bottom,screen.right,screen.bottom);
        return r;
    }
    private final Rect last = new Rect();
    private final Runnable poll = new Runnable(){public void run(){update(); handler.postDelayed(this, recovering()?120:350);}};
    static void refreshNow(){ BorderService s=instance; if(s!=null) s.handler.post(s::update); }
    @Override protected void onServiceConnected(){super.onServiceConnected(); instance=this; wm=(WindowManager)getSystemService(WINDOW_SERVICE); prefs=getSharedPreferences("visual",MODE_PRIVATE); handler.removeCallbacks(poll); handler.post(poll);}
    @Override public void onAccessibilityEvent(AccessibilityEvent event){
        // Associate package metadata with individual windows. Never inspect event text or nodes.
        if(crossEnabled() && event!=null){
            int id=event.getWindowId();
            if(event.getEventType()==AccessibilityEvent.TYPE_WINDOWS_CHANGED &&
                (event.getWindowChanges() & AccessibilityEvent.WINDOWS_CHANGE_REMOVED)!=0){
                allowedWindows.delete(id);systemUiWindows.delete(id);
                if(allowedWindow==id)allowedWindow=-1;
            } else if(event.getEventType()==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && id>=0){
                CharSequence pkg=event.getPackageName();
                if(pkg!=null){
                    if("com.android.systemui".contentEquals(pkg))systemUiWindows.put(id,true);
                    else systemUiWindows.delete(id);
                    if(allowedPackage(pkg.toString())) allowedWindows.put(id,true);
                    else {
                        allowedWindows.delete(id);
                        if(allowedWindow==id)allowedWindow=-1;
                    }
                }
            }
        }
        // Coalesce bursts of IME/overlay/window events; polling remains as backup.
        handler.removeCallbacks(refreshTask);
        if(systemPaused || (shadeEnabled() && event!=null && event.getEventType()==AccessibilityEvent.TYPE_WINDOWS_CHANGED)) update();
        else handler.postDelayed(refreshTask,45);
    }
    private final Runnable refreshTask=()->update();
    private void removeFrame(){keyDrawingAllowed=false;releaseAttached();removeLegacyFrame();}
    private void removeLegacyFrame(){
        if(frame!=null){try{wm.removeViewImmediate(frame);}catch(RuntimeException ignored){} frame=null;} last.setEmpty();
    }
    private void update(){
        keyDrawingAllowed=false;
        if(prefs==null || wm==null)return;
        boolean own=MainActivity.testVisible;
        if(!prefs.getBoolean("enabled",false) || !unlocked() || (!own && !crossEnabled())){
            removeFrame();removeProbe();resetIdentity();
            status="服務已啟用｜外框關閉或跨 APP 未啟用";return;
        }
        Rect screen;
        if(Build.VERSION.SDK_INT>=30) screen=wm.getCurrentWindowMetrics().getBounds();
        else {android.util.DisplayMetrics dm=new android.util.DisplayMetrics();wm.getDefaultDisplay().getRealMetrics(dm);screen=new Rect(0,0,dm.widthPixels,dm.heightPixels);}
        Rect ime=new Rect();
        int imeId=-1,imeDisplay=-1;
        String detection="視窗清單";
        AccessibilityWindowInfo focused=null,active=null;
        boolean blocked=false, systemWindow=false, previousPresent=false;
        boolean shadeCandidate=true, splitOrUnknown=false;
        Rect shadeBounds=new Rect();
        Rect focusedSystemBounds=new Rect();
        int focusedSystemCount=0, knownSystemCount=0;
        String panelRegions="", imeRegion="IME視窗不存在";
        boolean ownSystemFocused=false;
        Rect ownSystemBounds=new Rect();
        String probeBefore=shadeEnabled()?probeDiagnostic():"未啟用";
        java.util.ArrayList<Rect> systemCuts=new java.util.ArrayList<>();
        boolean partial=false;
        Rect visibleClip=null;
        try {
            List<AccessibilityWindowInfo> windows=getWindows();
            if(windows!=null) {
                for(AccessibilityWindowInfo w:windows){
                    int type=w.getType();
                    if(type==AccessibilityWindowInfo.TYPE_SYSTEM){
                        Rect systemBounds=new Rect();w.getBoundsInScreen(systemBounds);
                        if(!systemBounds.isEmpty())systemCuts.add(systemBounds);
                        if(w.isFocused() || w.isActive()){
                            if(shadeEnabled() && panelRegions.length()<220)panelRegions+=regionInfo(w)+"；";
                            if(own){ownSystemFocused=true;ownSystemBounds.union(systemBounds);}
                        }
                    }
                    if(type==AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER ||
                        (!own && type==AccessibilityWindowInfo.TYPE_APPLICATION &&
                            (w.isActive() || w.isFocused()) && !isAllowedWindow(w)))splitOrUnknown=true;
                    if(!own && type==AccessibilityWindowInfo.TYPE_APPLICATION &&
                        w.getId()==allowedWindow && isAllowedWindow(w)){
                        Rect previousBounds=new Rect();w.getBoundsInScreen(previousBounds);
                        previousPresent=previousBounds.width()>=screen.width()*0.90f && !w.isInPictureInPictureMode();
                    }
                    if(type==AccessibilityWindowInfo.TYPE_INPUT_METHOD && ime.isEmpty()){
                        w.getBoundsInScreen(ime);
                        if(!ime.isEmpty()){imeId=w.getId();imeDisplay=w.getDisplayId();}
                        if(shadeEnabled())imeRegion=regionInfo(w);
                    }
                    if(!own && type==AccessibilityWindowInfo.TYPE_APPLICATION){
                        if(w.isFocused()){
                            if(focused!=null && focused.getId()!=w.getId())blocked=true;
                            focused=w;
                        }
                        if(w.isActive()){
                            if(active!=null && active.getId()!=w.getId())blocked=true;
                            active=w;
                        }
                    } else if(!own && type==AccessibilityWindowInfo.TYPE_SYSTEM && (w.isFocused() || w.isActive())){
                        blocked=true;systemWindow=true;
                        Rect b=new Rect();w.getBoundsInScreen(b);
                        focusedSystemCount++;
                        if(systemUiWindows.get(w.getId(),false))knownSystemCount++;
                        if(!b.isEmpty()){if(focusedSystemBounds.isEmpty())focusedSystemBounds.set(b);else focusedSystemBounds.union(b);}
                        // Only a positively identified, top-anchored SystemUI panel.
                        // A full-screen panel, unknown system dialog or empty bounds fails closed.
                        if(!systemUiWindows.get(w.getId(),false) || b.isEmpty() ||
                            b.top>screen.top+48*getResources().getDisplayMetrics().density ||
                            b.width()<screen.width()*0.90f || b.bottom>=screen.bottom ||
                            b.height()<80*getResources().getDisplayMetrics().density)shadeCandidate=false;
                        else if(shadeBounds.isEmpty())shadeBounds.set(b);else shadeBounds.union(b);
                    } else if(!own && type==AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER)blocked=true;
                }
                // Discard identity when a previously seen window disappears.
                for(int i=allowedWindows.size()-1;i>=0;i--){
                    int id=allowedWindows.keyAt(i);boolean present=false;
                    for(AccessibilityWindowInfo w:windows)if(w.getId()==id && w.getType()==AccessibilityWindowInfo.TYPE_APPLICATION){present=true;break;}
                    if(!present && id!=allowedWindow) {
                        // Removal events also invalidate IDs; keep pending event identities until next removal.
                        // Limit retained entries to avoid retaining a long history.
                        if(allowedWindows.size()>24)allowedWindows.delete(id);
                    }
                }
            }
        } catch(RuntimeException e){ime.setEmpty();blocked=true;shadeCandidate=false;splitOrUnknown=true;}
        if(!own){
            // TEST06 is opt-in. No rendering inside the notification panel itself.
            if(systemWindow){
                if(!systemPaused){
                    systemPaused=true;systemPauses++;reportRecovery();
                    // A short passive-only observation window; no drawing is authorized by it.
                    shadeProbeUntil=SystemClock.uptimeMillis()+5000L;
                }
                if(!previousPresent){
                    allowedWindow=-1;
                    boolean observe=attachEnabled() && shadeEnabled() && !splitOrUnknown &&
                        focusedSystemCount>0 && knownSystemCount==focusedSystemCount &&
                        insetProbe!=null && SystemClock.uptimeMillis()<shadeProbeUntil;
                    if(!observe)removeProbe();
                }
                if(shadeEnabled() && crossEnabled() && previousPresent && shadeCandidate &&
                        !splitOrUnknown && !shadeBounds.isEmpty() && Build.VERSION.SDK_INT>=30){
                    // Current geometry only; never draw from cached keyboard height.
                    ensureProbe();
                    if(ime.isEmpty()){ime.set(probeBounds(screen));detection="通知欄｜即時高度";}
                    else detection="通知欄｜鍵盤視窗";
                    if(!ime.isEmpty()){
                        visibleClip=new Rect(ime);
                        visibleClip.top=Math.max(visibleClip.top,shadeBounds.bottom);
                        if(!visibleClip.isEmpty()){
                            Region remaining=new Region(visibleClip);
                            for(Rect cut:systemCuts)remaining.op(cut,Region.Op.DIFFERENCE);
                            partial=!remaining.isEmpty();
                        }
                    }
                }
                if(!partial){
                    if(shadeEnabled()){
                        String reason=!previousPresent?"原APP視窗未確認":
                            (!shadeCandidate || shadeBounds.isEmpty())?"面板未確認或範圍不符":
                            splitOrUnknown?"其他前景或分割視窗":
                            ime.isEmpty()?"無即時鍵盤範圍":"無未遮蔽區域";
                        recordShade("暫停："+reason+"\n螢幕 "+dims(screen)+
                            "\n系統面板 "+dims(focusedSystemBounds)+"；已辨識 "+knownSystemCount+"/"+focusedSystemCount+
                            "\n原APP="+previousPresent+"；其他視窗="+splitOrUnknown+
                            "\n面板 "+panelRegions+
                            "\n鍵盤 "+dims(ime)+"；"+imeRegion+
                            "\n備援（判斷前）"+probeBefore+"；（判斷後）"+probeDiagnostic());
                    }
                    removeFrame();
                    if(displayEnabled())displayStatus="顯示器附加：面板可見區域無法確認，暫停（不強制繪圖）";
                    if(attachEnabled())attachStatus="視窗附加：系統面板遮蔽或缺少可驗證視窗，暫停｜"+probeDiagnostic();
                    shadeReport("未確認可見鍵盤區域，安全隱藏");
                    crossStatus("系統視窗開啟｜外框暫停，收起後重新偵測");
                    return;
                }
            }
            if(!partial){
            AccessibilityWindowInfo target=focused!=null?focused:active;
            // Input focus is more reliable than touch-active state while using a keyboard.
            if(target==null || !isAllowedWindow(target) || (active!=null && !isAllowedWindow(active)) || blocked){
                if(shadeEnabled())recordShade("前景暫停：未確認允許視窗或系統限制；鍵盤 "+dims(ime)+"；"+probeBefore+
                    "；焦點APP="+(focused!=null)+"；活動APP="+(active!=null)+"；限制="+blocked);
                allowedWindow=-1;removeFrame();removeProbe();crossStatus("跨 APP｜前景未確認或系統視窗，暫停");return;
            }
            Rect appBounds=new Rect();target.getBoundsInScreen(appBounds);
            if(appBounds.width()<screen.width()*0.90f || target.isInPictureInPictureMode()){
                allowedWindow=-1;removeFrame();removeProbe();crossStatus("跨 APP｜非全寬視窗，暫停");return;
            }
            if(allowedWindow!=target.getId()){removeFrame();removeProbe();allowedWindow=target.getId();}
            // Only after the normal foreground identity checks succeed, restart
            // the geometry detection. Do not reuse old keyboard coordinates.
            boolean returning=systemPaused;
            if(returning){systemPaused=false;wakeRecovery();}
            ensureProbe();
            if(returning && insetProbe!=null)insetProbe.requestApplyInsets();
            if(ime.isEmpty()){
                ime.set(probeBounds(screen));
                detection="跨 APP 高度備援";
            }
            }
        } else {
            removeProbe();
            if(ime.isEmpty()){ime.set(MainActivity.getInsetIme());detection="系統鍵盤高度備援";}
            if(shadeEnabled() && ownSystemFocused)recordOwnPanel("系統面板 "+dims(ownSystemBounds)+"；"+panelRegions+
                "\n鍵盤 "+dims(ime)+"；"+imeRegion+"；來源="+detection);
        }
        if(ime.isEmpty()){
            if(own && MainActivity.liveTest){liveType=0;livePrevious=0;liveSampleCount=0;liveBounds.setEmpty();liveStatus="即時辨識：等待鍵盤";}
            if(own)removeFrame();else suspendDrawing();
            String s="等待鍵盤彈出｜視窗及高度皆未偵測";
            if(own)status=s;else crossStatus(s);
            return;
        }
        if(!ime.intersect(screen)||ime.height()<40||ime.height()>screen.height()*0.90f){removeFrame();status="鍵盤範圍異常，已停止外框";return;}
        // Only after normal foreground/visibility checks. The layout is manually selected,
        // not inferred from text or keyboard nodes. Reject uncalibrated geometry.
        boolean wanted=prefs.getBoolean("keys_preview",false);
        boolean crossKeys=prefs.getBoolean("keys_cross",false);
        if(own && MainActivity.liveTest){
            keyLayout=0;
            if(!ownSystemFocused && !partial && !systemWindow && liveEligible()){
                AccessibilityWindowInfo liveIme=findLiveIme();
                if(liveIme==null){
                    liveType=0;livePrevious=0;liveSampleCount=0;liveBounds.setEmpty();
                    liveStatus="即時辨識：本頁顯示器未提供可確認的單一 IME；僅保留整體外框";
                }else{
                    Rect verified=new Rect();liveIme.getBoundsInScreen(verified);
                    // Keep the stable outer-border geometry unchanged; only use a
                    // verified matching window for the existing local experiment.
                    if(verified.equals(ime) && liveIme.getDisplayId()==MainActivity.liveDisplayId)
                        keyLayout=liveLayout(screen,verified,liveIme.getId(),liveIme.getDisplayId());
                    else{
                        liveType=0;livePrevious=0;liveSampleCount=0;liveBounds.setEmpty();
                        liveStatus="即時辨識：IME 與現有鍵盤範圍不符；僅保留整體外框";
                    }
                }
            }else{
                liveType=0;livePrevious=0;liveSampleCount=0;liveBounds.setEmpty();
                liveStatus="即時辨識：等待本頁空白鍵盤及個別按鍵開關";
            }
        }else keyLayout=calibratedLayout(screen,ime);
        keyDrawingAllowed=wanted && baiduSelected() && !partial && !systemWindow && !ownSystemFocused
            && keyLayout!=0 && (own?MainActivity.keyPreviewReady:crossKeys && crossEnabled());
        String layoutName=keyLayout==1?"內螢幕注音":keyLayout==2?"外螢幕注音":
            keyLayout==3?"內螢幕英文":keyLayout==4?"外螢幕英文":
            keyLayout==5?"內螢幕數字":keyLayout==6?"外螢幕數字":"未選擇或尺寸不符";
        keyLayoutStatus="按鍵布局："+layoutName+"｜"+ime.width()+"×"+ime.height()+" px｜底部間距 "+(screen.bottom-ime.bottom)+" px"+
            (keyDrawingAllowed?"｜已送出輪廓":"｜未繪製");
        if(!own){
            keyCrossStatus=keyDrawingAllowed?"跨 APP 個別按鍵：已送出 "+layoutName+"（布局需自行確認）":
                "跨 APP 個別按鍵：未啟用或尺寸／前景不符";
        }
        // Display attachment changes rendering only, not foreground or occlusion authorization.
        // The pre-existing checks above must pass; partial mode uses the same clip and cuts.
        if(!own && displayEnabled() && Build.VERSION.SDK_INT>=34 &&
                drawDisplayAttached(screen,ime,partial?visibleClip:null,
                    partial?systemCuts:java.util.Collections.emptyList())){
            removeLegacyFrame();
            displayStatus="顯示器附加：已提交非觸控圖層（實際可見待確認）";
            if(partial){
                shadeReport("顯示器附加：已送出裁切外框");
                recordShade("顯示器附加裁切（可見待確認）｜鍵盤 "+dims(ime)+"｜裁切 "+dims(visibleClip));
            } else if(recovering()){
                recoveries++;recoveryUntil=0;reportRecovery();
                if(shadeEnabled())recordShade("收起系統視窗：已恢復顯示器附加外框 "+dims(ime));
            }
            crossStatus("已偵測鍵盤："+ime.width()+" × "+ime.height()+" px｜顯示器附加");
            return;
        }
        if(!own && !displayEnabled())displayStatus="顯示器附加：關閉";
        if(displayAttached)releaseAttached();
        // Only a currently confirmed normal IME window can receive an attached surface.
        // In partial shade mode keep the existing guarded clip renderer instead.
        if(!own && !partial && attachEnabled() && Build.VERSION.SDK_INT>=34 && imeId>=0
                && drawAttached(imeId,imeDisplay,ime)){
            removeLegacyFrame();
            attachStatus="視窗附加：已提交 IME 圖層（實際顯示待確認）";
            String s="已偵測鍵盤："+ime.width()+" × "+ime.height()+" px｜視窗附加";
            if(recovering()){recoveries++;recoveryUntil=0;reportRecovery();
                if(shadeEnabled())recordShade("收起系統視窗：已恢復鍵盤附加外框 "+dims(ime));}
            crossStatus(s);return;
        }
        releaseAttached();
        if(!own){
            if(!attachEnabled())attachStatus="視窗附加：關閉，使用原方式";
            else if(Build.VERSION.SDK_INT<34)attachStatus="視窗附加：需要 Android 14，使用原方式";
            else if(imeId<0)attachStatus="視窗附加：沒有 IME 視窗 ID，使用原高度備援";
            else if(partial)attachStatus="視窗附加：部分面板模式使用原裁切方式";
        }
        if(frame==null){
            frame=new FrameView(this,prefs); frame.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            WindowManager.LayoutParams lp=new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT,WindowManager.LayoutParams.MATCH_PARENT,WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE|WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT);
            lp.gravity=Gravity.TOP|Gravity.LEFT;
            if(Build.VERSION.SDK_INT>=30){lp.setFitInsetsTypes(0);lp.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;}
            try {wm.addView(frame,lp);} catch(RuntimeException e){frame=null;status="系統拒絕外框視窗";return;}
        }
        if(partial){
            frame.setGeometry(ime,visibleClip,systemCuts);
            last.set(ime);
            shadeReport("已送出未被通知欄遮住的外框");
            recordShade("已送出裁切外框（不代表實際可見）\n螢幕 "+dims(screen)+
                "\n系統面板 "+dims(focusedSystemBounds)+"\n鍵盤 "+dims(ime)+
                "\n裁切 "+dims(visibleClip)+"；"+panelRegions+"；"+imeRegion+
                "\n備援（判斷前）"+probeBefore+"；（判斷後）"+probeDiagnostic());
        }else if(!last.equals(ime) || frame.isClipped()){
            last.set(ime);frame.setBounds(ime);
        }
        String s="已偵測鍵盤："+ime.width()+" × "+ime.height()+" px｜"+detection+"｜外框已送出";
        if(own)status=s;else {
            if(!partial && recovering()){recoveries++;recoveryUntil=0;reportRecovery();
                if(shadeEnabled())recordShade("收起系統視窗：已恢復鍵盤外框 "+dims(ime));}
            crossStatus(s);
        }
    }
    @Override public void onConfigurationChanged(Configuration config){super.onConfigurationChanged(config);removeFrame();removeProbe();clearRecovery();refreshNow();}
    @Override public void onInterrupt(){resetIdentity();removeFrame();removeProbe();}
    @Override public boolean onUnbind(android.content.Intent intent){cleanup();return super.onUnbind(intent);}
    private void cleanup(){handler.removeCallbacksAndMessages(null);removeFrame();removeProbe();resetIdentity();if(instance==this)instance=null;status="服務未啟用：請先開啟無障礙設定";}
    @Override public void onDestroy(){cleanup();super.onDestroy();}
    private static class FrameView extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG); private final Rect bounds=new Rect(); private final RectF draw=new RectF(); private final int[] loc=new int[2]; private final Matrix rotate=new Matrix(); private final SharedPreferences prefs;
        private final int[] colors={0xffff3232,0xffffc900,0xff4cff47,0xff00e5ff,0xff5966ff,0xffff38d8,0xffff3232};
        // TEST12: outline-only, manually selected standard Zhuyin geometry.
        // No node/text/keypress inspection.
        private final Paint keyPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF keyRect=new RectF();
        private final float[] hsv={0f,0.93f,1f};
        private final boolean localCoordinates;
        private void drawKey(Canvas canvas,float l,float t,float r,float b,float stroke,float radius,float hue){
            if(r-l<stroke*3 || b-t<stroke*3)return;
            keyRect.set(l+stroke/2,t+stroke/2,r-stroke/2,b-stroke/2);
            hsv[0]=(hue%360f+360f)%360f;
            keyPaint.setColor(Color.HSVToColor(hsv));
            keyPaint.setStyle(Paint.Style.STROKE);keyPaint.setStrokeWidth(stroke);
            canvas.drawRoundRect(keyRect,radius,radius,keyPaint);
        }
        private void drawKeyPreview(Canvas canvas,int speed){
            if(clip!=null || !keyDrawingAllowed || !prefs.getBoolean("keys_preview",false))return;
            float kw=bounds.width(),kh=bounds.height();
            float ratio=kw/kh;
            if(ratio<0.75f || ratio>3.1f)return;
            if(keyLayout==5 || keyLayout==6){drawNumeric(canvas,speed,keyLayout==5);return;}
            boolean inner=keyLayout==1 || keyLayout==3;
            if(keyLayout==3 || keyLayout==4){drawEnglish(canvas,speed,inner);return;}
            if(keyLayout!=1 && keyLayout!=2)return;
            String profile=inner?"inner":"outer";
            float x=bounds.left-loc[0],y=bounds.top-loc[1];
            float density=getResources().getDisplayMetrics().density;
            float stroke=prefs.getInt("key_width",2)*density;
            float radius=5*density;
            float top=(inner?.208f:.175f)+prefs.getInt("key_y_"+profile,0)/1000f;
            float pitch=(inner?.128f:.138f)+prefs.getInt("key_pitch_"+profile,0)/1000f;
            float height=(inner?.106f:.120f)+prefs.getInt("key_h_"+profile,0)/1000f;
            float gapAdjust=prefs.getInt("key_gap_"+profile,0)/2000f;
            float dx=prefs.getInt("key_x_"+profile,0)/1000f;
            float bottomDx=prefs.getInt("key_bottom_x_"+profile,0)/1000f;
            float bottomDy=prefs.getInt("key_bottom_y_"+profile,0)/1000f;
            if(top<.08f || top+4*pitch+height+bottomDy>.96f || height<=.04f ||
                pitch<=height || gapAdjust<-.004f || gapAdjust>.012f)return;
            float phase=speed==0?0:(SystemClock.uptimeMillis()%600000L)*speed*.025f%360f;
            int save=canvas.save();canvas.clipRect(x,y,x+kw,y+kh);
            // Actual key faces measured from the two screenshots, with inset margins.
            float left=inner?.011f:.012f, step=inner?.0985f:.098f, face=inner?.090f:.087f;
            for(int row=0;row<4;row++){
                float t=y+kh*(top+row*pitch);
                for(int col=0;col<10;col++){
                    float l=left+col*step+dx+gapAdjust;
                    float r=left+col*step+face+dx-gapAdjust;
                    drawKey(canvas,x+kw*l,t,x+kw*r,t+kh*height,stroke,radius,phase+col*36f+row*8f);
                }
            }
            // Bottom row measured separately: er/backspace/enter are not equal width.
            float[] lefts=inner?new float[]{.011f,.109f,.208f,.307f,.405f,.652f,.751f,.850f}:
                new float[]{.012f,.111f,.208f,.306f,.403f,.635f,.733f,.868f};
            float[] rights=inner?new float[]{.101f,.200f,.299f,.397f,.644f,.743f,.843f,.988f}:
                new float[]{.099f,.198f,.295f,.392f,.625f,.724f,.858f,.988f};
            float t=y+kh*(top+4*pitch+bottomDy);
            for(int col=0;col<8;col++)
                drawKey(canvas,x+kw*(lefts[col]+dx+bottomDx+gapAdjust),t,
                    x+kw*(rights[col]+dx+bottomDx-gapAdjust),t+kh*height,stroke,radius,
                    phase+lefts[col]*360f+32f);
            canvas.restoreToCount(save);
        }
        // TEST13: English QWERTY has 10 + 9 + 9 + 7 keys. Coordinates
        // estimated separately from the two supplied screenshots; no text is drawn.
        private void drawEnglish(Canvas canvas,int speed,boolean inner){
            float kw=bounds.width(),kh=bounds.height();
            float x=bounds.left-loc[0],y=bounds.top-loc[1];
            String profile=inner?"inner":"outer";
            float density=getResources().getDisplayMetrics().density;
            float stroke=prefs.getInt("key_width",2)*density,radius=5*density;
            float dy=prefs.getInt("en_y_"+profile,0)/1000f;
            float dx=prefs.getInt("en_x_"+profile,0)/1000f;
            float pitch=(inner?.156f:.177f)+prefs.getInt("en_pitch_"+profile,0)/1000f;
            float top=(inner?.220f:.183f)+dy;
            float h=(inner?.131f:.145f)+prefs.getInt("en_h_"+profile,0)/1000f;
            float gap=prefs.getInt("en_gap_"+profile,0)/2000f;
            if(top<.08f || top+3*pitch+h>.96f || h<.06f || pitch<=h)return;
            float phase=speed==0?0:(SystemClock.uptimeMillis()%600000L)*speed*.025f%360f;
            int saved=canvas.save();canvas.clipRect(x,y,x+kw,y+kh);
            float step=inner?.0985f:.098f,face=inner?.090f:.086f;
            for(int row=0;row<2;row++){
                float left=(inner?.0115f:.015f)+row*step/2f;
                for(int col=0;col<(row==0?10:9);col++){
                    float l=left+col*step+dx+gap,r=left+col*step+face+dx-gap;
                    float t=top+row*pitch;
                    drawKey(canvas,x+kw*l,y+kh*t,x+kw*r,y+kh*(t+h),stroke,radius,phase+col*36f+row*8f);
                }
            }
            float[] thirdL=inner?new float[]{.012f,.160f,.258f,.355f,.455f,.553f,.651f,.750f,.863f}:
                new float[]{.015f,.162f,.260f,.358f,.456f,.554f,.652f,.750f,.865f};
            float[] thirdR=inner?new float[]{.137f,.250f,.348f,.446f,.545f,.644f,.742f,.840f,.988f}:
                new float[]{.135f,.248f,.346f,.444f,.542f,.640f,.738f,.836f,.985f};
            float[] bottomL=inner?new float[]{.012f,.160f,.258f,.356f,.652f,.750f,.848f}:
                new float[]{.015f,.163f,.277f,.375f,.637f,.736f,.848f};
            float[] bottomR=inner?new float[]{.151f,.250f,.348f,.644f,.742f,.840f,.988f}:
                new float[]{.149f,.262f,.360f,.625f,.723f,.836f,.985f};
            for(int row=2;row<=3;row++){
                float[] ls=row==2?thirdL:bottomL,rs=row==2?thirdR:bottomR;
                float t=top+row*pitch;
                for(int col=0;col<ls.length;col++)
                    drawKey(canvas,x+kw*(ls[col]+dx+gap),y+kh*t,x+kw*(rs[col]+dx-gap),
                        y+kh*(t+h),stroke,radius,phase+ls[col]*360f+row*8f);
            }
            canvas.restoreToCount(saved);
        }
        // Numeric: four operator cells, 3x3 digits, right column and five bottom keys.
        private void drawNumeric(Canvas canvas,int speed,boolean inner){
            float kw=bounds.width(),kh=bounds.height(),x=bounds.left-loc[0],y=bounds.top-loc[1];
            String profile=inner?"inner":"outer";
            float density=getResources().getDisplayMetrics().density;
            float stroke=prefs.getInt("key_width",2)*density,radius=5*density;
            float dx=prefs.getInt("num_x_"+profile,0)/1000f;
            float top=(inner?.254f:.205f)+prefs.getInt("num_y_"+profile,0)/1000f;
            float pitch=(inner?.180f:.196f)+prefs.getInt("num_pitch_"+profile,0)/1000f;
            float h=(inner?.150f:.172f)+prefs.getInt("num_h_"+profile,0)/1000f;
            float gap=prefs.getInt("num_gap_"+profile,0)/2000f;
            if(top<.08f||top+3*pitch+h>.99f||h<.06f||pitch<=h)return;
            float[] ls=inner?new float[]{.010f,.160f,.389f,.619f,.848f}:new float[]{.012f,.183f,.400f,.617f,.833f};
            float[] rs=inner?new float[]{.152f,.382f,.611f,.842f,.989f}:new float[]{.167f,.383f,.600f,.817f,.988f};
            float phase=speed==0?0:(SystemClock.uptimeMillis()%600000L)*speed*.025f%360f;
            int saved=canvas.save();canvas.clipRect(x,y,x+kw,y+kh);
            for(int row=0;row<4;row++){
                float t=top+row*pitch;
                for(int col=(row==3?0:1);col<5;col++)
                    drawKey(canvas,x+kw*(ls[col]+dx+gap),y+kh*t,x+kw*(rs[col]+dx-gap),
                        y+kh*(t+h),stroke,radius,phase+col*72f+row*8f);
            }
            float opHeight=(2*pitch+h)/4f;
            for(int i=0;i<4;i++)
                drawKey(canvas,x+kw*(ls[0]+dx+gap),y+kh*(top+i*opHeight+.002f),
                    x+kw*(rs[0]+dx-gap),y+kh*(top+(i+1)*opHeight-.002f),
                    stroke,radius,phase+i*8f);
            canvas.restoreToCount(saved);
        }
        FrameView(Context c,SharedPreferences prefs){this(c,prefs,false);}
        FrameView(Context c,SharedPreferences prefs,boolean local){super(c);this.prefs=prefs;localCoordinates=local;p.setStyle(Paint.Style.STROKE);}
        private Rect clip;
        private final java.util.ArrayList<Rect> excluded=new java.util.ArrayList<>();
        boolean isClipped(){return clip!=null;}
        void setBounds(Rect b){setGeometry(b,null,java.util.Collections.emptyList());}
        void setGeometry(Rect b,Rect visible,java.util.List<Rect> cuts){
            if(bounds.equals(b) && java.util.Objects.equals(clip,visible) && excluded.equals(cuts))return;
            bounds.set(b);clip=visible==null?null:new Rect(visible);
            excluded.clear();for(Rect r:cuts)excluded.add(new Rect(r));invalidate();
        }
        @Override protected void onDraw(Canvas c){super.onDraw(c);if(bounds.isEmpty())return; if(localCoordinates){loc[0]=loc[1]=0;}else getLocationOnScreen(loc);float w=prefs.getInt("width",3)*getResources().getDisplayMetrics().density;
            draw.set(bounds.left-loc[0]+w/2+1,bounds.top-loc[1]+w/2+1,bounds.right-loc[0]-w/2-1,bounds.bottom-loc[1]-w/2-1);
            if(draw.isEmpty())return;float x=draw.centerX(),y=draw.centerY();int speed=prefs.getInt("speed",4);float angle=speed==0?0:(SystemClock.uptimeMillis()%600000L)*speed*0.025f%360;
            SweepGradient g=new SweepGradient(x,y,colors,null);rotate.setRotate(angle,x,y);g.setLocalMatrix(rotate);p.setShader(g);p.setStrokeWidth(w);
            int saved=c.save();
            if(clip!=null){
                c.clipRect(clip.left-loc[0],clip.top-loc[1],clip.right-loc[0],clip.bottom-loc[1]);
                for(Rect cut:excluded)c.clipOutRect(cut.left-loc[0],cut.top-loc[1],cut.right-loc[0],cut.bottom-loc[1]);
            }
            c.drawRoundRect(draw,Math.max(w,8),Math.max(w,8),p);
            c.restoreToCount(saved);
            drawKeyPreview(c,prefs.getInt("key_speed",4));
            if(speed>0 || (keyDrawingAllowed && prefs.getInt("key_speed",4)>0))postInvalidateOnAnimation();else postInvalidateDelayed(300);
        }
    }
}

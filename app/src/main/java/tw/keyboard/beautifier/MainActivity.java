package tw.keyboard.beautifier;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import android.graphics.Color;
import android.text.InputType;

public class MainActivity extends Activity {
    static volatile boolean testVisible = false;
    static volatile boolean keyPreviewReady=false;
    static volatile boolean numericPreview=false;
    private Switch numericManual;
    private static final java.util.LinkedHashMap<String,String> layoutSamples=new java.util.LinkedHashMap<>();
    private void stopNumericPreview(){
        numericPreview=false;
        if(numericManual!=null && numericManual.isChecked())numericManual.setChecked(false);
    }
    private boolean previewArmed=false;
    private Switch keyPreviewSwitch;
    private TextView keyPreviewStatus;
    private void updateKeyPreview(){
        String ime=Settings.Secure.getString(getContentResolver(),Settings.Secure.DEFAULT_INPUT_METHOD);
        boolean baidu=ime!=null && ime.startsWith("com.baidu.input/");
        keyPreviewReady=previewArmed && testVisible && hasWindowFocus() && baidu &&
            getCurrentFocus() instanceof EditText && !insetIme.isEmpty();
        if(!keyPreviewReady && numericPreview)stopNumericPreview();
        if(keyPreviewStatus!=null){
            String s=!previewArmed?"個別按鍵：未啟用":
                !baidu?"個別按鍵：請切換百度輸入法":
                !keyPreviewReady?"個別按鍵：請點測試欄彈出標準鍵盤":
                "個別按鍵：中英文比例校準";
            s+="\n"+BorderService.keyLayoutStatus+"\n"+BorderService.keyCrossStatus;
            if(baidu && keyPreviewReady){
                String current=BorderService.currentSubtype(this);
                String zh=prefs.getString("subtype_zh",""),en=prefs.getString("subtype_en","");
                s+="\n系統子類型："+(current.isEmpty()?"未提供":current)
                    +"\n自動校準："+(zh.isEmpty()||en.isEmpty()?"尚未完成":zh.equals(en)?"中英文相同，無法自動辨識":"中英文不同，可測試自動切換");
            }
            if(!s.contentEquals(keyPreviewStatus.getText()))keyPreviewStatus.setText(s);
        }
    }
    // Only geometry from this Activity's own window; never inspect typed text.
    private static final android.graphics.Rect insetIme = new android.graphics.Rect();
    static android.graphics.Rect getInsetIme() { return new android.graphics.Rect(insetIme); }
    private void updateInsetIme() {
        insetIme.setEmpty();
        if (!testVisible || android.os.Build.VERSION.SDK_INT < 30
                || isInMultiWindowMode() || !(getCurrentFocus() instanceof EditText)) return;
        android.view.WindowInsets insets = getWindow().getDecorView().getRootWindowInsets();
        if (insets == null || !insets.isVisible(android.view.WindowInsets.Type.ime())) return;
        int bottom = insets.getInsets(android.view.WindowInsets.Type.ime()).bottom;
        android.graphics.Rect b = getWindowManager().getCurrentWindowMetrics().getBounds();
        // A docked keyboard occupies the bottom of this fullscreen window.
        int nav = insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom;
        if (bottom > nav + dp(32) && bottom < b.height() * 0.90f)
            insetIme.set(b.left, b.bottom - bottom, b.right, b.bottom);
    }
    private static final int GEOMETRY_PICK=1601;
    private TextView geometryResult;
    private TextView liveResult;
    private EditText liveField;
    static volatile boolean liveTest=false;
    static volatile int liveDisplayId=-1;
    static volatile boolean liveFieldReady=false;
    static volatile long liveDeadline=0;
    static volatile int liveGeneration=0;
    private void stopLiveTest(){
        liveFieldReady=false;
        if(liveTest){liveTest=false;liveGeneration++;BorderService.endLiveTest();}
        if(liveField!=null)liveField.setFilters(new android.text.InputFilter[0]);
    }
    private void startLiveTest(){
        stopLiveTest();
        if(android.os.Build.VERSION.SDK_INT<34){
            if(liveResult!=null)liveResult.setText("需要 Android 14 或更新版本");return;
        }
        if(liveField==null || liveField.length()!=0){
            if(liveResult!=null)liveResult.setText("請先清空測試欄；本實驗只允許空白欄位");return;
        }
        liveField.setFilters(new android.text.InputFilter[]{(src,start,end,dest,ds,de)->""});
        liveField.requestFocus();
        liveGeneration++;liveDeadline=android.os.SystemClock.uptimeMillis()+30000L;
        liveTest=true;BorderService.beginLiveTest();
        ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(liveField,InputMethodManager.SHOW_IMPLICIT);
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=GEOMETRY_PICK || result!=RESULT_OK || data==null || data.getData()==null)return;
        if(geometryResult==null)return;
        try{
            geometryResult.setText(GeometryProbe.analyze(getContentResolver(),data.getData()));
        }catch(Exception e){geometryResult.setText("無法分析此圖片，請選擇僅包含空白測試鍵盤按鍵區的裁切圖。");}
    }
    private SharedPreferences prefs;
    private TextView status;
    private TextView crossHistory;
    private TextView recoveryHistory;
    private TextView shadeHistory;
    private TextView diagnostics;
    private TextView attachmentHistory;
    private TextView displayHistory;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            updateInsetIme();
            updateKeyPreview();
            liveDisplayId=android.os.Build.VERSION.SDK_INT>=30 && getDisplay()!=null?getDisplay().getDisplayId():-1;
            liveFieldReady=liveTest && testVisible && hasWindowFocus() && liveField!=null &&
                getCurrentFocus()==liveField && liveField.length()==0 && !isInMultiWindowMode();
            if(liveTest && (android.os.SystemClock.uptimeMillis()>=liveDeadline || !hasWindowFocus() ||
                liveField==null || getCurrentFocus()!=liveField || liveField.length()!=0 || isInMultiWindowMode())){
                stopLiveTest();
            }
            if(liveResult!=null)liveResult.setText(BorderService.liveStatus+"\n"+BorderService.liveDisplayStatus);
            if (status != null) status.setText(BorderService.status);
            if(crossHistory!=null)crossHistory.setText("最近跨 APP 狀態："+BorderService.lastCrossStatus);
            if(recoveryHistory!=null)recoveryHistory.setText(BorderService.recoveryStatus);
            if(shadeHistory!=null)shadeHistory.setText(BorderService.shadeStatus);
            if(diagnostics!=null)diagnostics.setText(BorderService.shadeDiagnostics);
            if(attachmentHistory!=null)attachmentHistory.setText(BorderService.attachStatus);
            if(displayHistory!=null)displayHistory.setText(BorderService.displayStatus);
            if (testVisible) handler.postDelayed(this, 350);
        }
    };
    private int dp(float n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private TextView text(String s, int size) {
        TextView v = new TextView(this); v.setText(s); v.setTextSize(size); v.setTextColor(Color.rgb(28,39,52));
        v.setPadding(0, dp(5), 0, dp(5)); return v;
    }
    private void slider(LinearLayout root, String label, String key, int min, int max, int initial) {
        TextView title = text("", 15); root.addView(title);
        SeekBar bar = new SeekBar(this); bar.setMax(max-min);
        int value = prefs.getInt(key, initial); bar.setProgress(value-min); title.setText(label + "：" + value);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar b, int p, boolean user) { int v = p+min; title.setText(label+"："+v); prefs.edit().putInt(key,v).apply(); }
            public void onStartTrackingTouch(SeekBar b) {} public void onStopTrackingTouch(SeekBar b) {}
        }); root.addView(bar);
    }
    private void layoutSelector(LinearLayout root,String title,String key,String[] labels){
        root.addView(text(title,15));
        RadioGroup group=new RadioGroup(this);
        group.setOrientation(RadioGroup.VERTICAL);
        int current=prefs.getInt(key,0);
        for(int i=0;i<labels.length;i++){
            RadioButton radio=new RadioButton(this);
            radio.setId(android.view.View.generateViewId());radio.setText(labels[i]);group.addView(radio);
            if(i==current)group.check(radio.getId());
        }
        group.setOnCheckedChangeListener((g,id)->{
            android.view.View v=g.findViewById(id);
            int index=g.indexOfChild(v);
            if(index>=0){prefs.edit().putInt(key,index).apply();BorderService.refreshNow();}
        });
        root.addView(group);
    }
    // Explicit visual template selection only. Never switches the real IME.
    private void addQuickLayout(LinearLayout root){
        root.addView(text("TEST19｜內外螢幕共用快速布局",18));
        root.addView(text("先選擇與實際百度鍵盤相同的布局；摺疊及展開自動採用各自的校準值。切換符號、手寫、語音或其他布局前請點暫停格子。這不是自動語言辨識。",13));
        TextView selected=text("",14);
        String[] names={"原有設定","暫停格子","中文注音","英文 QWERTY","數字"};
        Runnable show=()->{
            int mode=prefs.getInt("quick_layout19",0);
            selected.setText("目前快速布局："+names[Math.max(0,Math.min(4,mode))]);
        };
        root.addView(selected);
        for(int i=0;i<names.length;i++){
            final int mode=i;
            Button button=new Button(this);
            button.setText(names[i]);
            button.setFocusable(false);
            button.setOnClickListener(v->{
                stopLiveTest();
                stopNumericPreview();
                prefs.edit().putInt("quick_layout19",mode).apply();
                show.run();updateInsetIme();updateKeyPreview();BorderService.refreshNow();
            });
            root.addView(button);
        }
        show.run();
        root.addView(text("快速布局會記住選擇，適用本頁及原本允許的三款 APP（須啟用跨 APP 個別按鍵）。數字只在尺寸符合且允許數字預覽時繪製；尺寸不符一律只顯示整體外框。請勿在登入、付款、驗證等畫面使用。",13));
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("visual", MODE_PRIVATE);
        ScrollView scroll = new ScrollView(this); scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setPadding(dp(18),dp(12),dp(18),dp(18));
        root.setFocusableInTouchMode(true); scroll.addView(root); setContentView(scroll);
        root.addView(text("通用鍵盤美化助手 V1.0", 23));
        root.addView(text("TEST19｜手動快速布局與內外螢幕校準。請勿輸入密碼、驗證碼或個人資料。", 14));
        Button enable = new Button(this); enable.setText("開啟無障礙設定"); enable.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))); root.addView(enable);
        Switch sw = new Switch(this); sw.setText("啟用七彩外框"); sw.setChecked(prefs.getBoolean("enabled", false));
        sw.setOnCheckedChangeListener((b,on)->{prefs.edit().putBoolean("enabled",on).apply(); BorderService.refreshNow();}); root.addView(sw);
        Switch global = new Switch(this);
        global.setText("跨 APP 美化（ChatGPT／LINE／Google 訊息）");
        global.setChecked(prefs.getBoolean("global", false));
        global.setOnCheckedChangeListener((b,on)->{
            if(!on){prefs.edit().putBoolean("global",false).apply(); BorderService.refreshNow();return;}
            new android.app.AlertDialog.Builder(this)
                .setTitle("啟用跨 APP 外框測試？")
                .setMessage("只在指定的三款 APP 中測試外框。僅辨識前景 APP 套件、視窗編號與鍵盤位置，不讀取文字、不截圖、不接收觸控、不連網。避免在登入、付款或驗證畫面使用，測試完可關閉開關。")
                .setPositiveButton("啟用",(d,w)->{prefs.edit().putBoolean("global",true).apply();BorderService.refreshNow();})
                .setNegativeButton("取消",(d,w)->global.setChecked(false))
                .setOnCancelListener(d->global.setChecked(false)).show();
        });root.addView(global);
        Switch shade=new Switch(this);
        shade.setText("通知欄與鍵盤外框同時顯示（實驗）");
        shade.setChecked(prefs.getBoolean("shade_partial",false));
        shade.setOnCheckedChangeListener((b,on)->{
            prefs.edit().putBoolean("shade_partial",on).apply();BorderService.refreshNow();
        });root.addView(shade);
        root.addView(text("僅顯示未被通知欄遮住、且系統確認仍可見的鍵盤外框。完全遮住或無法確認時隱藏。關閉通知欄與附加實驗開關即沿用 TEST05 外框行為。",13));
        Switch attachment=new Switch(this);
        attachment.setText("Android 14+ 鍵盤視窗附加圖層（實驗）");
        attachment.setChecked(prefs.getBoolean("attach_ime",false));
        attachment.setOnCheckedChangeListener((b,on)->{
            prefs.edit().putBoolean("attach_ime",on).apply();BorderService.refreshNow();
        });root.addView(attachment);
        root.addView(text("只有系統提供有效 IME 視窗 ID 時嘗試附加；百度缺少 ID 時沿用原高度備援。無法確認前景或遮蔽區域時仍隱藏。關閉即可回到 TEST08。",13));
        attachmentHistory=text(BorderService.attachStatus,13);root.addView(attachmentHistory);
        Switch displayAttach=new Switch(this);
        displayAttach.setText("Android 14+ 顯示器附加圖層（實驗）");
        displayAttach.setChecked(prefs.getBoolean("attach_display",false));
        displayAttach.setOnCheckedChangeListener((b,on)->{
            prefs.edit().putBoolean("attach_display",on).apply();BorderService.refreshNow();
        });root.addView(displayAttach);
        root.addView(text("不需要 IME 視窗 ID，優先於視窗附加；仍須確認前景與可見範圍。系統面板回報全螢幕遮蔽時仍隱藏。關閉即回 TEST09。",13));
        displayHistory=text(BorderService.displayStatus,13);root.addView(displayHistory);
        status = text(BorderService.status, 14); root.addView(status);
        crossHistory=text("最近跨 APP 狀態："+BorderService.lastCrossStatus,13);root.addView(crossHistory);
        recoveryHistory=text(BorderService.recoveryStatus,13);root.addView(recoveryHistory);
        shadeHistory=text(BorderService.shadeStatus,13);root.addView(shadeHistory);
        Button pick = new Button(this); pick.setText("切換輸入法（百度／三星／Gboard）"); pick.setOnClickListener(v -> ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).showInputMethodPicker()); root.addView(pick);
        slider(root,"外框寬度（dp）","width",1,12,3);
        slider(root,"流動速度","speed",0,10,4);
        addQuickLayout(root);
        root.addView(text("TEST15｜中英文及數字個別按鍵美化",18));
        keyPreviewSwitch=new Switch(this);
        keyPreviewSwitch.setText("百度中英文個別按鍵七彩邊框（記住設定）");
        previewArmed=prefs.getBoolean("keys_preview",false);
        keyPreviewSwitch.setChecked(previewArmed);
        keyPreviewSwitch.setOnCheckedChangeListener((b,on)->{
            previewArmed=on;prefs.edit().putBoolean("keys_preview",on).apply();
            updateInsetIme();updateKeyPreview();BorderService.refreshNow();
        });root.addView(keyPreviewSwitch);
        Switch crossKeys=new Switch(this);
        crossKeys.setText("跨 APP 個別按鍵七彩邊框（中英文實驗）");
        crossKeys.setChecked(prefs.getBoolean("keys_cross",false));
        crossKeys.setOnCheckedChangeListener((b,on)->{
            if(!on){prefs.edit().putBoolean("keys_cross",false).apply();BorderService.refreshNow();return;}
            new android.app.AlertDialog.Builder(this).setTitle("啟用中英文跨 APP 測試？")
                .setMessage("僅 ChatGPT、LINE、Google 訊息，須同時開啟跨 APP 美化及個別按鍵開關。內螢幕可按高度估算，外螢幕可手動或在兩個不同子類型校準後試用自動。數字與符號共用高度，只有 TEST19 明確手動選擇數字才可跨 APP 套用數字框。不能自動辨識手寫、語音或其他同高度布局；切換前請暫停個別按鍵。僅繪透明邊線，不讀取文字、不攔截觸控。避免登入、付款、密碼及驗證畫面。")
                .setPositiveButton("啟用",(d,w)->{prefs.edit().putBoolean("keys_cross",true).apply();BorderService.refreshNow();})
                .setNegativeButton("取消",(d,w)->crossKeys.setChecked(false))
                .setOnCancelListener(d->crossKeys.setChecked(false)).show();
        });root.addView(crossKeys);
        root.addView(text("內螢幕中英文依高度估算；外螢幕可手動選擇，或校準兩個不同的 Android 子類型後試用自動模式。若百度不回報不同子類型，不能自動辨識。數字與符號共用高度，停止自動套用數字框；本頁可手動預覽數字。手寫、語音及其他布局請暫停。",13));
        layoutSelector(root,"內螢幕按鍵布局","key_mode_inner",new String[]{"依高度自動（實驗）","固定中文注音","固定英文 QWERTY","暫停個別按鍵"});
        layoutSelector(root,"外螢幕按鍵布局","key_mode_outer",new String[]{"暫停個別按鍵","中文注音 48 格","英文 QWERTY 35 格","依已校準子類型自動（實驗）"});
        Switch numeric=new Switch(this);
        numeric.setText("允許數字鍵盤手動預覽（含 TEST19 快速布局）");
        numeric.setChecked(prefs.getBoolean("keys_numeric",true));
        numeric.setOnCheckedChangeListener((b,on)->{
            prefs.edit().putBoolean("keys_numeric",on).apply();if(!on)stopNumericPreview();BorderService.refreshNow();
        });root.addView(numeric);
        keyPreviewStatus=text("個別按鍵：未啟用",13);root.addView(keyPreviewStatus);
        slider(root,"個別按鍵邊框寬度（dp）","key_width",1,4,2);
        slider(root,"個別按鍵流動速度","key_speed",0,10,4);
        root.addView(text("內螢幕位置微調（每格為鍵盤尺寸千分之一）",15));
        slider(root,"內螢幕上下位移","key_y_inner",-45,45,0);
        slider(root,"內螢幕列距","key_pitch_inner",-15,15,0);
        slider(root,"內螢幕按鍵高度","key_h_inner",-20,20,0);
        slider(root,"內螢幕按鍵左右間隙","key_gap_inner",-6,15,0);
        slider(root,"內螢幕整體左右位移","key_x_inner",-15,15,0);
        slider(root,"內螢幕底列左右位移","key_bottom_x_inner",-15,15,0);
        slider(root,"內螢幕底列上下位移","key_bottom_y_inner",-25,25,0);
        root.addView(text("內螢幕英文獨立微調",15));
        slider(root,"英文上下位移","en_y_inner",-45,45,0);
        slider(root,"英文列距","en_pitch_inner",-15,15,0);
        slider(root,"英文按鍵高度","en_h_inner",-20,20,0);
        slider(root,"英文左右位移","en_x_inner",-15,15,0);
        slider(root,"英文按鍵左右間隙","en_gap_inner",-6,15,0);
        root.addView(text("內螢幕數字鍵盤微調",15));
        slider(root,"數字上下位移","num_y_inner",-40,40,0);
        slider(root,"數字列距","num_pitch_inner",-15,15,0);
        slider(root,"數字按鍵高度","num_h_inner",-20,20,0);
        slider(root,"數字左右位移","num_x_inner",-15,15,0);
        slider(root,"數字按鍵左右間隙","num_gap_inner",-6,15,0);
        root.addView(text("外螢幕位置微調（每格為鍵盤尺寸千分之一）",15));
        slider(root,"外螢幕上下位移","key_y_outer",-45,45,0);
        slider(root,"外螢幕列距","key_pitch_outer",-15,15,0);
        slider(root,"外螢幕按鍵高度","key_h_outer",-20,20,0);
        slider(root,"外螢幕按鍵左右間隙","key_gap_outer",-6,15,0);
        slider(root,"外螢幕整體左右位移","key_x_outer",-15,15,0);
        slider(root,"外螢幕底列左右位移","key_bottom_x_outer",-15,15,0);
        slider(root,"外螢幕底列上下位移","key_bottom_y_outer",-25,25,0);
        root.addView(text("外螢幕英文獨立微調",15));
        slider(root,"英文上下位移","en_y_outer",-45,45,0);
        slider(root,"英文列距","en_pitch_outer",-15,15,0);
        slider(root,"英文按鍵高度","en_h_outer",-20,20,0);
        slider(root,"英文左右位移","en_x_outer",-15,15,0);
        slider(root,"英文按鍵左右間隙","en_gap_outer",-6,15,0);
        root.addView(text("外螢幕數字鍵盤微調",15));
        slider(root,"數字上下位移","num_y_outer",-40,40,0);
        slider(root,"數字列距","num_pitch_outer",-15,15,0);
        slider(root,"數字按鍵高度","num_h_outer",-20,20,0);
        slider(root,"數字左右位移","num_x_outer",-15,15,0);
        slider(root,"數字按鍵左右間隙","num_gap_outer",-6,15,0);
        Button resetKeys=new Button(this);resetKeys.setText("還原按鍵校準預設值");
        resetKeys.setOnClickListener(v->{
            SharedPreferences.Editor e=prefs.edit();
            for(String profile:new String[]{"inner","outer"})
                for(String key:new String[]{"key_y_","key_pitch_","key_h_","key_gap_","key_x_","key_bottom_x_","key_bottom_y_","en_y_","en_pitch_","en_h_","en_x_","en_gap_","num_y_","num_pitch_","num_h_","num_x_","num_gap_"})e.remove(key+profile);
            e.remove("key_width").remove("key_speed").apply();
            keyPreviewReady=false;recreate();
        });root.addView(resetKeys);
        EditText field = new EditText(this); field.setHint("點此測試：你好 ABC 123"); field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); field.setMinLines(2); field.setSaveEnabled(false); field.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO); root.addView(field);liveField=field;
        root.addView(text("TEST18｜多顯示器即時幾何辨識（僅本頁，30 秒）",18));
        root.addView(text("只測試百度白色預設皮膚的空白鍵盤。啟動後禁止在測試欄輸入文字；只切換中英文。僅擷取系統明確提供的單一 IME 視窗，不擷取整個顯示器、不保存圖像、不連網。只採用本頁所在顯示器的單一 IME；沒有可驗證的 IME 視窗就停止個別格子。請先啟用個別按鍵開關。測試停止後保留最後診斷。離開本頁或失去焦點即停止。",14));
        Button liveStart=new Button(this);liveStart.setText("開始 30 秒即時辨識");
        liveStart.setOnClickListener(v->new android.app.AlertDialog.Builder(this)
            .setTitle("允許本頁短暫鍵盤視窗擷取？")
            .setMessage("僅在空白測試欄、百度鍵盤及本助手前景時，使用無障礙的指定視窗截圖能力。請勿輸入任何資料，只切換注音與英文。無法取得指定視窗時不會改用全螢幕擷取。")
            .setPositiveButton("開始",(d,w)->startLiveTest()).setNegativeButton("取消",null).show());
        root.addView(liveStart);
        Button liveStop=new Button(this);liveStop.setFocusable(false);liveStop.setText("停止即時辨識");
        liveStop.setOnClickListener(v->stopLiveTest());root.addView(liveStop);
        liveResult=text(BorderService.liveStatus,14);root.addView(liveResult);
        root.addView(text("TEST15 布局診斷（只在本頁手動採樣；不讀文字或按鍵，不截圖）",16));
        numericManual=new Switch(this);
        numericManual.setText("目前是數字鍵盤：手動預覽（切換符號前關閉）");
        numericManual.setFocusable(false);
        numericManual.setChecked(false);
        numericManual.setOnCheckedChangeListener((b,on)->{
            numericPreview=on && keyPreviewReady && prefs.getBoolean("keys_numeric",true);
            if(on && !numericPreview)numericManual.setChecked(false);
            BorderService.refreshNow();
        });root.addView(numericManual);
        final String[] labels={"中文注音","英文 QWERTY","數字","一般標點","中文符號","英文符號","表情","網路符號","手寫","語音"};
        Spinner sampleMode=new Spinner(this);sampleMode.setFocusable(false);
        ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,labels);
        sampleMode.setAdapter(adapter);root.addView(sampleMode);
        TextView sampleResult=text("尚未採樣",13);
        Runnable showSamples=()->{
            StringBuilder report=new StringBuilder();
            for(java.util.Map.Entry<String,String> entry:layoutSamples.entrySet())
                report.append(entry.getKey()).append("：").append(entry.getValue()).append("\n");
            sampleResult.setText(report.length()==0?"尚未採樣":report.toString());
        };
        Button sample=new Button(this);sample.setFocusable(false);sample.setText("記錄目前布局結構");
        sample.setOnClickListener(v->{
            updateInsetIme();updateKeyPreview();
            if(!keyPreviewReady || getCurrentFocus()!=field){
                Toast.makeText(this,"請點測試欄，保持百度鍵盤開啟",Toast.LENGTH_SHORT).show();return;
            }
            android.graphics.Rect bounds=getWindowManager().getCurrentWindowMetrics().getBounds();
            String screen=bounds.width()/(float)bounds.height()>.72f?"內螢幕":"外螢幕";
            String label=labels[sampleMode.getSelectedItemPosition()];
            stopNumericPreview();
            layoutSamples.put(screen+" "+label,BorderService.sampleLayout());
            showSamples.run();BorderService.refreshNow();
        });root.addView(sample);
        Button clearSamples=new Button(this);clearSamples.setFocusable(false);clearSamples.setText("清除布局診斷");
        clearSamples.setOnClickListener(v->{layoutSamples.clear();showSamples.run();});root.addView(clearSamples);
        root.addView(sampleResult);showSamples.run();
        root.addView(text("TEST16｜離線按鍵幾何辨識（手動選圖）",18));
        root.addView(text("只使用本助手空白測試欄的鍵盤截圖，先在相簿裁切到按鍵區：第一排按鍵頂端至最底排按鍵底端，保留完整左右寬度，不含工具列、候選文字、導覽列、個資或其他畫面。請先關閉個別按鍵彩框，僅使用白色預設百度皮膚。只驗證注音及英文形狀，不會自動切換或修改跨 APP 外框。",14));
        Button geometryPick=new Button(this);geometryPick.setText("選擇已裁切的測試鍵盤圖片");
        geometryPick.setOnClickListener(v->{
            new android.app.AlertDialog.Builder(this).setTitle("僅分析空白測試鍵盤裁切圖")
                .setMessage("請確認圖片只包含本助手的空白測試鍵盤按鍵區，不含輸入內容、候選詞、密碼、通知或其他 APP。圖片由你手動選擇；本機一次分析，不保存圖片、不讀文字、不連網。")
                .setNegativeButton("取消",null)
                .setPositiveButton("選擇圖片",(d,w)->{
                    Intent geometryImageIntent=new Intent(Intent.ACTION_GET_CONTENT);
                    geometryImageIntent.setType("image/*");geometryImageIntent.addCategory(Intent.CATEGORY_OPENABLE);
                    try{startActivityForResult(geometryImageIntent,GEOMETRY_PICK);}
                    catch(android.content.ActivityNotFoundException e){geometryResult.setText("找不到圖片選擇工具");}
                }).show();
        });root.addView(geometryPick);
        geometryResult=text("尚未分析圖片",15);root.addView(geometryResult);
        Button geometryClear=new Button(this);geometryClear.setText("清除幾何辨識結果");
        geometryClear.setOnClickListener(v->geometryResult.setText("尚未分析圖片"));root.addView(geometryClear);
        root.addView(text("外螢幕自動切換校準：在上方測試欄彈出百度注音後按記錄中文，再切換英文按記錄英文。只有兩個不同且非空的系統子類型才會啟用自動辨識。",13));
        for(String lang:new String[]{"zh","en"}){
            Button capture=new Button(this);capture.setFocusable(false);
            capture.setText(lang.equals("zh")?"記錄目前中文注音子類型":"記錄目前英文 QWERTY 子類型");
            capture.setOnClickListener(v->{
                updateInsetIme();updateKeyPreview();
                android.graphics.Rect screen=getWindowManager().getCurrentWindowMetrics().getBounds();
                float aspect=screen.width()/(float)screen.height();
                String selected=Settings.Secure.getString(getContentResolver(),Settings.Secure.DEFAULT_INPUT_METHOD);
                if(!testVisible || !hasWindowFocus() || selected==null || !selected.startsWith("com.baidu.input/") ||
                    getCurrentFocus()!=field || insetIme.isEmpty() || aspect<=.37f || aspect>=.49f){
                    Toast.makeText(this,"請在外螢幕保持百度測試鍵盤開啟",Toast.LENGTH_SHORT).show();return;
                }
                String sub=BorderService.currentSubtype(this);
                if(sub.isEmpty()){
                    prefs.edit().remove("subtype_"+lang).apply();
                    Toast.makeText(this,"百度未提供系統子類型，無法自動切換",Toast.LENGTH_LONG).show();
                }else{
                    prefs.edit().putString("subtype_"+lang,sub).apply();
                    String zh=prefs.getString("subtype_zh",""),en=prefs.getString("subtype_en","");
                    Toast.makeText(this,zh.isEmpty()||en.isEmpty()?"已記錄，請校準另一個布局":
                        zh.equals(en)?"中英文回報相同，無法自動辨識":"回報不同，可選擇子類型自動模式",Toast.LENGTH_LONG).show();
                }
                updateKeyPreview();BorderService.refreshNow();
            });root.addView(capture);
        }
        Button clearSubtype=new Button(this);clearSubtype.setText("清除中英文子類型校準");
        clearSubtype.setOnClickListener(v->{prefs.edit().remove("subtype_zh").remove("subtype_en").apply();updateKeyPreview();BorderService.refreshNow();});
        root.addView(clearSubtype);
        Button hide = new Button(this); hide.setText("收起鍵盤"); hide.setOnClickListener(v -> {((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(field.getWindowToken(),0); field.clearFocus();}); root.addView(hide);
        root.addView(text("跨 APP 模式關閉時沿用 TEST02。跨 APP 模式開啟時僅支援上列三款，鎖屏及未確認的 APP 不繪製。無網路、錄音或廣泛檔案存取權限；TEST18 新增指定視窗截圖能力，僅在本頁明確啟動時短暫使用，不記錄輸入內容。TEST16 手動選圖仍保留。", 13));
        root.addView(text("通知欄診斷（分區保留；僅記憶體）",16));
        Button clearDiag=new Button(this);clearDiag.setText("清除診斷紀錄");
        clearDiag.setOnClickListener(v->{BorderService.clearShadeDiagnostics();if(diagnostics!=null)diagnostics.setText(BorderService.shadeDiagnostics);});root.addView(clearDiag);
        diagnostics=text(BorderService.shadeDiagnostics,13);root.addView(diagnostics);
        root.requestFocus();
    }
    @Override protected void onResume() { super.onResume(); testVisible=true; handler.removeCallbacks(tick); handler.post(tick); BorderService.refreshNow(); }
    @Override public void onWindowFocusChanged(boolean hasFocus){
        super.onWindowFocusChanged(hasFocus);
        if(!hasFocus){keyPreviewReady=false;stopNumericPreview();stopLiveTest();}
        else {updateInsetIme();updateKeyPreview();}
        BorderService.refreshNow();
    }
    @Override protected void onPause() {
        testVisible=false;keyPreviewReady=false;stopNumericPreview();stopLiveTest();
        insetIme.setEmpty();handler.removeCallbacks(tick);BorderService.refreshNow();super.onPause();
    }
}

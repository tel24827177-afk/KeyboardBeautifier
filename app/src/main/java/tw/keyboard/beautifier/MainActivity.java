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
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("visual", MODE_PRIVATE);
        ScrollView scroll = new ScrollView(this); scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setPadding(dp(18),dp(12),dp(18),dp(18));
        root.setFocusableInTouchMode(true); scroll.addView(root); setContentView(scroll);
        root.addView(text("通用鍵盤美化助手 V1.0", 23));
        root.addView(text("TEST10｜顯示器附加圖層實驗。預設只在本頁顯示；請勿輸入密碼、驗證碼或個人資料。", 14));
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
        EditText field = new EditText(this); field.setHint("點此測試：你好 ABC 123"); field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); field.setMinLines(2); field.setSaveEnabled(false); field.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO); root.addView(field);
        Button hide = new Button(this); hide.setText("收起鍵盤"); hide.setOnClickListener(v -> {((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(field.getWindowToken(),0); field.clearFocus();}); root.addView(hide);
        root.addView(text("跨 APP 模式關閉時沿用 TEST02。跨 APP 模式開啟時僅支援上列三款，鎖屏及未確認的 APP 不繪製。無網路、錄音、截圖或檔案存取權限；不記錄輸入內容。", 13));
        root.addView(text("通知欄診斷（分區保留；僅記憶體）",16));
        Button clearDiag=new Button(this);clearDiag.setText("清除診斷紀錄");
        clearDiag.setOnClickListener(v->{BorderService.clearShadeDiagnostics();if(diagnostics!=null)diagnostics.setText(BorderService.shadeDiagnostics);});root.addView(clearDiag);
        diagnostics=text(BorderService.shadeDiagnostics,13);root.addView(diagnostics);
        root.requestFocus();
    }
    @Override protected void onResume() { super.onResume(); testVisible=true; handler.removeCallbacks(tick); handler.post(tick); BorderService.refreshNow(); }
    @Override protected void onPause() { testVisible=false; insetIme.setEmpty(); handler.removeCallbacks(tick); BorderService.refreshNow(); super.onPause(); }
}

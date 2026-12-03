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
    private SharedPreferences prefs;
    private TextView status;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (status != null) status.setText(BorderService.status);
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
        root.addView(text("TEST01｜只在這個測試頁顯示外框。請勿輸入密碼、驗證碼或個人資料。", 14));
        Button enable = new Button(this); enable.setText("開啟無障礙設定"); enable.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))); root.addView(enable);
        Switch sw = new Switch(this); sw.setText("啟用七彩外框"); sw.setChecked(prefs.getBoolean("enabled", false));
        sw.setOnCheckedChangeListener((b,on)->{prefs.edit().putBoolean("enabled",on).apply(); BorderService.refreshNow();}); root.addView(sw);
        status = text(BorderService.status, 14); root.addView(status);
        Button pick = new Button(this); pick.setText("切換輸入法（百度／三星／Gboard）"); pick.setOnClickListener(v -> ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).showInputMethodPicker()); root.addView(pick);
        slider(root,"外框寬度（dp）","width",1,12,3);
        slider(root,"流動速度","speed",0,10,4);
        EditText field = new EditText(this); field.setHint("點此測試：你好 ABC 123"); field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); field.setMinLines(2); field.setSaveEnabled(false); field.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO); root.addView(field);
        Button hide = new Button(this); hide.setText("收起鍵盤"); hide.setOnClickListener(v -> {((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(field.getWindowToken(),0); field.clearFocus();}); root.addView(hide);
        root.addView(text("離開本頁自動停止繪製。無網路、錄音、截圖或檔案存取權限；不記錄輸入內容。", 13));
        root.requestFocus();
    }
    @Override protected void onResume() { super.onResume(); testVisible=true; handler.removeCallbacks(tick); handler.post(tick); BorderService.refreshNow(); }
    @Override protected void onPause() { testVisible=false; handler.removeCallbacks(tick); BorderService.refreshNow(); super.onPause(); }
}

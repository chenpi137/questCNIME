package com.questcn.ime;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

/**
 * 功能设置：键盘滑动输入与剪切板。
 *
 * 滑动输入与剪切板的开关、阈值、储存数量都会持久化并作用到 IME。
 */
public class FeatureSettingsActivity extends Activity {
    private static final String PREFS = "questcn_ime";
    private static final String KEY_SLIDE_ENABLED = "slide_input_enabled";
    private static final String KEY_SLIDE_HOLD_MS = "slide_input_hold_ms";
    private static final int DEFAULT_HOLD_MS = 1200;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Ui.applyWindow(this);

        final SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        boolean slideEnabled = prefs.getBoolean(KEY_SLIDE_ENABLED, false);
        int holdMs = prefs.getInt(KEY_SLIDE_HOLD_MS, DEFAULT_HOLD_MS);

        Ui.Page page = Ui.page(this, true);
        page.body.addView(Ui.title(this, getString(R.string.settings_features), false),
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));

        page.body.addView(caption(getString(R.string.feature_caption_keyboard), 0),
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));

        final Ui.ToggleSwitch slideSwitch = Ui.toggleSwitch(this);
        slideSwitch.setCheckedImmediate(slideEnabled);
        slideSwitch.setOnCheckedChangeListener(new Ui.ToggleSwitch.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(boolean checked) {
                prefs.edit().putBoolean(KEY_SLIDE_ENABLED, checked).apply();
            }
        });
        View slidingRow = Ui.settingsRow(this, 0,
                getString(R.string.feature_sliding_title),
                getString(R.string.feature_sliding_subtitle),
                true, false, slideSwitch, null).view;
        final Ui.SensitivityView sensitivity = Ui.sensitivityValue(this,
                String.format(Locale.US, "%.1f", holdMs / 1000f));
        sensitivity.setOnValueChangeListener(new Ui.SensitivityView.OnValueChangeListener() {
            @Override
            public void onValueChanged(float value) {
                prefs.edit().putInt(KEY_SLIDE_HOLD_MS, Math.round(value * 1000f)).apply();
            }
        });
        View sensitivityRow = Ui.settingsRow(this, 0,
                getString(R.string.feature_sensitivity_title),
                getString(R.string.feature_sensitivity_subtitle),
                false, true, sensitivity, null).view;
        sensitivityRow.setOnTouchListener(new View.OnTouchListener() {
            private float startX;
            private float startValue;

            @Override
            public boolean onTouch(View view, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = event.getX();
                        startValue = sensitivity.getValue();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        sensitivity.drag(startValue, event.getX() - startX);
                        return true;
                    default:
                        return true;
                }
            }
        });
        page.body.addView(Ui.rowGroup(this, new View[]{slidingRow, sensitivityRow}),
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));

        page.body.addView(caption(getString(R.string.feature_caption_clipboard), 16),
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));

        final Ui.ToggleSwitch clipboardSwitch = Ui.toggleSwitch(this);
        clipboardSwitch.setCheckedImmediate(ClipboardPrefs.isEnabled(this));
        clipboardSwitch.setOnCheckedChangeListener(new Ui.ToggleSwitch.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(boolean checked) {
                ClipboardPrefs.get(FeatureSettingsActivity.this).edit()
                        .putBoolean(ClipboardPrefs.KEY_ENABLED, checked).apply();
                ClipboardRepository.get(FeatureSettingsActivity.this).onEnabledChanged();
            }
        });
        View clipboardRow = Ui.settingsRow(this, 0,
                getString(R.string.feature_clipboard_title),
                getString(R.string.feature_clipboard_subtitle),
                true, false, clipboardSwitch, null).view;
        final Ui.ValueBox countBox = Ui.valueBox(this,
                String.valueOf(ClipboardPrefs.storeCount(this)));
        countBox.field.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean hasFocus) {
                if (!hasFocus) {
                    applyCountSetting(countBox);
                }
            }
        });
        countBox.field.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    applyCountSetting(countBox);
                    v.clearFocus();
                    return true;
                }
                return false;
            }
        });
        View countRow = Ui.settingsRow(this, 0,
                getString(R.string.feature_clipboard_count_title),
                getString(R.string.feature_clipboard_count_subtitle),
                false, true, countBox, null).view;
        countRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                countBox.field.requestFocus();
                InputMethodManager imm = (InputMethodManager)
                        getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.showSoftInput(countBox.field, InputMethodManager.SHOW_IMPLICIT);
                }
            }
        });
        page.body.addView(Ui.rowGroup(this, new View[]{clipboardRow, countRow}),
                new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));

        Ui.PillButton back = Ui.backButton(this, getString(R.string.action_back));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        Ui.addFooterButton(page.footer, back);

        setContentView(page.root);
    }

    /** 储存数量在失焦/完成时落盘，并按新上限立即裁剪。 */
    private void applyCountSetting(Ui.ValueBox box) {
        String raw = box.field.getText().toString();
        int value;
        try {
            value = Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            value = ClipboardPrefs.DEFAULT_STORE_COUNT;
        }
        value = Math.max(1, Math.min(5000, value));
        String normalized = String.valueOf(value);
        if (!normalized.equals(raw)) {
            box.field.setText(normalized);
            box.field.setSelection(normalized.length());
        }
        ClipboardPrefs.get(this).edit()
                .putInt(ClipboardPrefs.KEY_STORE_COUNT, value).apply();
        ClipboardRepository.get(this).trimNow();
    }

    /** 分组说明文字：10sp 暗灰，和高级设置页的小标题一致。 */
    private TextView caption(CharSequence value, int topDp) {
        TextView view = Ui.text(this, value, 10, Ui.TEXT_DIM,
                android.graphics.Typeface.create("sans-serif",
                        android.graphics.Typeface.NORMAL));
        view.setPadding(0, Ui.dp(this, topDp), 0, Ui.dp(this, 8));
        return view;
    }
}

package com.github.tvbox.osc.ui.dialog;

import android.content.Context;
import android.content.DialogInterface;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.github.tvbox.osc.R;
import com.github.tvbox.osc.util.FastClickCheckUtil;
import com.github.tvbox.osc.util.VideoColorHelper;

import org.jetbrains.annotations.NotNull;

import java.util.Locale;

/**
 * 自定义画面增强：亮度、对比度、饱和度、色温。
 * 用 +/- 步进，适配电视遥控；步进即时写入 Hawk 便于预览；
 * 点「确定」才视为选中自定义模式，返回键取消则不改模式。
 */
public class VideoColorDialog extends BaseDialog {
    /** 亮度每步 0.5%（内部 0.005）。 */
    private static final float BRIGHTNESS_STEP = 0.005f;
    /** 色温每步 0.02。 */
    private static final float OFFSET_STEP = 0.02f;
    /** 对比度/饱和度每步 0.02。 */
    private static final float SCALE_STEP = 0.02f;

    /** 参数变化时回调（预览）。 */
    public interface OnChangedListener {
        void onChanged();
    }

    /** 点确定后回调，调用方应 setMode(CUSTOM)。 */
    public interface OnConfirmListener {
        void onConfirm();
    }

    /** 未点确定关闭时回调，调用方应保持原模式。 */
    public interface OnCancelListener {
        void onCancel();
    }

    private TextView brightnessValue;
    private TextView contrastValue;
    private TextView saturationValue;
    private TextView temperatureValue;
    private OnChangedListener onChangedListener;
    private OnConfirmListener onConfirmListener;
    private OnCancelListener onCancelListener;
    /** 是否已点确定；用于区分返回取消。 */
    private boolean confirmed;

    public VideoColorDialog(@NonNull @NotNull Context context) {
        super(context);
        setContentView(R.layout.dialog_video_color);
        brightnessValue = findViewById(R.id.brightnessValue);
        contrastValue = findViewById(R.id.contrastValue);
        saturationValue = findViewById(R.id.saturationValue);
        temperatureValue = findViewById(R.id.temperatureValue);
        bindSteppers();
        findViewById(R.id.btnReset).setOnClickListener(v -> {
            FastClickCheckUtil.check(v);
            VideoColorHelper.resetCustom();
            refreshValues();
            notifyChanged();
        });
        findViewById(R.id.btnDone).setOnClickListener(v -> {
            FastClickCheckUtil.check(v);
            confirmed = true;
            if (onConfirmListener != null) {
                onConfirmListener.onConfirm();
            }
            dismiss();
        });
        setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface dialog) {
                if (!confirmed && onCancelListener != null) {
                    onCancelListener.onCancel();
                }
            }
        });
        refreshValues();
        findViewById(R.id.brightnessAdd).post(() -> findViewById(R.id.brightnessAdd).requestFocus());
    }

    /**
     * @param listener 参数变化或重置后的回调，可为 null
     */
    public void setOnChangedListener(@Nullable OnChangedListener listener) {
        this.onChangedListener = listener;
    }

    /**
     * @param listener 点确定后的回调，可为 null
     */
    public void setOnConfirmListener(@Nullable OnConfirmListener listener) {
        this.onConfirmListener = listener;
    }

    /**
     * @param listener 未确定关闭时的回调，可为 null
     */
    public void setOnCancelSelectListener(@Nullable OnCancelListener listener) {
        this.onCancelListener = listener;
    }

    private void bindSteppers() {
        findViewById(R.id.brightnessSub).setOnClickListener(v ->
                adjustBrightness(-BRIGHTNESS_STEP));
        findViewById(R.id.brightnessAdd).setOnClickListener(v ->
                adjustBrightness(BRIGHTNESS_STEP));
        findViewById(R.id.contrastSub).setOnClickListener(v ->
                adjustContrast(-SCALE_STEP));
        findViewById(R.id.contrastAdd).setOnClickListener(v ->
                adjustContrast(SCALE_STEP));
        findViewById(R.id.saturationSub).setOnClickListener(v ->
                adjustSaturation(-SCALE_STEP));
        findViewById(R.id.saturationAdd).setOnClickListener(v ->
                adjustSaturation(SCALE_STEP));
        findViewById(R.id.temperatureSub).setOnClickListener(v ->
                adjustTemperature(-OFFSET_STEP));
        findViewById(R.id.temperatureAdd).setOnClickListener(v ->
                adjustTemperature(OFFSET_STEP));
    }

    private void adjustBrightness(float delta) {
        VideoColorHelper.setBrightness(VideoColorHelper.getBrightness() + delta);
        refreshValues();
        notifyChanged();
    }

    private void adjustContrast(float delta) {
        VideoColorHelper.setContrast(VideoColorHelper.getContrast() + delta);
        refreshValues();
        notifyChanged();
    }

    private void adjustSaturation(float delta) {
        VideoColorHelper.setSaturation(VideoColorHelper.getSaturation() + delta);
        refreshValues();
        notifyChanged();
    }

    private void adjustTemperature(float delta) {
        VideoColorHelper.setTemperature(VideoColorHelper.getTemperature() + delta);
        refreshValues();
        notifyChanged();
    }

    private void refreshValues() {
        brightnessValue.setText(formatSignedPercent(VideoColorHelper.getBrightness()));
        contrastValue.setText(formatScale(VideoColorHelper.getContrast()));
        saturationValue.setText(formatScale(VideoColorHelper.getSaturation()));
        temperatureValue.setText(formatTemperature(VideoColorHelper.getTemperature()));
    }

    /**
     * 亮度用百分数展示，步进 0.5%，如 +2.5%、0%、-0.5%。
     */
    private static String formatSignedPercent(float value) {
        float percent = Math.round(value * 1000f) / 10f;
        if (percent > 0f) {
            return String.format(Locale.US, "+%.1f%%", percent);
        }
        if (percent < 0f) {
            return String.format(Locale.US, "%.1f%%", percent);
        }
        return "0%";
    }

    /**
     * 对比度/饱和度保留两位小数。
     */
    private static String formatScale(float value) {
        return String.format(Locale.US, "%.2f", value);
    }

    /**
     * 色温：负冷正暖。
     */
    private static String formatTemperature(float value) {
        int percent = Math.round(value * 100f);
        if (percent > 0) {
            return "暖 +" + percent + "%";
        }
        if (percent < 0) {
            return "冷 " + percent + "%";
        }
        return "中性";
    }

    private void notifyChanged() {
        if (onChangedListener != null) {
            onChangedListener.onChanged();
        }
    }
}

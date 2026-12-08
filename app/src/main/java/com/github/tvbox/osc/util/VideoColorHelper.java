package com.github.tvbox.osc.util;

import android.graphics.ColorMatrix;

import androidx.annotation.Nullable;

import com.orhanobut.hawk.Hawk;

import java.util.ArrayList;
import java.util.List;

/**
 * 画面增强：把亮度/对比度/饱和度/色温编成 ColorMatrix，供 TextureView 着色。
 * 不是系统屏幕亮度；Surface 渲染下无效，需由 PlayerHelper 在非默认模式强制 Texture。
 */
public final class VideoColorHelper {
    /** 原样，不加滤镜。 */
    public static final int MODE_DEFAULT = 0;
    /** 轻度整体提亮。 */
    public static final int MODE_BRIGHT = 1;
    /** 夜晚/暗场强化：更高抬亮 + 略降对比，并略偏暖。 */
    public static final int MODE_NIGHT = 2;
    /** 提高饱和与对比。 */
    public static final int MODE_VIVID = 3;
    /** 使用用户自定义四参数。 */
    public static final int MODE_CUSTOM = 4;

    /** 自定义亮度下限。 */
    public static final float BRIGHTNESS_MIN = -0.3f;
    /** 自定义亮度上限。 */
    public static final float BRIGHTNESS_MAX = 0.3f;
    /** 自定义对比度下限。 */
    public static final float CONTRAST_MIN = 0.7f;
    /** 自定义对比度上限。 */
    public static final float CONTRAST_MAX = 1.5f;
    /** 自定义饱和度下限。 */
    public static final float SATURATION_MIN = 0.5f;
    /** 自定义饱和度上限。 */
    public static final float SATURATION_MAX = 1.5f;
    /** 自定义色温下限（偏冷）。 */
    public static final float TEMPERATURE_MIN = -0.3f;
    /** 自定义色温上限（偏暖）。 */
    public static final float TEMPERATURE_MAX = 0.3f;

    private VideoColorHelper() {
    }

    /**
     * @return 设置里可选的模式列表，顺序与界面展示一致
     */
    public static List<Integer> modes() {
        ArrayList<Integer> list = new ArrayList<>();
        list.add(MODE_DEFAULT);
        list.add(MODE_BRIGHT);
        list.add(MODE_NIGHT);
        list.add(MODE_VIVID);
        list.add(MODE_CUSTOM);
        return list;
    }

    /**
     * @param mode 模式常量
     * @return 设置页展示名；未知模式按默认
     */
    public static String modeName(int mode) {
        switch (mode) {
            case MODE_BRIGHT:
                return "偏亮";
            case MODE_NIGHT:
                return "夜景";
            case MODE_VIVID:
                return "鲜艳";
            case MODE_CUSTOM:
                return "自定义";
            case MODE_DEFAULT:
            default:
                return "默认";
        }
    }

    /**
     * @return 当前持久化的模式；非法值退回默认
     */
    public static int currentMode() {
        int mode = Hawk.get(HawkConfig.VIDEO_COLOR_MODE, MODE_DEFAULT);
        if (mode < MODE_DEFAULT || mode > MODE_CUSTOM) {
            return MODE_DEFAULT;
        }
        return mode;
    }

    /**
     * @return 非默认模式时为 true，此时应强制 Texture 渲染
     */
    public static boolean isEnhancementEnabled() {
        return currentMode() != MODE_DEFAULT;
    }

    /**
     * 按当前 Hawk 配置生成矩阵。默认模式返回 null，表示清掉 ColorFilter。
     *
     * @return 可直接交给 TextureView 的矩阵；默认模式为 null
     */
    @Nullable
    public static ColorMatrix currentMatrix() {
        return matrixForMode(currentMode());
    }

    /**
     * @param mode 画面增强模式
     * @return 对应矩阵；默认模式返回 null
     */
    @Nullable
    public static ColorMatrix matrixForMode(int mode) {
        switch (mode) {
            case MODE_BRIGHT:
                return buildMatrix(0.10f, 1.05f, 1.0f, 0f);
            case MODE_NIGHT:
                // 夜景：抬暗部可见度；略降对比避免一团黑，略暖减轻偏冷
                return buildMatrix(0.20f, 0.92f, 0.95f, 0.06f);
            case MODE_VIVID:
                return buildMatrix(0f, 1.08f, 1.25f, 0f);
            case MODE_CUSTOM:
                return buildMatrix(
                        getBrightness(),
                        getContrast(),
                        getSaturation(),
                        getTemperature());
            case MODE_DEFAULT:
            default:
                return null;
        }
    }

    /**
     * 按固定顺序叠加：亮度+对比度 → 饱和度 → 色温。
     * 偏移按 0～255 色域计算，与 ColorMatrixColorFilter 一致。
     *
     * @param brightness  亮度偏移，约 -0.3～0.3
     * @param contrast    对比度，约 0.7～1.5；1 为原样
     * @param saturation  饱和度，约 0.5～1.5；1 为原样
     * @param temperature 色温，约 -0.3～0.3；正偏暖（加 R 减 B）
     * @return 合成后的矩阵
     */
    public static ColorMatrix buildMatrix(float brightness, float contrast, float saturation, float temperature) {
        float b = clamp(brightness, BRIGHTNESS_MIN, BRIGHTNESS_MAX) * 255f;
        float c = clamp(contrast, CONTRAST_MIN, CONTRAST_MAX);
        float s = clamp(saturation, SATURATION_MIN, SATURATION_MAX);
        float temp = clamp(temperature, TEMPERATURE_MIN, TEMPERATURE_MAX);

        ColorMatrix matrix = new ColorMatrix();

        // 以中灰 128 为轴缩放对比度，再叠亮度偏移
        float translate = 128f * (1f - c);
        ColorMatrix brightnessContrast = new ColorMatrix(new float[]{
                c, 0, 0, 0, translate + b,
                0, c, 0, 0, translate + b,
                0, 0, c, 0, translate + b,
                0, 0, 0, 1, 0
        });
        matrix.postConcat(brightnessContrast);

        ColorMatrix saturationMatrix = new ColorMatrix();
        saturationMatrix.setSaturation(s);
        matrix.postConcat(saturationMatrix);

        ColorMatrix temperatureMatrix = new ColorMatrix(new float[]{
                1f + temp, 0, 0, 0, 0,
                0, 1f, 0, 0, 0,
                0, 0, 1f - temp, 0, 0,
                0, 0, 0, 1, 0
        });
        matrix.postConcat(temperatureMatrix);
        return matrix;
    }

    /** @return 自定义亮度，非法值钳到范围内 */
    public static float getBrightness() {
        return clamp(Hawk.get(HawkConfig.VIDEO_COLOR_BRIGHTNESS, 0f), BRIGHTNESS_MIN, BRIGHTNESS_MAX);
    }

    /** @return 自定义对比度 */
    public static float getContrast() {
        return clamp(Hawk.get(HawkConfig.VIDEO_COLOR_CONTRAST, 1.0f), CONTRAST_MIN, CONTRAST_MAX);
    }

    /** @return 自定义饱和度 */
    public static float getSaturation() {
        return clamp(Hawk.get(HawkConfig.VIDEO_COLOR_SATURATION, 1.0f), SATURATION_MIN, SATURATION_MAX);
    }

    /** @return 自定义色温 */
    public static float getTemperature() {
        return clamp(Hawk.get(HawkConfig.VIDEO_COLOR_TEMPERATURE, 0f), TEMPERATURE_MIN, TEMPERATURE_MAX);
    }

    /**
     * @param mode 要写入的模式
     */
    public static void setMode(int mode) {
        if (mode < MODE_DEFAULT || mode > MODE_CUSTOM) {
            mode = MODE_DEFAULT;
        }
        Hawk.put(HawkConfig.VIDEO_COLOR_MODE, mode);
    }

    /** @param brightness 自定义亮度 */
    public static void setBrightness(float brightness) {
        Hawk.put(HawkConfig.VIDEO_COLOR_BRIGHTNESS, clamp(brightness, BRIGHTNESS_MIN, BRIGHTNESS_MAX));
    }

    /** @param contrast 自定义对比度 */
    public static void setContrast(float contrast) {
        Hawk.put(HawkConfig.VIDEO_COLOR_CONTRAST, clamp(contrast, CONTRAST_MIN, CONTRAST_MAX));
    }

    /** @param saturation 自定义饱和度 */
    public static void setSaturation(float saturation) {
        Hawk.put(HawkConfig.VIDEO_COLOR_SATURATION, clamp(saturation, SATURATION_MIN, SATURATION_MAX));
    }

    /** @param temperature 自定义色温 */
    public static void setTemperature(float temperature) {
        Hawk.put(HawkConfig.VIDEO_COLOR_TEMPERATURE, clamp(temperature, TEMPERATURE_MIN, TEMPERATURE_MAX));
    }

    /** 自定义参数全部恢复中性值。 */
    public static void resetCustom() {
        setBrightness(0f);
        setContrast(1.0f);
        setSaturation(1.0f);
        setTemperature(0f);
    }

    private static float clamp(float value, float min, float max) {
        if (Float.isNaN(value)) {
            return min;
        }
        if (value < min) {
            return min;
        }
        if (value > max) {
            return max;
        }
        return value;
    }
}

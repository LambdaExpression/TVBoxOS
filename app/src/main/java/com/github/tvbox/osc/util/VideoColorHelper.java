package com.github.tvbox.osc.util;

import android.graphics.ColorMatrix;

import androidx.annotation.Nullable;

import com.orhanobut.hawk.Hawk;

import java.util.ArrayList;
import java.util.List;

/**
 * 画面增强：把亮度/对比度/饱和度/色温编成 ColorMatrix，供 TextureView 着色。
 * 不是系统屏幕亮度；Surface 渲染下无效，需由 PlayerHelper 在非默认模式强制 Texture。
 * 动态模式只提供中性起点矩阵，真正参数由 {@link VideoDynamicColorController} 按帧更新。
 */
public final class VideoColorHelper {
    /** 原样，不加滤镜。 */
    public static final int MODE_DEFAULT = 0;
    /** 已移除「偏亮」；旧配置值仍可能读到，会迁成夜景。 */
    public static final int MODE_BRIGHT = 1;
    /** 夜晚/暗场：轻微抬亮 + 略抬对比，色温中性。 */
    public static final int MODE_NIGHT = 2;
    /** 已移除「鲜艳」；旧配置值仍可能读到，会迁成夜景。 */
    public static final int MODE_VIVID = 3;
    /** 使用用户自定义四参数。 */
    public static final int MODE_CUSTOM = 4;
    /** 按画面明暗/反差动态调亮度与对比度。 */
    public static final int MODE_DYNAMIC = 5;

    /** 动态强度：弱（约中档 50%）。 */
    public static final int DYNAMIC_LEVEL_WEAK = 0;
    /** 动态强度：中（基准）。 */
    public static final int DYNAMIC_LEVEL_MEDIUM = 1;
    /** 动态强度：强（约中档 150%）。 */
    public static final int DYNAMIC_LEVEL_STRONG = 2;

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
        list.add(MODE_NIGHT);
        list.add(MODE_DYNAMIC);
        list.add(MODE_CUSTOM);
        return list;
    }

    /**
     * @return 动态强度可选列表：弱 / 中 / 强
     */
    public static List<Integer> dynamicLevels() {
        ArrayList<Integer> list = new ArrayList<>();
        list.add(DYNAMIC_LEVEL_WEAK);
        list.add(DYNAMIC_LEVEL_MEDIUM);
        list.add(DYNAMIC_LEVEL_STRONG);
        return list;
    }

    /**
     * @param mode 模式常量
     * @return 设置页展示名；动态带档位；未知模式按默认
     */
    public static String modeName(int mode) {
        switch (mode) {
            case MODE_NIGHT:
                return "夜景";
            case MODE_DYNAMIC:
                return "动态·" + dynamicLevelName(currentDynamicLevel());
            case MODE_CUSTOM:
                return "自定义";
            case MODE_DEFAULT:
            default:
                return "默认";
        }
    }

    /**
     * @param level 动态强度
     * @return 弱 / 中 / 强
     */
    public static String dynamicLevelName(int level) {
        switch (level) {
            case DYNAMIC_LEVEL_WEAK:
                return "弱";
            case DYNAMIC_LEVEL_STRONG:
                return "强";
            case DYNAMIC_LEVEL_MEDIUM:
            default:
                return "中";
        }
    }

    /**
     * 动态档位相对中档的增益：弱 0.5、中 1.0、强 1.5。
     *
     * @param level 动态强度
     * @return 增益系数
     */
    public static float dynamicLevelGain(int level) {
        switch (level) {
            case DYNAMIC_LEVEL_WEAK:
                return 0.5f;
            case DYNAMIC_LEVEL_STRONG:
                return 1.5f;
            case DYNAMIC_LEVEL_MEDIUM:
            default:
                return 1.0f;
        }
    }

    /**
     * @return 当前持久化的模式；未配置默认夜景；旧偏亮/鲜艳迁成夜景
     */
    public static int currentMode() {
        int mode = Hawk.get(HawkConfig.VIDEO_COLOR_MODE, MODE_NIGHT);
        if (mode == MODE_BRIGHT || mode == MODE_VIVID) {
            setMode(MODE_NIGHT);
            return MODE_NIGHT;
        }
        if (mode < MODE_DEFAULT || mode > MODE_DYNAMIC) {
            return MODE_NIGHT;
        }
        return mode;
    }

    /**
     * @return 当前动态强度；非法值回中档
     */
    public static int currentDynamicLevel() {
        int level = Hawk.get(HawkConfig.VIDEO_COLOR_DYNAMIC_LEVEL, DYNAMIC_LEVEL_MEDIUM);
        if (level < DYNAMIC_LEVEL_WEAK || level > DYNAMIC_LEVEL_STRONG) {
            return DYNAMIC_LEVEL_MEDIUM;
        }
        return level;
    }

    /**
     * @return 非默认模式时为 true，此时应强制 Texture 渲染
     */
    public static boolean isEnhancementEnabled() {
        return currentMode() != MODE_DEFAULT;
    }

    /**
     * @return 当前是否为动态模式
     */
    public static boolean isDynamicMode() {
        return currentMode() == MODE_DYNAMIC;
    }

    /**
     * 按当前 Hawk 配置生成矩阵。默认模式返回 null，表示清掉 ColorFilter。
     * 动态模式返回中性起点，后续由动态控制器覆盖。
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
            case MODE_NIGHT:
                // 夜景：亮度 +2%、对比度 1.1、饱和度原样、色温中性
                return buildMatrix(0.02f, 1.1f, 1.0f, 0f);
            case MODE_DYNAMIC:
                // 动态：起播先中性，控制器按帧更新亮度/对比度
                return buildMatrix(0f, 1.0f, 1.0f, 0f);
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
        if (mode == MODE_BRIGHT || mode == MODE_VIVID) {
            mode = MODE_NIGHT;
        }
        if (mode < MODE_DEFAULT || mode > MODE_DYNAMIC) {
            mode = MODE_DEFAULT;
        }
        Hawk.put(HawkConfig.VIDEO_COLOR_MODE, mode);
    }

    /**
     * @param level 动态强度：弱 / 中 / 强
     */
    public static void setDynamicLevel(int level) {
        if (level < DYNAMIC_LEVEL_WEAK || level > DYNAMIC_LEVEL_STRONG) {
            level = DYNAMIC_LEVEL_MEDIUM;
        }
        Hawk.put(HawkConfig.VIDEO_COLOR_DYNAMIC_LEVEL, level);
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

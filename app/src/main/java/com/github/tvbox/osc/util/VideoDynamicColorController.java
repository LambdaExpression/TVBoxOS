package com.github.tvbox.osc.util;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import xyz.doikki.videoplayer.controller.MediaPlayerControl;

/**
 * 动态画面增强：播放中低频截取缩略帧，按明暗/反差算出目标亮度与对比度，
 * 经 EMA 平滑并限制单次步长后套到 TextureView ColorMatrix。弱/中/强只缩放增益。
 */
public final class VideoDynamicColorController {
    /** 采样间隔，兼顾跟手与盒子性能。 */
    private static final long SAMPLE_INTERVAL_MS = 600L;
    /** 缩略图宽，降低截帧与遍历成本。 */
    private static final int SAMPLE_WIDTH = 64;
    /** 缩略图高。 */
    private static final int SAMPLE_HEIGHT = 36;
    /** EMA 系数：越大越跟手，越小越稳；偏稳以减轻可感知跳变。 */
    private static final float EMA_ALPHA = 0.18f;
    /** 目标平均亮度（0～1），暗于此时提亮、亮于此时压亮。 */
    private static final float TARGET_LUMA = 0.42f;
    /** 目标反差（近似标准差），低于此时抬对比。 */
    private static final float TARGET_CONTRAST_SPREAD = 0.18f;
    /** 中档亮度最大偏移（再乘档位增益）。 */
    private static final float BASE_BRIGHTNESS_RANGE = 0.12f;
    /** 中档对比度相对 1.0 的最大偏移。 */
    private static final float BASE_CONTRAST_DELTA = 0.12f;
    /** 单次采样亮度最大变化量，避免场景突变时肉眼闪一下。 */
    private static final float MAX_BRIGHTNESS_STEP = 0.012f;
    /** 单次采样对比度最大变化量。 */
    private static final float MAX_CONTRAST_STEP = 0.012f;

    private static final VideoDynamicColorController INSTANCE = new VideoDynamicColorController();

    /** 主线程调度采样。 */
    private final Handler handler = new Handler(Looper.getMainLooper());
    /** 当前绑定的播放器控制；可为 null。 */
    @Nullable
    private MediaPlayerControl player;
    /** 是否已安排循环采样。 */
    private boolean running;
    /** 平滑后的亮度偏移；初始 0，与中性矩阵一致。 */
    private float emaBrightness;
    /** 平滑后的对比度；初始 1.0，与中性矩阵一致。 */
    private float emaContrast = 1.0f;

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            if (!running) {
                return;
            }
            sampleAndApply();
            if (running) {
                handler.postDelayed(this, SAMPLE_INTERVAL_MS);
            }
        }
    };

    private VideoDynamicColorController() {
    }

    /** @return 全局单例，点播路径共用 */
    public static VideoDynamicColorController get() {
        return INSTANCE;
    }

    /**
     * 绑定播放器。切源或重建 VideoView 后应再调一次。
     *
     * @param control 可为 null，表示解绑
     */
    public void attach(@Nullable MediaPlayerControl control) {
        player = control;
        if (control == null) {
            stop();
        }
    }

    /**
     * 按当前模式启停：动态且正在播则 start，否则 stop。
     */
    public void syncWithPlayback() {
        MediaPlayerControl control = player;
        if (control == null || !VideoColorHelper.isDynamicMode()) {
            stop();
            return;
        }
        if (control.isPlaying()) {
            start();
        } else {
            stop();
        }
    }

    /**
     * 开始采样循环。非动态模式调用会直接 stop。
     */
    public void start() {
        if (!VideoColorHelper.isDynamicMode()) {
            stop();
            return;
        }
        if (player == null) {
            return;
        }
        if (running) {
            return;
        }
        running = true;
        handler.removeCallbacks(tickRunnable);
        handler.post(tickRunnable);
    }

    /** 停止采样并清掉排队任务。 */
    public void stop() {
        running = false;
        handler.removeCallbacks(tickRunnable);
    }

    /** 解绑并停止，页面销毁时调用。 */
    public void release() {
        stop();
        player = null;
        emaBrightness = 0f;
        emaContrast = 1.0f;
    }

    /**
     * 截一帧缩略图 → 算目标 → EMA → 套矩阵。
     * 截帧失败则跳过本轮，保留上一帧参数。
     */
    private void sampleAndApply() {
        MediaPlayerControl control = player;
        if (control == null || !VideoColorHelper.isDynamicMode()) {
            stop();
            return;
        }
        if (!control.isPlaying()) {
            return;
        }
        Bitmap full = null;
        Bitmap sample = null;
        try {
            full = control.doScreenShot();
            if (full == null || full.getWidth() <= 0 || full.getHeight() <= 0) {
                return;
            }
            sample = Bitmap.createScaledBitmap(full, SAMPLE_WIDTH, SAMPLE_HEIGHT, true);
            if (sample == null) {
                return;
            }
            float[] stats = analyzeLuma(sample);
            if (stats == null) {
                return;
            }
            float gain = VideoColorHelper.dynamicLevelGain(VideoColorHelper.currentDynamicLevel());
            float targetBrightness = computeTargetBrightness(stats[0], gain);
            float targetContrast = computeTargetContrast(stats[1], gain);
            // 首帧也从中性渐变逼近，禁止一步跳到目标，避免切入动态时闪一下
            emaBrightness = stepToward(emaBrightness, targetBrightness, EMA_ALPHA, MAX_BRIGHTNESS_STEP);
            emaContrast = stepToward(emaContrast, targetContrast, EMA_ALPHA, MAX_CONTRAST_STEP);
            control.setColorMatrix(VideoColorHelper.buildMatrix(
                    emaBrightness, emaContrast, 1.0f, 0f));
        } catch (Throwable t) {
            // 截帧在部分机型/时机会失败，跳过本轮即可，避免拖垮播放
            LOG.e("video-dynamic-color: sample failed: " + t.getMessage());
        } finally {
            if (sample != null && sample != full) {
                sample.recycle();
            }
            if (full != null && !full.isRecycled()) {
                full.recycle();
            }
        }
    }

    /**
     * @param meanLuma 平均亮度 0～1
     * @param gain     弱/中/强增益
     * @return 亮度偏移
     */
    private static float computeTargetBrightness(float meanLuma, float gain) {
        float delta = (TARGET_LUMA - meanLuma) * BASE_BRIGHTNESS_RANGE * 2.5f * gain;
        return clamp(delta, VideoColorHelper.BRIGHTNESS_MIN, VideoColorHelper.BRIGHTNESS_MAX);
    }

    /**
     * @param spread 亮度标准差近似 0～1
     * @param gain   弱/中/强增益
     * @return 对比度（1 为原样）
     */
    private static float computeTargetContrast(float spread, float gain) {
        float delta = (TARGET_CONTRAST_SPREAD - spread) * BASE_CONTRAST_DELTA * 3f * gain;
        return clamp(1.0f + delta, VideoColorHelper.CONTRAST_MIN, VideoColorHelper.CONTRAST_MAX);
    }

    /**
     * 遍历缩略图像素，返回 [平均亮度, 亮度标准差]。
     *
     * @param bitmap 非空缩略图
     * @return 长度 2 的数组；像素为空时 null
     */
    @Nullable
    private static float[] analyzeLuma(Bitmap bitmap) {
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        if (width <= 0 || height <= 0) {
            return null;
        }
        int[] pixels = new int[width * height];
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height);
        if (pixels.length == 0) {
            return null;
        }
        double sum = 0;
        double sumSq = 0;
        int count = 0;
        for (int pixel : pixels) {
            // 忽略全透明采样点
            if (Color.alpha(pixel) < 16) {
                continue;
            }
            float r = Color.red(pixel) / 255f;
            float g = Color.green(pixel) / 255f;
            float b = Color.blue(pixel) / 255f;
            // Rec.709 近似亮度
            float luma = 0.2126f * r + 0.7152f * g + 0.0722f * b;
            sum += luma;
            sumSq += luma * luma;
            count++;
        }
        if (count <= 0) {
            return null;
        }
        double mean = sum / count;
        double variance = Math.max(0, sumSq / count - mean * mean);
        return new float[]{(float) mean, (float) Math.sqrt(variance)};
    }

    /**
     * EMA 逼近目标，并把本轮变化量钳在 ±maxStep，避免场景突变时肉眼可见跳变。
     *
     * @param current 当前平滑值
     * @param target  本轮目标
     * @param alpha   EMA 系数（0～1）
     * @param maxStep 单次最大绝对变化量，须 &gt; 0
     * @return 本轮落地值
     */
    private static float stepToward(float current, float target, float alpha, float maxStep) {
        float delta = alpha * (target - current);
        if (maxStep > 0f) {
            delta = clamp(delta, -maxStep, maxStep);
        }
        return current + delta;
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

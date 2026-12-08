package xyz.doikki.videoplayer.controller;

import android.graphics.Bitmap;
import android.graphics.ColorMatrix;

import androidx.annotation.Nullable;

public interface MediaPlayerControl {

    void start();

    void pause();

    long getDuration();

    long getCurrentPosition();

    void seekTo(long pos);

    boolean isPlaying();

    int getBufferedPercentage();

    void startFullScreen();

    void stopFullScreen();

    boolean isFullScreen();

    void setMute(boolean isMute);

    boolean isMute();

    void setScreenScaleType(int screenScaleType);

    /**
     * 应用画面增强矩阵；null 表示恢复原色。
     *
     * @param colorMatrix 颜色矩阵
     */
    void setColorMatrix(@Nullable ColorMatrix colorMatrix);

    void setSpeed(float speed);

    float getSpeed();

    long getTcpSpeed();

    void replay(boolean resetPosition);

    void setMirrorRotation(boolean enable);

    Bitmap doScreenShot();

    int[] getVideoSize();

    void setRotation(float rotation);

    void startTinyScreen();

    void stopTinyScreen();

    boolean isTinyScreen();
}
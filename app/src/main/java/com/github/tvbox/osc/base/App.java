package com.github.tvbox.osc.base;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.multidex.MultiDexApplication;

import com.github.tvbox.osc.bean.VodInfo;
import com.github.tvbox.osc.callback.EmptyCallback;
import com.github.tvbox.osc.callback.ErrorCallback;
import com.github.tvbox.osc.callback.LoadingCallback;
import com.github.tvbox.osc.data.AppDataManager;
import com.github.tvbox.osc.server.ControlManager;
import com.github.tvbox.osc.util.AppManager;
import com.github.tvbox.osc.util.EpgUtil;
import com.github.tvbox.osc.util.FileUtils;
import com.github.tvbox.osc.util.HawkConfig;
import com.github.tvbox.osc.util.HistoryHelper;
import com.github.tvbox.osc.util.LOG;
import com.github.tvbox.osc.util.LoginQrHelper;
import com.github.tvbox.osc.util.OkGoHelper;
import com.github.tvbox.osc.util.PlayerHelper;
import com.kingja.loadsir.core.LoadSir;
import com.orhanobut.hawk.Hawk;
import com.p2p.P2PClass;
import com.whl.quickjs.android.QuickJSLoader;
import com.github.catvod.crawler.JsLoader;

import me.jessyan.autosize.AutoSizeConfig;
import me.jessyan.autosize.unit.Subunits;

/**
 * @author pj567
 * @date :2020/12/17
 * @description:
 */
public class App extends MultiDexApplication {
    private static App instance;

    private static P2PClass p;
    public static String burl;
    private static String dashData;

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        // 先接住崩溃并读出上次日志，后面的初始化失败才能留在设置页里。
        LOG.init();
        // 启动阶段各步单独接住，避免一个失败拖垮后续，栈也能进运行日志。
        try {
            initParams();
        } catch (Throwable th) {
            LOG.e("App.initParams", th);
        }
        try {
            OkGoHelper.init(); //台标获取
        } catch (Throwable th) {
            LOG.e("App.OkGoHelper.init", th);
        }
        try {
            EpgUtil.init();
        } catch (Throwable th) {
            LOG.e("App.EpgUtil.init", th);
        }
        try {
            ControlManager.init(this);
        } catch (Throwable th) {
            LOG.e("App.ControlManager.init", th);
        }
        try {
            AppDataManager.init();
        } catch (Throwable th) {
            LOG.e("App.AppDataManager.init", th);
        }
        try {
            LoadSir.beginBuilder()
                    .addCallback(new EmptyCallback())
                    .addCallback(new LoadingCallback())
                    .addCallback(new ErrorCallback())
                    .commit();
        } catch (Throwable th) {
            LOG.e("App.LoadSir", th);
        }
        try {
            AutoSizeConfig.getInstance().setCustomFragment(true).getUnitsManager()
                    .setSupportDP(false)
                    .setSupportSP(false)
                    .setSupportSubunits(Subunits.MM);
        } catch (Throwable th) {
            LOG.e("App.AutoSizeConfig", th);
        }
        try {
            PlayerHelper.init();
        } catch (Throwable th) {
            LOG.e("App.PlayerHelper.init", th);
        }
        try {
            QuickJSLoader.init();
        } catch (Throwable th) {
            LOG.e("App.QuickJSLoader.init", th);
        }
        // 清理播放缓存是递归删文件的磁盘操作，放到后台，不占用冷启动时间。
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    FileUtils.cleanPlayerCache();
                } catch (Throwable th) {
                    LOG.e("App.cleanPlayerCache", th);
                }
            }
        }, "tvbox-clean-cache").start();
    }

    private void initParams() {
        // Hawk
        Hawk.init(this).build();
        // 值没变就不写盘，少一次启动期的 SharedPreferences 写入。
        if (Hawk.get(HawkConfig.DEBUG_OPEN, true)) Hawk.put(HawkConfig.DEBUG_OPEN, false);
        if (Hawk.get(HawkConfig.PLAYER_IS_LIVE, true)) Hawk.put(HawkConfig.PLAYER_IS_LIVE, false);
        if (!Hawk.contains(HawkConfig.PLAY_TYPE)) {
            Hawk.put(HawkConfig.PLAY_TYPE, 2);
        } else if (Hawk.get(HawkConfig.PLAY_TYPE, 2) == 0) {
            Hawk.put(HawkConfig.PLAY_TYPE, 2);
        }
        // 只在从未写入过配置地址时落默认订阅，避免覆盖用户后来保存的地址或清空操作。
        if (!Hawk.contains(HawkConfig.API_URL)) {
            Hawk.put(HawkConfig.API_URL, HawkConfig.DEFAULT_API_URL);
        }
        // 默认/当前配置地址作为历史首条；用户删光之前列表不应为空。
        String apiUrl = Hawk.get(HawkConfig.API_URL, "");
        if (apiUrl != null && !apiUrl.isEmpty()) {
            HistoryHelper.setApiHistory(apiUrl);
        }
    }

    public static App getInstance() {
        return instance;
    }

    @Override
    public void onTerminate() {
        super.onTerminate();
        JsLoader.destroy();
    }


    private VodInfo vodInfo;
    public void setVodInfo(VodInfo vodinfo){
        this.vodInfo = vodinfo;
    }
    public VodInfo getVodInfo(){
        return this.vodInfo;
    }

    public static P2PClass getp2p() {
        try {
            if (p == null) {
                p = new P2PClass(FileUtils.getExternalCachePath());
            }
            return p;
        } catch (Exception e) {
            LOG.e("App.getp2p", e);
            return null;
        }
    }

    public Activity getCurrentActivity() {
        return AppManager.getInstance().currentActivity();
    }

    /**
     * 爬虫有时用 Application 上下文打开夸克等浏览器；电视缺包时改弹扫码二维码。
     */
    @Override
    public void startActivity(Intent intent) {
        LoginQrHelper.startOrShowQr(this, intent, new Runnable() {
            @Override
            public void run() {
                App.super.startActivity(intent);
            }
        });
    }

    @Override
    public void startActivity(Intent intent, @Nullable Bundle options) {
        LoginQrHelper.startOrShowQr(this, intent, new Runnable() {
            @Override
            public void run() {
                App.super.startActivity(intent, options);
            }
        });
    }

    public void setDashData(String data) {
        dashData = data;
    }
    public String getDashData() {
        return dashData;
    }
}
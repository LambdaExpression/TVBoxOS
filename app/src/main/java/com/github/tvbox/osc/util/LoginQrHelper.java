package com.github.tvbox.osc.util;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import com.github.tvbox.osc.base.App;
import com.github.tvbox.osc.ui.dialog.LoginQrDialog;

/**
 * 爬虫登录有时会 startActivity 打开手机端浏览器（如夸克）。
 * 电视上通常没装这些包，会 ActivityNotFoundException，这里改成弹出扫码二维码。
 */
public final class LoginQrHelper {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private LoginQrHelper() {
    }

    /**
     * 在真正 startActivity 之前拦截：目标包不存在且链接是 http(s) 时，改弹二维码。
     *
     * @param context 当前 Activity 或 Application
     * @param intent  爬虫要打开的 Intent
     * @return true 表示已处理，调用方不要再 startActivity
     */
    public static boolean interceptIfNeeded(Context context, Intent intent) {
        if (context == null || intent == null) {
            return false;
        }
        String url = extractHttpUrl(intent);
        if (TextUtils.isEmpty(url)) {
            return false;
        }
        String pkg = intent.getPackage();
        if (TextUtils.isEmpty(pkg)) {
            return false;
        }
        if (isPackageInstalled(context, pkg)) {
            return false;
        }
        LOG.i("echo-login-qr: intercept missing pkg=" + pkg + " url=" + url);
        return showQr(context, url, tipFor(pkg, url));
    }

    /**
     * startActivity 抛出 ActivityNotFoundException 后的兜底。
     *
     * @param context 当前上下文
     * @param intent  失败的 Intent
     * @return true 表示已用二维码兜住
     */
    public static boolean fallbackFromNotFound(Context context, Intent intent) {
        if (context == null || intent == null) {
            return false;
        }
        String url = extractHttpUrl(intent);
        if (TextUtils.isEmpty(url)) {
            return false;
        }
        LOG.i("echo-login-qr: fallback ActivityNotFound url=" + url);
        return showQr(context, url, tipFor(intent.getPackage(), url));
    }

    /**
     * 包装一次 startActivity：优先拦截缺包，再 catch 兜底。
     *
     * @param context 上下文
     * @param intent  目标 Intent
     * @param runner  真正执行 startActivity 的回调
     * @return true 表示已处理（含成功打开或已弹二维码）
     */
    public static boolean startOrShowQr(Context context, Intent intent, Runnable runner) {
        if (interceptIfNeeded(context, intent)) {
            return true;
        }
        try {
            runner.run();
            return true;
        } catch (ActivityNotFoundException e) {
            if (fallbackFromNotFound(context, intent)) {
                return true;
            }
            throw e;
        }
    }

    private static boolean showQr(Context context, String url, String tip) {
        final Activity activity = resolveActivity(context);
        if (activity == null || activity.isFinishing()) {
            LOG.e("echo-login-qr: no activity for url=" + url);
            return false;
        }
        Runnable show = new Runnable() {
            @Override
            public void run() {
                if (activity.isFinishing()) {
                    return;
                }
                try {
                    LoginQrDialog dialog = new LoginQrDialog(activity, url, tip);
                    dialog.show();
                } catch (Throwable th) {
                    LOG.e("echo-login-qr: show failed: " + th.getMessage());
                }
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            show.run();
        } else {
            MAIN.post(show);
        }
        return true;
    }

    private static Activity resolveActivity(Context context) {
        if (context instanceof Activity) {
            return (Activity) context;
        }
        try {
            return App.getInstance().getCurrentActivity();
        } catch (Throwable th) {
            return null;
        }
    }

    private static String extractHttpUrl(Intent intent) {
        Uri data = intent.getData();
        if (data == null) {
            return "";
        }
        String url = data.toString();
        if (url.startsWith("http://") || url.startsWith("https://")) {
            return url;
        }
        return "";
    }

    private static boolean isPackageInstalled(Context context, String pkg) {
        try {
            context.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        } catch (Throwable th) {
            return false;
        }
    }

    /**
     * 按包名或域名给出扫码提示，避免用户用系统相机扫错。
     */
    private static String tipFor(String pkg, String url) {
        String host = "";
        try {
            host = Uri.parse(url).getHost();
        } catch (Throwable ignored) {
        }
        if (host == null) {
            host = "";
        }
        String p = pkg == null ? "" : pkg;
        if (p.contains("quark") || host.contains("quark.cn")) {
            return "请用「夸克」App 内扫一扫登录\n（系统相机/微信扫码无效）";
        }
        if (p.contains("uc") || host.contains("uc.cn") || host.contains("uclouder")) {
            return "请用「UC浏览器」App 内扫一扫登录\n（系统相机/微信扫码无效）";
        }
        if (host.contains("alipan") || host.contains("aliyundrive") || host.contains("alibaba")) {
            return "请用「阿里云盘」App 内扫一扫登录\n（系统相机/微信扫码无效）";
        }
        return "请用对应网盘 App 内扫一扫登录\n（系统相机/微信扫码可能无效）";
    }
}

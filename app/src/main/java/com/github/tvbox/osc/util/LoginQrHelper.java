package com.github.tvbox.osc.util;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ImageView;
import android.widget.Toast;

import com.github.tvbox.osc.base.App;
import com.github.tvbox.osc.ui.dialog.LoginQrDialog;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/**
 * 爬虫登录有时会 startActivity 打开手机端浏览器（如夸克）。
 * 电视上通常没装这些包，这里只做 App 自己的兜底：弹出我们的扫码窗。
 * 不关、不改爬虫自己的弹窗；登录成功后只关掉我们自己的码窗。
 */
public final class LoginQrHelper {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** 稍等，若爬虫已经自己弹了码，我们就不再叠一层。 */
    private static final long SHOW_DELAY_MS = 450L;
    private static final long POLL_INTERVAL_MS = 1200L;
    private static final long WATCH_TIMEOUT_MS = 3L * 60L * 1000L;

    private static WeakReference<LoginQrDialog> currentDialog;
    private static String watchFingerprint = "";
    private static long watchDeadlineMs;
    private static boolean watchRunning;
    private static PendingShow pendingShow;

    private static final Runnable showAfterDelay = new Runnable() {
        @Override
        public void run() {
            PendingShow pending = pendingShow;
            pendingShow = null;
            if (pending == null) {
                return;
            }
            Activity activity = pending.activity.get();
            if (activity == null || activity.isFinishing()) {
                return;
            }
            // 爬虫已经弹了码：我们不额外弹，也不去动它。
            if (hasForeignQrDialog()) {
                LOG.i("echo-login-qr: spider already shows QR, skip ours");
                stopWatching();
                return;
            }
            showQrNow(activity, pending.url, pending.tip);
        }
    };

    private static final Runnable pollLogin = new Runnable() {
        @Override
        public void run() {
            if (!watchRunning) {
                return;
            }
            // 我们的码窗已关，停止轮询。
            LoginQrDialog ours = currentDialog == null ? null : currentDialog.get();
            if (ours == null || !ours.isShowing()) {
                stopWatching();
                return;
            }
            String now = CloudLoginKeep.loginFingerprint();
            if (!TextUtils.equals(watchFingerprint, now)) {
                LOG.i("echo-login-qr: login fingerprint changed, dismiss ours");
                onOurLoginSuccess(resolveActivity(App.getInstance()));
                return;
            }
            if (System.currentTimeMillis() >= watchDeadlineMs) {
                LOG.i("echo-login-qr: watch timeout");
                stopWatching();
                return;
            }
            MAIN.postDelayed(this, POLL_INTERVAL_MS);
        }
    };

    private LoginQrHelper() {
    }

    /**
     * 在真正 startActivity 之前拦截：目标包不存在且链接是 http(s) 时，改弹我们的二维码。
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
        return scheduleShowQr(context, url, tipFor(pkg, url));
    }

    /**
     * startActivity 抛出 ActivityNotFoundException 后的兜底。
     *
     * @param context 当前上下文
     * @param intent  失败的 Intent
     * @return true 表示已用我们的二维码兜住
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
        return scheduleShowQr(context, url, tipFor(intent.getPackage(), url));
    }

    /**
     * 包装一次 startActivity：优先拦截缺包，再 catch 兜底。
     *
     * @param context 上下文
     * @param intent  目标 Intent
     * @param runner  真正执行 startActivity 的回调
     * @return true 表示已处理（含成功打开或已弹我们的二维码）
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

    private static boolean scheduleShowQr(Context context, String url, String tip) {
        final Activity activity = resolveActivity(context);
        if (activity == null || activity.isFinishing()) {
            LOG.e("echo-login-qr: no activity for url=" + url);
            return false;
        }
        PendingShow pending = new PendingShow();
        pending.activity = new WeakReference<Activity>(activity);
        pending.url = url;
        pending.tip = tip;
        pendingShow = pending;
        MAIN.removeCallbacks(showAfterDelay);
        MAIN.postDelayed(showAfterDelay, SHOW_DELAY_MS);
        return true;
    }

    private static void showQrNow(Activity activity, String url, String tip) {
        try {
            dismissOurDialog();
            watchFingerprint = CloudLoginKeep.loginFingerprint();
            if (watchFingerprint == null) {
                watchFingerprint = "";
            }
            LoginQrDialog dialog = new LoginQrDialog(activity, url, tip);
            currentDialog = new WeakReference<LoginQrDialog>(dialog);
            dialog.setOnDismissListener(d -> stopWatching());
            dialog.show();
            startWatching();
        } catch (Throwable th) {
            LOG.e("echo-login-qr: show failed: " + th.getMessage());
        }
    }

    private static void startWatching() {
        watchDeadlineMs = System.currentTimeMillis() + WATCH_TIMEOUT_MS;
        if (watchRunning) {
            return;
        }
        watchRunning = true;
        MAIN.removeCallbacks(pollLogin);
        MAIN.postDelayed(pollLogin, POLL_INTERVAL_MS);
    }

    private static void stopWatching() {
        watchRunning = false;
        MAIN.removeCallbacks(pollLogin);
        MAIN.removeCallbacks(showAfterDelay);
        pendingShow = null;
        watchDeadlineMs = 0L;
    }

    /** 只关我们自己的码窗并提示；不碰爬虫弹窗。 */
    private static void onOurLoginSuccess(Activity activity) {
        stopWatching();
        dismissOurDialog();
        if (activity != null && !activity.isFinishing()) {
            Toast.makeText(activity, "登录成功", Toast.LENGTH_SHORT).show();
        }
    }

    private static void dismissOurDialog() {
        LoginQrDialog dialog = currentDialog == null ? null : currentDialog.get();
        currentDialog = null;
        if (dialog == null) {
            return;
        }
        try {
            if (dialog.isShowing()) {
                dialog.dismiss();
            }
        } catch (Throwable th) {
            LOG.e("echo-login-qr: dismiss ours " + th.getMessage());
        }
    }

    /**
     * 是否已有非本 App 兜底的二维码弹窗（爬虫自己画的）。
     * 只用来决定「我们还要不要再弹」，不关闭对方窗口。
     */
    private static boolean hasForeignQrDialog() {
        for (View decor : windowDecors()) {
            if (decor == null) {
                continue;
            }
            Dialog dialog = dialogFromDecor(decor);
            if (dialog instanceof LoginQrDialog) {
                continue;
            }
            if (dialog != null && dialog.isShowing() && hasImageView(decor)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasImageView(View view) {
        if (view instanceof ImageView) {
            return view.getVisibility() == View.VISIBLE;
        }
        if (!(view instanceof ViewGroup)) {
            return false;
        }
        ViewGroup group = (ViewGroup) view;
        for (int i = 0; i < group.getChildCount(); i++) {
            if (hasImageView(group.getChildAt(i))) {
                return true;
            }
        }
        return false;
    }

    private static Dialog dialogFromDecor(View decor) {
        try {
            Field windowField = decor.getClass().getDeclaredField("mWindow");
            windowField.setAccessible(true);
            Object windowObj = windowField.get(decor);
            if (!(windowObj instanceof Window)) {
                return null;
            }
            Window.Callback callback = ((Window) windowObj).getCallback();
            if (callback instanceof Dialog) {
                return (Dialog) callback;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static List<View> windowDecors() {
        List<View> result = new ArrayList<View>();
        try {
            Class<?> clazz = Class.forName("android.view.WindowManagerGlobal");
            Object manager = clazz.getMethod("getInstance").invoke(null);
            Field field = clazz.getDeclaredField("mViews");
            field.setAccessible(true);
            Object raw = field.get(manager);
            if (raw instanceof List) {
                for (Object item : (List<?>) raw) {
                    if (item instanceof View) {
                        result.add((View) item);
                    }
                }
            }
        } catch (Throwable th) {
            LOG.e("echo-login-qr: windows " + th.getMessage());
        }
        return result;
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
            return "请用「夸克」App 内扫一扫登录\n登录成功后本窗口会自动关闭";
        }
        if (p.contains("uc") || host.contains("uc.cn") || host.contains("uclouder")) {
            return "请用「UC浏览器」App 内扫一扫登录\n登录成功后本窗口会自动关闭";
        }
        if (host.contains("alipan") || host.contains("aliyundrive") || host.contains("alibaba")) {
            return "请用「阿里云盘」App 内扫一扫登录\n登录成功后本窗口会自动关闭";
        }
        return "请用对应网盘 App 内扫一扫登录\n登录成功后本窗口会自动关闭";
    }

    private static final class PendingShow {
        private WeakReference<Activity> activity;
        private String url;
        private String tip;
    }
}

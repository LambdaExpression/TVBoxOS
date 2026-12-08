package com.github.tvbox.osc.ui.dialog;

import android.content.Context;
import android.text.TextUtils;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.github.tvbox.osc.R;
import com.github.tvbox.osc.ui.tv.QRCodeGen;

import org.jetbrains.annotations.NotNull;

import me.jessyan.autosize.utils.AutoSizeUtils;

/**
 * 网盘登录兜底：把爬虫本想打开的外部链接画成二维码，方便电视端用手机 App 扫。
 */
public class LoginQrDialog extends BaseDialog {
    /**
     * @param context Activity 上下文
     * @param url     写入二维码的登录链接，不能为空
     * @param tip     扫码说明文案
     */
    public LoginQrDialog(@NonNull @NotNull Context context, String url, String tip) {
        super(context);
        setContentView(R.layout.dialog_login_qr);
        setCanceledOnTouchOutside(true);
        ImageView qrView = findViewById(R.id.ivQRCode);
        TextView tipView = findViewById(R.id.tvTip);
        TextView urlView = findViewById(R.id.tvUrl);
        String safeUrl = url == null ? "" : url.trim();
        String safeTip = TextUtils.isEmpty(tip) ? "请用对应网盘 App 扫码登录" : tip;
        tipView.setText(safeTip);
        urlView.setText(safeUrl);
        if (!TextUtils.isEmpty(safeUrl)) {
            int size = AutoSizeUtils.mm2px(context, 280);
            qrView.setImageBitmap(QRCodeGen.generateBitmap(safeUrl, size, size));
        }
        findViewById(R.id.tvClose).setOnClickListener(v -> dismiss());
    }
}

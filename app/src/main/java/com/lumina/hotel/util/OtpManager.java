package com.lumina.hotel.util;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import java.security.SecureRandom;

/**
 * Tạo, kiểm tra và gửi mã OTP (giả lập bằng Notification) cho chức năng Quên mật khẩu.
 */
public class OtpManager {

    public enum Result { OK, WRONG, EXPIRED, TOO_MANY_ATTEMPTS, NO_OTP }

    private static final long VALIDITY_MS = 5 * 60 * 1000L; // 5 phút
    private static final int MAX_ATTEMPTS = 5;

    private static final String CHANNEL_ID = "lumina_otp";
    private static final int NOTIFICATION_ID = 2001;

    private final Context appContext;
    private final SecureRandom random = new SecureRandom();
    private String otp;
    private long expiresAt;
    private int attempts;

    public OtpManager(Context context) {
        this.appContext = context.getApplicationContext();
    }

    // ---------------- TẠO & KIỂM TRA ----------------

    /** Tạo OTP 6 số mới (gọi lại = gửi lại mã, mã cũ mất hiệu lực). */
    public String generate() {
        otp = String.format("%06d", random.nextInt(1_000_000));
        expiresAt = System.currentTimeMillis() + VALIDITY_MS;
        attempts = 0;
        return otp;
    }

    public Result verify(String input) {
        if (otp == null) return Result.NO_OTP;
        if (System.currentTimeMillis() > expiresAt) return Result.EXPIRED;
        if (attempts >= MAX_ATTEMPTS) return Result.TOO_MANY_ATTEMPTS;
        attempts++;
        if (otp.equals(input)) {
            otp = null; // dùng một lần
            cancelNotification();
            return Result.OK;
        }
        return Result.WRONG;
    }

    public long remainingMillis() {
        return Math.max(0, expiresAt - System.currentTimeMillis());
    }

    public int remainingAttempts() {
        return Math.max(0, MAX_ATTEMPTS - attempts);
    }

    // ---------------- NOTIFICATION ----------------

    /** Máy có cho phép hiện thông báo không (Android 13+ cần quyền POST_NOTIFICATIONS). */
    public boolean canNotify() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(appContext,
                Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        return NotificationManagerCompat.from(appContext).areNotificationsEnabled();
    }

    /**
     * Gửi notification chứa mã OTP.
     * @return true nếu đã gửi; false nếu chưa có quyền (nơi gọi nên hiện dialog thay thế).
     */
    @SuppressLint("MissingPermission") // đã kiểm tra bằng canNotify()
    public boolean sendNotification(String code) {
        if (!canNotify()) return false;

        createChannelIfNeeded();

        NotificationCompat.Builder builder = new NotificationCompat.Builder(appContext, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info) // đổi sang icon của app nếu muốn
                .setContentTitle("Lumina Hotel")
                .setContentText("Mã xác thực của bạn là " + code)
                .setStyle(new NotificationCompat.BigTextStyle()
                        .bigText("Mã xác thực của bạn là " + code
                                + ". Mã có hiệu lực trong 5 phút, không chia sẻ cho bất kỳ ai."))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setAutoCancel(true);

        NotificationManagerCompat.from(appContext).notify(NOTIFICATION_ID, builder.build());
        return true;
    }

    public void cancelNotification() {
        NotificationManagerCompat.from(appContext).cancel(NOTIFICATION_ID);
    }

    private void createChannelIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager nm = appContext.getSystemService(NotificationManager.class);
        if (nm == null || nm.getNotificationChannel(CHANNEL_ID) != null) return;

        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "Mã xác thực OTP", NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription("Mã OTP khi đặt lại mật khẩu");
        nm.createNotificationChannel(channel);
    }
}
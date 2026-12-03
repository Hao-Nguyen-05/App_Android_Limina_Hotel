package com.lumina.hotel.ui.customer;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.lumina.hotel.R;
import com.lumina.hotel.data.dao.UserDao;
import com.lumina.hotel.model.User;
import com.lumina.hotel.util.AppExecutors;
import com.lumina.hotel.util.OtpManager;

/**
 * Quên mật khẩu (OTP giả lập): nhập tài khoản → nhập OTP (gửi bằng Notification)
 * → đặt mật khẩu mới.
 */
public class ForgotPasswordActivity extends AppCompatActivity {

    private static final String TAG = "ForgotPasswordActivity";
    private static final int STEP_ACCOUNT = 1;
    private static final int STEP_OTP = 2;
    private static final int STEP_PASSWORD = 3;

    private View rootView;
    private TextView tvSubtitle;
    private TextView tvOtpTimer;
    private View layoutStepAccount;
    private View layoutStepOtp;
    private View layoutStepPassword;
    private TextInputLayout tilAccount;
    private TextInputEditText edtAccount;
    private TextInputLayout tilOtp;
    private TextInputEditText edtOtp;
    private TextInputLayout tilNewPassword;
    private TextInputEditText edtNewPassword;
    private TextInputLayout tilConfirmPassword;
    private TextInputEditText edtConfirmPassword;
    private MaterialButton btnBack;
    private MaterialButton btnSendOtp;
    private MaterialButton btnVerifyOtp;
    private MaterialButton btnResendOtp;
    private MaterialButton btnResetPassword;
    private ProgressBar pbLoading;

    private UserDao userDao;
    private OtpManager otpManager;
    private CountDownTimer otpTimer;
    private ActivityResultLauncher<String> permissionLauncher;

    private int currentStep = STEP_ACCOUNT;
    private User pendingUser;               // tài khoản đang đặt lại mật khẩu
    private boolean askedNotifPermission;   // chỉ xin quyền thông báo một lần

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_forgot_password);
        rootView = findViewById(android.R.id.content);

        tvSubtitle = findViewById(R.id.tvSubtitle);
        tvOtpTimer = findViewById(R.id.tvOtpTimer);
        layoutStepAccount = findViewById(R.id.layoutStepAccount);
        layoutStepOtp = findViewById(R.id.layoutStepOtp);
        layoutStepPassword = findViewById(R.id.layoutStepPassword);
        tilAccount = findViewById(R.id.tilAccount);
        edtAccount = findViewById(R.id.edtAccount);
        tilOtp = findViewById(R.id.tilOtp);
        edtOtp = findViewById(R.id.edtOtp);
        tilNewPassword = findViewById(R.id.tilNewPassword);
        edtNewPassword = findViewById(R.id.edtNewPassword);
        tilConfirmPassword = findViewById(R.id.tilConfirmPassword);
        edtConfirmPassword = findViewById(R.id.edtConfirmPassword);
        btnBack = findViewById(R.id.btnBack);
        btnSendOtp = findViewById(R.id.btnSendOtp);
        btnVerifyOtp = findViewById(R.id.btnVerifyOtp);
        btnResendOtp = findViewById(R.id.btnResendOtp);
        btnResetPassword = findViewById(R.id.btnResetPassword);
        pbLoading = findViewById(R.id.pbLoading);

        userDao = new UserDao(getApplicationContext());
        otpManager = new OtpManager(this);

        // Dù người dùng cho phép hay từ chối quyền thông báo, vẫn tiếp tục gửi OTP
        // (từ chối thì OTP hiện bằng dialog).
        permissionLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestPermission(),
                granted -> {
                    if (pendingUser != null) deliverOtp();
                });

        applyWindowInsets();
        setupInputs();
        setupClicks();
        showStep(STEP_ACCOUNT);
    }

    private void applyWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(rootView, (v, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
    }

    private void setupInputs() {
        clearErrorOnType(edtAccount, tilAccount);
        clearErrorOnType(edtOtp, tilOtp);
        clearErrorOnType(edtNewPassword, tilNewPassword);
        clearErrorOnType(edtConfirmPassword, tilConfirmPassword);

        edtAccount.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                requestOtp();
                return true;
            }
            return false;
        });
        edtOtp.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                verifyOtp();
                return true;
            }
            return false;
        });
        edtConfirmPassword.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                resetPassword();
                return true;
            }
            return false;
        });
    }

    private void setupClicks() {
        btnBack.setOnClickListener(v -> finish());
        btnSendOtp.setOnClickListener(v -> requestOtp());
        btnVerifyOtp.setOnClickListener(v -> verifyOtp());
        btnResendOtp.setOnClickListener(v -> deliverOtp());
        btnResetPassword.setOnClickListener(v -> resetPassword());
    }

    // ---------------- BƯỚC 1: TÌM TÀI KHOẢN ----------------

    private void requestOtp() {
        String account = textOf(edtAccount).trim();
        if (account.isEmpty()) {
            tilAccount.setError(getString(R.string.login_error_account_required));
            edtAccount.requestFocus();
            return;
        }

        hideKeyboard();
        setLoading(true);

        AppExecutors.io(() -> {
            User user = null;
            boolean failed = false;
            try {
                user = userDao.findByAccount(account);
            } catch (Exception e) {
                failed = true;
                Log.e(TAG, "Lỗi khi tìm tài khoản", e);
            }

            final User found = user;
            final boolean hasError = failed;
            AppExecutors.runOnUiSafe(this, () -> {
                setLoading(false);
                if (hasError) {
                    Snackbar.make(rootView, R.string.error_network,
                            Snackbar.LENGTH_LONG).show();
                } else if (found == null) {
                    tilAccount.setError(getString(R.string.forgot_error_not_found));
                } else if (found.getPassword() == null) {
                    // Tài khoản chỉ đăng nhập bằng Google, không có mật khẩu để đặt lại
                    tilAccount.setError(getString(R.string.forgot_error_google_account));
                } else {
                    pendingUser = found;
                    ensureNotificationPermissionThenSend();
                }
            });
        });
    }

    /** Android 13+: xin quyền thông báo một lần trước khi gửi OTP. */
    private void ensureNotificationPermissionThenSend() {
        boolean needPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(this,
                Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED;

        if (needPermission && !askedNotifPermission) {
            askedNotifPermission = true;
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
        } else {
            deliverOtp();
        }
    }

    // ---------------- BƯỚC 2: GỬI & XÁC MINH OTP ----------------

    /** Tạo OTP mới và gửi (dùng cho cả "Gửi mã" lần đầu lẫn "Gửi lại mã"). */
    private void deliverOtp() {
        String code = otpManager.generate();
        boolean sent = otpManager.sendNotification(code);

        edtOtp.setText("");
        tilOtp.setError(null);
        showStep(STEP_OTP);
        startOtpTimer();

        if (sent) {
            Snackbar.make(rootView, R.string.forgot_otp_sent_notification,
                    Snackbar.LENGTH_LONG).show();
        } else {
            // Không có quyền thông báo: hiện OTP bằng dialog để demo vẫn chạy được
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.forgot_otp_dialog_title)
                    .setMessage(getString(R.string.forgot_otp_dialog_message_format, code))
                    .setPositiveButton(R.string.action_ok, null)
                    .show();
        }
    }

    private void verifyOtp() {
        String input = textOf(edtOtp).trim();
        if (input.isEmpty()) {
            tilOtp.setError(getString(R.string.forgot_error_otp_required));
            edtOtp.requestFocus();
            return;
        }

        switch (otpManager.verify(input)) {
            case OK:
                stopOtpTimer();
                hideKeyboard();
                showStep(STEP_PASSWORD);
                break;
            case WRONG:
                tilOtp.setError(getString(R.string.forgot_error_otp_wrong_format,
                        otpManager.remainingAttempts()));
                break;
            case TOO_MANY_ATTEMPTS:
                tilOtp.setError(getString(R.string.forgot_error_otp_too_many));
                break;
            case EXPIRED:
            case NO_OTP:
            default:
                tilOtp.setError(getString(R.string.forgot_error_otp_expired));
                break;
        }
    }

    private void startOtpTimer() {
        stopOtpTimer();
        otpTimer = new CountDownTimer(otpManager.remainingMillis(), 1000) {
            @Override
            public void onTick(long millisUntilFinished) {
                long totalSec = millisUntilFinished / 1000;
                tvOtpTimer.setText(getString(R.string.forgot_timer_format,
                        totalSec / 60, totalSec % 60));
            }

            @Override
            public void onFinish() {
                tvOtpTimer.setText(R.string.forgot_timer_expired);
            }
        }.start();
    }

    private void stopOtpTimer() {
        if (otpTimer != null) {
            otpTimer.cancel();
            otpTimer = null;
        }
    }

    // ---------------- BƯỚC 3: ĐẶT MẬT KHẨU MỚI ----------------

    private void resetPassword() {
        if (pendingUser == null) return;

        String newPw = textOf(edtNewPassword);
        String confirm = textOf(edtConfirmPassword);

        boolean validLength = newPw.length() >= 6;
        boolean matches = newPw.equals(confirm);

        tilNewPassword.setError(validLength
                ? null : getString(R.string.error_password_too_short));
        tilConfirmPassword.setError((validLength && !matches)
                ? getString(R.string.error_password_not_match) : null);

        if (!validLength) {
            edtNewPassword.requestFocus();
            return;
        }
        if (!matches) {
            edtConfirmPassword.requestFocus();
            return;
        }

        hideKeyboard();
        setLoading(true);

        final int userId = pendingUser.getId();
        AppExecutors.io(() -> {
            int rows = 0;
            boolean failed = false;
            try {
                rows = userDao.resetPassword(userId, newPw);
            } catch (Exception e) {
                failed = true;
                Log.e(TAG, "Lỗi khi đặt lại mật khẩu", e);
            }

            final boolean success = !failed && rows > 0;
            AppExecutors.runOnUiSafe(this, () -> {
                setLoading(false);
                if (success) {
                    otpManager.cancelNotification();
                    Toast.makeText(this, R.string.forgot_reset_success,
                            Toast.LENGTH_LONG).show();
                    finish(); // quay về màn Đăng nhập
                } else {
                    Snackbar.make(rootView, R.string.forgot_reset_error,
                            Snackbar.LENGTH_LONG).show();
                }
            });
        });
    }

    // ---------------- TIỆN ÍCH ----------------

    /** Hiện đúng khối của bước hiện tại và đổi dòng mô tả. */
    private void showStep(int step) {
        currentStep = step;
        layoutStepAccount.setVisibility(step == STEP_ACCOUNT ? View.VISIBLE : View.GONE);
        layoutStepOtp.setVisibility(step == STEP_OTP ? View.VISIBLE : View.GONE);
        layoutStepPassword.setVisibility(step == STEP_PASSWORD ? View.VISIBLE : View.GONE);

        switch (step) {
            case STEP_OTP:
                tvSubtitle.setText(R.string.forgot_subtitle_otp);
                edtOtp.requestFocus();
                break;
            case STEP_PASSWORD:
                tvSubtitle.setText(R.string.forgot_subtitle_password);
                edtNewPassword.requestFocus();
                break;
            default:
                tvSubtitle.setText(R.string.forgot_subtitle_account);
                break;
        }
    }

    private void setLoading(boolean loading) {
        pbLoading.setVisibility(loading ? View.VISIBLE : View.GONE);
        boolean enabled = !loading;
        btnSendOtp.setEnabled(enabled);
        btnVerifyOtp.setEnabled(enabled);
        btnResendOtp.setEnabled(enabled);
        btnResetPassword.setEnabled(enabled);
        btnBack.setEnabled(enabled);
        edtAccount.setEnabled(enabled);
        edtNewPassword.setEnabled(enabled);
        edtConfirmPassword.setEnabled(enabled);
    }

    private void hideKeyboard() {
        InputMethodManager imm = getSystemService(InputMethodManager.class);
        if (imm != null) {
            imm.hideSoftInputFromWindow(rootView.getWindowToken(), 0);
        }
    }

    private String textOf(TextInputEditText edt) {
        return edt.getText() == null ? "" : edt.getText().toString();
    }

    private void clearErrorOnType(TextInputEditText edt, TextInputLayout til) {
        edt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) { }
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { til.setError(null); }
        });
    }

    @Override
    protected void onDestroy() {
        stopOtpTimer();
        super.onDestroy();
    }
}
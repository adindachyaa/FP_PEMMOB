package com.its.laporlens.activities;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.its.laporlens.R;
import com.its.laporlens.db.DbHelper;
import com.its.laporlens.utils.SessionManager;
import com.its.laporlens.utils.UiAnimHelper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

public class LoginActivity extends AppCompatActivity {

    private TextView tabMahasiswa, tabAdmin;
    private TextView txtLoginHeading, txtLoginSubheading, txtRegister;
    private View layoutAdminNotice;
    private TextInputLayout layoutNrp;
    private TextInputEditText editNrp, editPassword;
    private MaterialButton btnLogin;

    private DbHelper db;
    private SessionManager session;
    private boolean isAdminMode = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        session = new SessionManager(this);
        if (session.isLoggedIn()) {
            startActivity(new Intent(this, MainActivity.class));
            finish();
            return;
        }

        setContentView(R.layout.activity_login);

        db = new DbHelper(this);

        tabMahasiswa = findViewById(R.id.tabMahasiswa);
        tabAdmin = findViewById(R.id.tabAdmin);
        txtLoginHeading = findViewById(R.id.txtLoginHeading);
        txtLoginSubheading = findViewById(R.id.txtLoginSubheading);
        layoutNrp = findViewById(R.id.layoutNrp);
        editNrp = findViewById(R.id.editNrp);
        editPassword = findViewById(R.id.editPassword);
        btnLogin = findViewById(R.id.btnLogin);
        txtRegister = findViewById(R.id.txtRegister);
        layoutAdminNotice = findViewById(R.id.layoutAdminNotice);

        tabMahasiswa.setOnClickListener(v -> switchRoleMode(false));
        tabAdmin.setOnClickListener(v -> switchRoleMode(true));

        btnLogin.setOnClickListener(v -> performLogin());
        txtRegister.setOnClickListener(v -> startActivity(new Intent(this, RegisterActivity.class)));

        UiAnimHelper.attachHoverEffect(btnLogin);
        UiAnimHelper.animateEntrance(
                findViewById(R.id.imgLogo),
                findViewById(R.id.txtTitle),
                findViewById(R.id.txtSubtitle),
                findViewById(R.id.cardLogin)
        );
    }

    private void switchRoleMode(boolean adminMode) {
        if (this.isAdminMode == adminMode) return;
        this.isAdminMode = adminMode;

        editNrp.setError(null);
        editPassword.setError(null);

        if (adminMode) {
            tabAdmin.setBackgroundResource(R.drawable.bg_toggle_active);
            tabAdmin.setTextColor(ContextCompat.getColor(this, R.color.textOnPrimary));
            tabMahasiswa.setBackground(null);
            tabMahasiswa.setTextColor(ContextCompat.getColor(this, R.color.textSecondary));

            txtLoginHeading.setText("Masuk Akun Admin");
            txtLoginSubheading.setText("Gunakan ID Admin dan kata sandi pengelola");
            layoutNrp.setHint("ID Admin");
            btnLogin.setText("Masuk sebagai Admin");
            btnLogin.setBackgroundTintList(ContextCompat.getColorStateList(this, R.color.primary));

            txtRegister.setVisibility(View.GONE);
            layoutAdminNotice.setVisibility(View.VISIBLE);
        } else {
            tabMahasiswa.setBackgroundResource(R.drawable.bg_toggle_active);
            tabMahasiswa.setTextColor(ContextCompat.getColor(this, R.color.textOnPrimary));
            tabAdmin.setBackground(null);
            tabAdmin.setTextColor(ContextCompat.getColor(this, R.color.textSecondary));

            txtLoginHeading.setText("Masuk Akun Mahasiswa");
            txtLoginSubheading.setText("Gunakan NRP dan kata sandi akun mahasiswa Anda");
            layoutNrp.setHint("NRP Mahasiswa (min. 10 digit)");
            btnLogin.setText("Masuk sebagai Mahasiswa");
            btnLogin.setBackgroundTintList(ContextCompat.getColorStateList(this, R.color.accent));

            txtRegister.setVisibility(View.VISIBLE);
            layoutAdminNotice.setVisibility(View.GONE);
        }

        // Animasi transisi halus pada teks form saat ganti mode
        txtLoginHeading.setAlpha(0f);
        txtLoginHeading.animate().alpha(1f).setDuration(200).start();
        txtLoginSubheading.setAlpha(0f);
        txtLoginSubheading.animate().alpha(1f).setDuration(200).start();
    }

    private void performLogin() {
        String nrp = editNrp.getText() != null ? editNrp.getText().toString().trim() : "";
        String pwd = editPassword.getText() != null ? editPassword.getText().toString().trim() : "";

        if (nrp.length() < 10) {
            editNrp.setError(isAdminMode ? "ID Admin minimal 10 digit" : "NRP mahasiswa minimal 10 digit");
            editNrp.requestFocus();
            return;
        }
        if (pwd.isEmpty()) {
            editPassword.setError("Kata sandi wajib diisi");
            editPassword.requestFocus();
            return;
        }

        String hash = hashPassword(pwd);
        if (db.checkLogin(nrp, hash)) {
            String role = db.getUserRole(nrp);
            boolean accountIsAdmin = DbHelper.ROLE_ADMIN.equalsIgnoreCase(role);

            if (isAdminMode && !accountIsAdmin) {
                Toast.makeText(this, "Akun ini terdaftar sebagai Mahasiswa. Silakan masuk di tab Mahasiswa.", Toast.LENGTH_LONG).show();
                return;
            }
            if (!isAdminMode && accountIsAdmin) {
                Toast.makeText(this, "Akun ini adalah Admin. Silakan masuk di tab Admin.", Toast.LENGTH_LONG).show();
                return;
            }

            String[] details = db.getUserDetails(nrp);
            session.createLoginSession(nrp, details[0], details[1], role);
            String roleLabel = accountIsAdmin ? " (Admin)" : "";
            Toast.makeText(this, "Selamat datang, " + details[0] + roleLabel, Toast.LENGTH_SHORT).show();
            startActivity(new Intent(this, MainActivity.class));
            finish();
        } else {
            String msg = isAdminMode
                    ? "ID Admin atau kata sandi salah."
                    : "NRP atau kata sandi salah. Silakan daftar jika belum memiliki akun.";
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
        }
    }

    public static String hashPassword(String base) {
        if (base == null) return "";
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(base.getBytes(StandardCharsets.UTF_8));
            StringBuilder hexString = new StringBuilder();
            for (byte b : hash) {
                String hex = Integer.toHexString(0xff & b);
                if (hex.length() == 1) hexString.append('0');
                hexString.append(hex);
            }
            return hexString.toString();
        } catch (Exception ex) {
            throw new RuntimeException("Gagal mengenkripsi kata sandi", ex);
        }
    }
}

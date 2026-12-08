package com.its.laporlens.activities;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.textfield.TextInputEditText;
import com.its.laporlens.R;
import com.its.laporlens.db.DbHelper;
import com.its.laporlens.utils.SessionManager;
import com.its.laporlens.utils.UiAnimHelper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

public class LoginActivity extends AppCompatActivity {

    private TextInputEditText editNrp;
    private TextInputEditText editPassword;
    private DbHelper db;
    private SessionManager session;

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
        editNrp = findViewById(R.id.editNrp);
        editPassword = findViewById(R.id.editPassword);
        Button btnLogin = findViewById(R.id.btnLogin);
        TextView txtRegister = findViewById(R.id.txtRegister);

        btnLogin.setOnClickListener(v -> performLogin());
        txtRegister.setOnClickListener(v -> startActivity(new Intent(this, RegisterActivity.class)));

        UiAnimHelper.animateEntrance(
                findViewById(R.id.imgLogo),
                findViewById(R.id.txtTitle),
                findViewById(R.id.txtSubtitle),
                findViewById(R.id.cardLogin)
        );
    }

    private void performLogin() {
        String nrp = editNrp.getText() != null ? editNrp.getText().toString().trim() : "";
        String pwd = editPassword.getText() != null ? editPassword.getText().toString().trim() : "";

        if (nrp.length() < 10) {
            editNrp.setError("NRP mahasiswa minimal 10 digit");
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
            String[] details = db.getUserDetails(nrp);
            String role = db.getUserRole(nrp);
            session.createLoginSession(nrp, details[0], details[1], role);
            String roleLabel = "admin".equalsIgnoreCase(role) ? " (Admin)" : "";
            Toast.makeText(this, "Selamat datang, " + details[0] + roleLabel, Toast.LENGTH_SHORT).show();
            startActivity(new Intent(this, MainActivity.class));
            finish();
        } else {
            Toast.makeText(this, "NRP atau kata sandi salah. Silakan daftar jika belum memiliki akun.", Toast.LENGTH_LONG).show();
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

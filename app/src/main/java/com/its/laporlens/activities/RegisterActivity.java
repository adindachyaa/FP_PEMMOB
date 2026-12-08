package com.its.laporlens.activities;

import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.textfield.TextInputEditText;
import com.its.laporlens.R;
import com.its.laporlens.db.DbHelper;

public class RegisterActivity extends AppCompatActivity {

    private TextInputEditText editNama;
    private TextInputEditText editNrp;
    private TextInputEditText editPassword;
    private TextInputEditText editConfirmPassword;
    private Spinner spinnerDept;
    private DbHelper db;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_register);

        db = new DbHelper(this);
        editNama = findViewById(R.id.editNama);
        editNrp = findViewById(R.id.editNrp);
        editPassword = findViewById(R.id.editPassword);
        editConfirmPassword = findViewById(R.id.editConfirmPassword);
        spinnerDept = findViewById(R.id.spinnerDept);
        Button btnRegister = findViewById(R.id.btnRegister);
        ImageButton btnBack = findViewById(R.id.btnBackRegister);
        TextView txtBackToLogin = findViewById(R.id.txtBackToLogin);

        String[] depts = {
                "Teknik Informatika",
                "Sistem Informasi",
                "Teknik Elektro",
                "Teknik Komputer",
                "Teknologi Informasi",
                "Teknik Sipil",
                "Arsitektur",
                "Teknik Mesin",
                "Desain Produk",
                "Teknik Industri",
                "Statistika / Matematika",
                "Lainnya"
        };
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, depts);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerDept.setAdapter(adapter);

        btnBack.setOnClickListener(v -> finish());
        txtBackToLogin.setOnClickListener(v -> finish());
        btnRegister.setOnClickListener(v -> performRegister());
    }

    private void performRegister() {
        String nama = editNama.getText() != null ? editNama.getText().toString().trim() : "";
        String nrp = editNrp.getText() != null ? editNrp.getText().toString().trim() : "";
        String dept = spinnerDept.getSelectedItem() != null ? spinnerDept.getSelectedItem().toString() : "Lainnya";
        String pwd = editPassword.getText() != null ? editPassword.getText().toString().trim() : "";
        String cpwd = editConfirmPassword.getText() != null ? editConfirmPassword.getText().toString().trim() : "";

        if (nama.length() < 3) {
            editNama.setError("Nama lengkap minimal 3 karakter");
            editNama.requestFocus();
            return;
        }
        if (nrp.length() < 10) {
            editNrp.setError("NRP mahasiswa minimal 10 digit angka");
            editNrp.requestFocus();
            return;
        }
        if (pwd.length() < 6) {
            editPassword.setError("Kata sandi minimal 6 karakter");
            editPassword.requestFocus();
            return;
        }
        if (!pwd.equals(cpwd)) {
            editConfirmPassword.setError("Konfirmasi kata sandi tidak cocok");
            editConfirmPassword.requestFocus();
            return;
        }
        if (db.isNrpExists(nrp)) {
            editNrp.setError("NRP sudah terdaftar");
            editNrp.requestFocus();
            return;
        }

        String hash = LoginActivity.hashPassword(pwd);
        if (db.registerUser(nrp, nama, dept, hash)) {
            Toast.makeText(this, "Akun berhasil dibuat! Silakan masuk menggunakan NRP Anda.", Toast.LENGTH_SHORT).show();
            finish();
        } else {
            Toast.makeText(this, "Registrasi gagal. Periksa kembali data Anda.", Toast.LENGTH_SHORT).show();
        }
    }
}

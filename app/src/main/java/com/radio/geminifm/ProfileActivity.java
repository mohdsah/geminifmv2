package com.radio.geminifm;

import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

/** Profil pengguna: tukar nama, log keluar, padam akaun. */
public class ProfileActivity extends AppCompatActivity {

    private EditText nameInput;
    private TextView emailText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Auth.isLoggedIn(this)) {
            startActivity(new android.content.Intent(this, LoginActivity.class));
            finish();
            return;
        }
        setContentView(R.layout.activity_profile);
        Toolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        nameInput = findViewById(R.id.inputName);
        emailText = findViewById(R.id.emailText);
        nameInput.setText(Auth.name(this));
        emailText.setText(Auth.email(this));

        findViewById(R.id.saveNameBtn).setOnClickListener(v -> saveName());
        findViewById(R.id.logoutBtn).setOnClickListener(v -> logout());
        findViewById(R.id.deleteBtn).setOnClickListener(v -> confirmDelete());
    }

    private void saveName() {
        final String name = nameInput.getText().toString().trim();
        if (name.length() < 2) {
            Toast.makeText(this, R.string.auth_name_short, Toast.LENGTH_SHORT).show();
            return;
        }
        new androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Tukar nama?")
            .setMessage("Nama hanya boleh ditukar SEKALI selepas pendaftaran. Tukar kepada \"" + name + "\"?")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Tukar", (d, w) -> doSaveName(name))
            .show();
    }

    private void doSaveName(final String name) {
        new Thread(() -> {
            final Auth.Result r = Auth.updateName(this, name);
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (r.ok) {
                    Toast.makeText(this, R.string.auth_saved, Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, r.error, Toast.LENGTH_LONG).show();
                    if (!Auth.isLoggedIn(this)) finish();
                }
            });
        }).start();
    }

    private void logout() {
        new Thread(() -> {
            Auth.logout(this);
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                Toast.makeText(this, R.string.auth_logged_out, Toast.LENGTH_SHORT).show();
                finish();
            });
        }).start();
    }

    private void confirmDelete() {
        final EditText pw = new EditText(this);
        pw.setHint(R.string.auth_password_hint);
        pw.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        new AlertDialog.Builder(this)
                .setTitle(R.string.auth_delete_title)
                .setMessage(R.string.auth_delete_msg)
                .setView(pw)
                .setPositiveButton(R.string.auth_delete_confirm, (d, w) -> {
                    final String pass = pw.getText().toString();
                    new Thread(() -> {
                        final Auth.Result r = Auth.deleteAccount(this, pass);
                        runOnUiThread(() -> {
                            if (isDestroyed()) return;
                            if (r.ok) {
                                Toast.makeText(this, R.string.auth_deleted, Toast.LENGTH_LONG).show();
                                finish();
                            } else {
                                Toast.makeText(this, r.error, Toast.LENGTH_LONG).show();
                            }
                        });
                    }).start();
                })
                .setNegativeButton(R.string.auth_cancel, null)
                .show();
    }
}

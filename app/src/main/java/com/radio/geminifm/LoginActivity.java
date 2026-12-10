package com.radio.geminifm;

import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

/** Log masuk / daftar dalam satu skrin. */
public class LoginActivity extends AppCompatActivity {

    private boolean registerMode = false;
    private EditText nameInput, emailInput, passInput;
    private TextView errorText, toggleText, titleText;
    private Button submitBtn;
    private boolean busy = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);
        Toolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        nameInput = findViewById(R.id.inputName);
        emailInput = findViewById(R.id.inputEmail);
        passInput = findViewById(R.id.inputPassword);
        errorText = findViewById(R.id.errorText);
        toggleText = findViewById(R.id.toggleText);
        titleText = findViewById(R.id.titleText);
        submitBtn = findViewById(R.id.submitBtn);

        if (savedInstanceState != null) registerMode = savedInstanceState.getBoolean("register", false);
        applyMode();

        toggleText.setOnClickListener(v -> {
            registerMode = !registerMode;
            errorText.setVisibility(View.GONE);
            applyMode();
        });
        submitBtn.setOnClickListener(v -> submit());
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("register", registerMode);
    }

    private void applyMode() {
        nameInput.setVisibility(registerMode ? View.VISIBLE : View.GONE);
        titleText.setText(registerMode ? R.string.auth_register : R.string.auth_login);
        submitBtn.setText(registerMode ? R.string.auth_register : R.string.auth_login);
        toggleText.setText(registerMode ? R.string.auth_have_account : R.string.auth_no_account);
        passInput.setHint(registerMode ? R.string.auth_password_hint_new : R.string.auth_password_hint);
    }

    private void showError(String msg) {
        errorText.setText(msg);
        errorText.setVisibility(View.VISIBLE);
    }

    private void submit() {
        if (busy) return;
        final String name = nameInput.getText().toString().trim();
        final String email = emailInput.getText().toString().trim();
        final String pass = passInput.getText().toString();
        if (email.isEmpty() || pass.isEmpty() || (registerMode && name.isEmpty())) {
            showError(getString(R.string.auth_fill_all));
            return;
        }
        if (registerMode && pass.length() < 8) {
            showError(getString(R.string.auth_pass_short));
            return;
        }
        busy = true;
        errorText.setVisibility(View.GONE);
        submitBtn.setEnabled(false);
        submitBtn.setText(R.string.auth_wait);
        final boolean reg = registerMode;
        new Thread(() -> {
            final Auth.Result r = reg ? Auth.register(this, name, email, pass) : Auth.login(this, email, pass);
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                busy = false;
                submitBtn.setEnabled(true);
                applyMode();
                if (r.ok) {
                    setResult(RESULT_OK);
                    finish();
                } else {
                    showError(r.error);
                }
            });
        }).start();
    }
}

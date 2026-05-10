package com.example.neby;

import android.os.Bundle;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

public class UsernameSetupActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_username_setup);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.setupRoot), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left + v.getPaddingLeft(), systemBars.top + v.getPaddingTop(),
                    systemBars.right + v.getPaddingRight(), systemBars.bottom + v.getPaddingBottom());
            return insets;
        });

        if (UserPrefs.hasUsername(this)) {
            Toast.makeText(this, R.string.username_already_set, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        TextInputLayout inputLayout = findViewById(R.id.usernameInputLayout);
        TextInputEditText editUsername = findViewById(R.id.editUsername);
        MaterialButton buttonSubmit = findViewById(R.id.buttonSubmit);

        buttonSubmit.setOnClickListener(v -> {
            String username = "";
            if (editUsername.getText() != null) {
                username = editUsername.getText().toString().trim();
            }

            if (username.isEmpty()) {
                inputLayout.setError(getString(R.string.username_required));
                return;
            }

            inputLayout.setError(null);
            boolean saved = UserPrefs.saveUsernameAndUserId(this, username);

            if (saved) {
                Toast.makeText(this, R.string.username_saved, Toast.LENGTH_SHORT).show();
                finish();
            } else {
                Toast.makeText(this, R.string.username_already_set, Toast.LENGTH_SHORT).show();
                finish();
            }
        });
    }
}


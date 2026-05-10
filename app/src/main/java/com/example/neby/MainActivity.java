package com.example.neby;

import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.button.MaterialButton;

public class MainActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        setContentView(R.layout.activity_main);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        TextView textStatus = findViewById(R.id.textStatus);
        MaterialButton buttonNext = findViewById(R.id.buttonNext);

        boolean hasUsername = UserPrefs.hasUsername(this);
        if (hasUsername) {
            String username = UserPrefs.getUsername(this);
            textStatus.setText(getString(R.string.main_status_set, username));
            buttonNext.setText(R.string.continue_label);
        } else {
            textStatus.setText(R.string.main_status_not_set);
            buttonNext.setText(R.string.next);
        }

        buttonNext.setOnClickListener(v -> {
            if (UserPrefs.hasUsername(this)) {
                startActivity(new Intent(this, HomeScreen.class));
            } else {
                startActivity(new Intent(this, UsernameSetupActivity.class));
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();

        TextView textStatus = findViewById(R.id.textStatus);
        MaterialButton buttonNext = findViewById(R.id.buttonNext);
        if (UserPrefs.hasUsername(this)) {
            textStatus.setText(getString(R.string.main_status_set, UserPrefs.getUsername(this)));
            buttonNext.setText(R.string.continue_label);
        }
    }
}
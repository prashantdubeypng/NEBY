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

/**
 * This class is used to handle the MainActivity.xml file that , this logic
 * handle to redirect the user to correct page like if the user has not set there
 * username in the application , then it check userprefs.hasUsername method that tell is that user have any
 * set username if yes then redirect the user to the home screen and if No then redirect to the
 * setUsername page. for the redirection i am using the @buttonNext.setOnClickListener(v -> {
 *             if (UserPrefs.hasUsername(this)) {
 *                 startActivity(new Intent(this, HomeScreen.class));
 *             } else {
 *                 startActivity(new Intent(this, UsernameSetupActivity.class));
 *             }
 *         });
 *          if the username is not set then the button text is also different then if yes the username is set
 */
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
package com.loulef.dv;

import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

public class SplashActivity extends AppCompatActivity {

    private TextView status;
    private View retry;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_splash);
        status = findViewById(R.id.splashStatus);
        retry = findViewById(R.id.retryBtn);

        retry.setOnClickListener(v -> {
            retry.setVisibility(View.GONE);
            status.setText(R.string.splash_preparing);
            startEngine(false);
        });

        startEngine(false);
    }

    private void startEngine(boolean isRetry) {
        App.InitCallback callback = new App.InitCallback() {
            @Override
            public void onReady() {
                runOnUiThread(() -> {
                    startActivity(new android.content.Intent(SplashActivity.this, MainActivity.class));
                    finish();
                });
            }

            @Override
            public void onError(String message) {
                runOnUiThread(() -> {
                    status.setText(getString(R.string.splash_failed, message));
                    retry.setVisibility(View.VISIBLE);
                });
            }
        };
        if (isRetry) {
            App.retry(this, callback);
        } else {
            App.ensureInit(this, callback);
        }
    }
}

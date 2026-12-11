package com.loulef.dv;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.os.Bundle;
import android.view.View;
import android.view.animation.AnimationUtils;
import android.view.animation.LinearInterpolator;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

public class SplashActivity extends AppCompatActivity {

    private TextView status;
    private View retry;
    private ObjectAnimator breathe;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_splash);
        status = findViewById(R.id.splashStatus);
        retry = findViewById(R.id.retryBtn);

        View content = findViewById(android.R.id.content);
        content.startAnimation(AnimationUtils.loadAnimation(this, R.anim.fade_in));

        startBreathing(findViewById(R.id.logoBadge));

        retry.setOnClickListener(v -> {
            retry.setVisibility(View.GONE);
            status.setText(R.string.splash_preparing);
            startEngine(true);
        });

        startEngine(false);
    }

    /** Gentle scale loop, cancelled with the screen so it never runs in the background. */
    private void startBreathing(View logo) {
        PropertyValuesHolder scaleX = PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.045f);
        PropertyValuesHolder scaleY = PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.045f);
        breathe = ObjectAnimator.ofPropertyValuesHolder(logo, scaleX, scaleY);
        breathe.setDuration(1900);
        breathe.setRepeatCount(ValueAnimator.INFINITE);
        breathe.setRepeatMode(ValueAnimator.REVERSE);
        breathe.setInterpolator(new LinearInterpolator());
        breathe.start();
    }

    @Override
    protected void onDestroy() {
        if (breathe != null) {
            breathe.cancel();
            breathe = null;
        }
        super.onDestroy();
    }

    private void startEngine(boolean isRetry) {
        App.InitCallback callback = new App.InitCallback() {
            @Override
            public void onReady() {
                runOnUiThread(() -> {
                    startActivity(new android.content.Intent(SplashActivity.this, MainActivity.class));
                    overridePendingTransition(R.anim.screen_in, R.anim.screen_out);
                    finish();
                });
            }

            @Override
            public void onError(String message) {
                runOnUiThread(() -> {
                    status.setText(getString(R.string.splash_failed, message));
                    retry.setVisibility(View.VISIBLE);
                    retry.startAnimation(AnimationUtils.loadAnimation(SplashActivity.this, R.anim.screen_in));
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

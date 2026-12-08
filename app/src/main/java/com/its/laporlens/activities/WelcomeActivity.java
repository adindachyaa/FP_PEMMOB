package com.its.laporlens.activities;

import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.button.MaterialButton;
import com.its.laporlens.R;
import com.its.laporlens.utils.SessionManager;
import com.its.laporlens.utils.UiAnimHelper;

public class WelcomeActivity extends AppCompatActivity {

    private SessionManager session;
    private ObjectAnimator outerSpinAnim;
    private AnimatorSet innerBreathAnim;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_welcome);

        session = new SessionManager(this);

        View topBadge = findViewById(R.id.txtCoverTopBadge);
        View ringOuter = findViewById(R.id.viewRingOuter);
        View ringInner = findViewById(R.id.viewRingInner);
        View imgLogo = findViewById(R.id.imgCoverLogo);
        View txtTitle = findViewById(R.id.txtCoverTitle);
        View accentLine = findViewById(R.id.viewAccentLine);
        View txtSlogan = findViewById(R.id.txtCoverSlogan);
        View featurePills = findViewById(R.id.layoutFeaturePills);
        View cardCta = findViewById(R.id.cardWelcomeCta);
        MaterialButton btnStart = findViewById(R.id.btnStartCover);

        UiAnimHelper.attachHoverEffect(btnStart);

        btnStart.setOnClickListener(v -> {
            Class<?> nextScreen = session.isLoggedIn() ? MainActivity.class : LoginActivity.class;
            startActivity(new Intent(WelcomeActivity.this, nextScreen));
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
            finish();
        });

        runCoverAnimations(topBadge, ringOuter, ringInner, imgLogo, txtTitle, accentLine, txtSlogan, featurePills, cardCta);
    }

    private void runCoverAnimations(
            View topBadge,
            View ringOuter,
            View ringInner,
            View imgLogo,
            View txtTitle,
            View accentLine,
            View txtSlogan,
            View featurePills,
            View cardCta
    ) {
        // 1. Logo spring pop-in
        imgLogo.setScaleX(0.55f);
        imgLogo.setScaleY(0.55f);
        imgLogo.setAlpha(0f);
        imgLogo.animate()
                .scaleX(1f)
                .scaleY(1f)
                .alpha(1f)
                .setStartDelay(120)
                .setDuration(520)
                .setInterpolator(new OvershootInterpolator(1.35f))
                .start();

        // 2. Rings fade in + continuous ambient motion
        ringOuter.setAlpha(0f);
        ringOuter.setScaleX(0.75f);
        ringOuter.setScaleY(0.75f);
        ringOuter.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(600)
                .setInterpolator(new DecelerateInterpolator())
                .start();

        outerSpinAnim = ObjectAnimator.ofFloat(ringOuter, View.ROTATION, 0f, 360f);
        outerSpinAnim.setDuration(26000L);
        outerSpinAnim.setRepeatCount(ValueAnimator.INFINITE);
        outerSpinAnim.setInterpolator(new LinearInterpolator());
        outerSpinAnim.start();

        ObjectAnimator breathX = ObjectAnimator.ofFloat(ringInner, View.SCALE_X, 0.94f, 1.07f);
        ObjectAnimator breathY = ObjectAnimator.ofFloat(ringInner, View.SCALE_Y, 0.94f, 1.07f);
        ObjectAnimator breathAlpha = ObjectAnimator.ofFloat(ringInner, View.ALPHA, 0.55f, 1.0f);
        breathX.setRepeatCount(ValueAnimator.INFINITE);
        breathX.setRepeatMode(ValueAnimator.REVERSE);
        breathY.setRepeatCount(ValueAnimator.INFINITE);
        breathY.setRepeatMode(ValueAnimator.REVERSE);
        breathAlpha.setRepeatCount(ValueAnimator.INFINITE);
        breathAlpha.setRepeatMode(ValueAnimator.REVERSE);

        innerBreathAnim = new AnimatorSet();
        innerBreathAnim.playTogether(breathX, breathY, breathAlpha);
        innerBreathAnim.setDuration(2200L);
        innerBreathAnim.setInterpolator(new AccelerateDecelerateInterpolator());
        innerBreathAnim.start();

        // 3. Staggered entrance for text, pills, and CTA card
        UiAnimHelper.animateEntrance(topBadge, txtTitle, accentLine, txtSlogan, featurePills, cardCta);
    }

    @Override
    protected void onDestroy() {
        if (outerSpinAnim != null) outerSpinAnim.cancel();
        if (innerBreathAnim != null) innerBreathAnim.cancel();
        super.onDestroy();
    }
}

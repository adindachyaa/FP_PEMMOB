package com.its.laporlens.activities;

import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.its.laporlens.R;
import com.its.laporlens.utils.SessionManager;
import com.its.laporlens.utils.UiAnimHelper;

/**
 * Halaman Cover Editorial Putih Bersih LaporLens dengan:
 * - Animasi Camera Autofocus Viewfinder mengelilingi logo asli
 * - Levitasi halus pada logo + tap-to-refocus interaktif
 * - Underline sweep, arrow nudge, dan glossy sheen pada CTA bertone warna logo
 */
public class WelcomeActivity extends AppCompatActivity {

    private SessionManager session;
    private ObjectAnimator logoFloatAnim;
    private AnimatorSet haloBreathAnim;
    private ObjectAnimator arrowNudgeAnim;
    private ObjectAnimator dotPulseAnim;
    private ObjectAnimator sheenSweepAnim;

    private View imgViewfinder;
    private View cardCoverLogo;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Status bar putih bersih dengan ikon gelap agar menyatu dengan cover putih
        getWindow().setStatusBarColor(Color.WHITE);
        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (controller != null) {
            controller.setAppearanceLightStatusBars(true);
        }

        setContentView(R.layout.activity_welcome);

        session = new SessionManager(this);

        View topMark = findViewById(R.id.layoutTopMark);
        View liveDot = findViewById(R.id.viewLiveDot);
        View logoHero = findViewById(R.id.layoutLogoHero);
        View logoHalo = findViewById(R.id.viewLogoHalo);
        imgViewfinder = findViewById(R.id.imgViewfinder);
        cardCoverLogo = findViewById(R.id.cardCoverLogo);
        View wordmark = findViewById(R.id.layoutBrandWordmark);
        View accentLine = findViewById(R.id.viewAccentLine);
        View txtSlogan = findViewById(R.id.txtCoverSlogan);
        View layoutBottomCta = findViewById(R.id.layoutBottomCta);
        View btnStart = findViewById(R.id.btnStartCover);
        View txtArrow = findViewById(R.id.txtCtaArrow);
        View viewSheen = findViewById(R.id.viewCtaSheen);

        UiAnimHelper.attachHoverEffect(btnStart);

        // Easter egg interaktif: ketuk logo untuk memutar ulang animasi Camera Autofocus!
        logoHero.setOnClickListener(v -> playAutofocusSnap());

        btnStart.setOnClickListener(v -> {
            Class<?> nextScreen = session.isLoggedIn() ? MainActivity.class : LoginActivity.class;
            startActivity(new Intent(WelcomeActivity.this, nextScreen));
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
            finish();
        });

        runEditorialCoverAnimations(
                topMark, liveDot, logoHalo, wordmark, accentLine, txtSlogan, layoutBottomCta, txtArrow, viewSheen
        );
    }

    private void runEditorialCoverAnimations(
            View topMark,
            View liveDot,
            View logoHalo,
            View wordmark,
            View accentLine,
            View txtSlogan,
            View layoutBottomCta,
            View txtArrow,
            View viewSheen
    ) {
        // 1. Logo muncul dengan efek spring mulus
        cardCoverLogo.setScaleX(0.62f);
        cardCoverLogo.setScaleY(0.62f);
        cardCoverLogo.setAlpha(0f);
        cardCoverLogo.animate()
                .scaleX(1f)
                .scaleY(1f)
                .alpha(1f)
                .setStartDelay(100)
                .setDuration(560)
                .setInterpolator(new OvershootInterpolator(1.25f))
                .withEndAction(this::startAmbientLogoFloat)
                .start();

        // 2. Viewfinder corners mengunci fokus (autofocus lock-in dari lebar -> pas ke logo)
        imgViewfinder.setScaleX(1.34f);
        imgViewfinder.setScaleY(1.34f);
        imgViewfinder.setAlpha(0f);
        imgViewfinder.animate()
                .scaleX(1f)
                .scaleY(1f)
                .alpha(1f)
                .setStartDelay(220)
                .setDuration(520)
                .setInterpolator(new OvershootInterpolator(1.1f))
                .start();

        // 3. Soft aqua halo breathing pelan di belakang logo
        ObjectAnimator haloX = ObjectAnimator.ofFloat(logoHalo, View.SCALE_X, 0.92f, 1.12f);
        ObjectAnimator haloY = ObjectAnimator.ofFloat(logoHalo, View.SCALE_Y, 0.92f, 1.12f);
        ObjectAnimator haloAlpha = ObjectAnimator.ofFloat(logoHalo, View.ALPHA, 0.55f, 1.0f);
        haloX.setRepeatCount(ValueAnimator.INFINITE);
        haloX.setRepeatMode(ValueAnimator.REVERSE);
        haloY.setRepeatCount(ValueAnimator.INFINITE);
        haloY.setRepeatMode(ValueAnimator.REVERSE);
        haloAlpha.setRepeatCount(ValueAnimator.INFINITE);
        haloAlpha.setRepeatMode(ValueAnimator.REVERSE);
        haloBreathAnim = new AnimatorSet();
        haloBreathAnim.playTogether(haloX, haloY, haloAlpha);
        haloBreathAnim.setDuration(2600L);
        haloBreathAnim.setInterpolator(new AccelerateDecelerateInterpolator());
        haloBreathAnim.start();

        // 4. Staggered reveal untuk header, wordmark, slogan, dan tombol CTA
        UiAnimHelper.animateEntrance(topMark, wordmark, txtSlogan, layoutBottomCta);

        // 5. Garis aksen warna logo meluncur dari tengah (scaleX 0 -> 1)
        accentLine.setScaleX(0f);
        accentLine.setAlpha(0f);
        accentLine.animate()
                .scaleX(1f)
                .alpha(1f)
                .setStartDelay(340)
                .setDuration(460)
                .setInterpolator(new DecelerateInterpolator(1.8f))
                .start();

        // 6. Titik indikator atas berkedip lembut
        dotPulseAnim = ObjectAnimator.ofFloat(liveDot, View.ALPHA, 0.35f, 1f);
        dotPulseAnim.setDuration(1400L);
        dotPulseAnim.setRepeatCount(ValueAnimator.INFINITE);
        dotPulseAnim.setRepeatMode(ValueAnimator.REVERSE);
        dotPulseAnim.start();

        // 7. Panah kanan di tombol CTA bergerak lembut mengajak klik
        arrowNudgeAnim = ObjectAnimator.ofFloat(txtArrow, View.TRANSLATION_X, -2f, 5f);
        arrowNudgeAnim.setDuration(900L);
        arrowNudgeAnim.setRepeatCount(ValueAnimator.INFINITE);
        arrowNudgeAnim.setRepeatMode(ValueAnimator.REVERSE);
        arrowNudgeAnim.setInterpolator(new AccelerateDecelerateInterpolator());
        arrowNudgeAnim.start();

        // 8. Kilau halus (metallic sheen) melintasi tombol CTA bertone logo
        viewSheen.post(() -> {
            float parentWidth = ((View) viewSheen.getParent()).getWidth();
            sheenSweepAnim = ObjectAnimator.ofFloat(viewSheen, View.TRANSLATION_X, -140f, parentWidth + 140f);
            sheenSweepAnim.setDuration(1900L);
            sheenSweepAnim.setStartDelay(1200L);
            sheenSweepAnim.setRepeatCount(ValueAnimator.INFINITE);
            sheenSweepAnim.setRepeatMode(ValueAnimator.RESTART);
            sheenSweepAnim.setInterpolator(new AccelerateDecelerateInterpolator());
            sheenSweepAnim.start();
        });
    }

    private void startAmbientLogoFloat() {
        logoFloatAnim = ObjectAnimator.ofFloat(cardCoverLogo, View.TRANSLATION_Y, -7f, 7f);
        logoFloatAnim.setDuration(2400L);
        logoFloatAnim.setRepeatCount(ValueAnimator.INFINITE);
        logoFloatAnim.setRepeatMode(ValueAnimator.REVERSE);
        logoFloatAnim.setInterpolator(new AccelerateDecelerateInterpolator());
        logoFloatAnim.start();
    }

    private void playAutofocusSnap() {
        imgViewfinder.animate().cancel();
        imgViewfinder.setScaleX(1.22f);
        imgViewfinder.setScaleY(1.22f);
        imgViewfinder.animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(320)
                .setInterpolator(new OvershootInterpolator(1.4f))
                .start();

        cardCoverLogo.animate()
                .scaleX(0.94f)
                .scaleY(0.94f)
                .setDuration(110)
                .withEndAction(() -> cardCoverLogo.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(220)
                        .setInterpolator(new OvershootInterpolator(1.5f))
                        .start())
                .start();
    }

    @Override
    protected void onDestroy() {
        if (logoFloatAnim != null) logoFloatAnim.cancel();
        if (haloBreathAnim != null) haloBreathAnim.cancel();
        if (arrowNudgeAnim != null) arrowNudgeAnim.cancel();
        if (dotPulseAnim != null) dotPulseAnim.cancel();
        if (sheenSweepAnim != null) sheenSweepAnim.cancel();
        super.onDestroy();
    }
}

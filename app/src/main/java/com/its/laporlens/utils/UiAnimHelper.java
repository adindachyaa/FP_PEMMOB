package com.its.laporlens.utils;

import android.animation.ValueAnimator;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.Animation;
import android.view.animation.AnimationUtils;
import android.view.animation.DecelerateInterpolator;
import android.widget.TextView;

import com.its.laporlens.R;

/**
 * Helper animasi UI modern: efek hover/press halus, entrance berurutan (staggered),
 * counter angka animasi, dan efek pulse untuk indikator aktif (sensor/mic).
 */
public class UiAnimHelper {

    /**
     * Pasang efek hover & press halus (scale + elevasi) pada View dinamis seperti chip/kartu.
     */
    public static void attachHoverEffect(View view) {
        if (view == null) return;

        view.setOnHoverListener((v, event) -> {
            switch (event.getAction()) {
                case MotionEvent.ACTION_HOVER_ENTER:
                    v.animate()
                            .scaleX(1.045f)
                            .scaleY(1.045f)
                            .translationZ(8f)
                            .setDuration(140)
                            .setInterpolator(new DecelerateInterpolator())
                            .start();
                    break;
                case MotionEvent.ACTION_HOVER_EXIT:
                    v.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .translationZ(0f)
                            .setDuration(150)
                            .setInterpolator(new DecelerateInterpolator())
                            .start();
                    break;
            }
            return false;
        });

        view.setOnTouchListener((v, event) -> {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    v.animate()
                            .scaleX(0.95f)
                            .scaleY(0.95f)
                            .setDuration(80)
                            .start();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .setDuration(130)
                            .setInterpolator(new DecelerateInterpolator())
                            .start();
                    break;
            }
            return false;
        });
    }

    /**
     * Animasi masuk berurutan (fade + slide up halus) untuk elemen layar.
     */
    public static void animateEntrance(View... views) {
        if (views == null) return;
        for (int i = 0; i < views.length; i++) {
            View v = views[i];
            if (v == null) continue;
            v.setAlpha(0f);
            v.setTranslationY(26f);
            v.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay(i * 55L)
                    .setDuration(320)
                    .setInterpolator(new DecelerateInterpolator(1.6f))
                    .start();
        }
    }

    /**
     * Animasi naik/turun angka statistik secara halus (misal 0 -> 12).
     */
    public static void animateCounter(TextView textView, int targetValue) {
        if (textView == null) return;
        int startValue = 0;
        try {
            String cur = textView.getText() != null ? textView.getText().toString().trim() : "";
            if (!cur.isEmpty()) startValue = Integer.parseInt(cur);
        } catch (NumberFormatException ignored) {
            startValue = 0;
        }
        if (startValue == targetValue) {
            textView.setText(String.valueOf(targetValue));
            return;
        }
        ValueAnimator animator = ValueAnimator.ofInt(startValue, targetValue);
        animator.setDuration(380);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(a -> textView.setText(String.valueOf(a.getAnimatedValue())));
        animator.start();
    }

    public static void startPulse(View view) {
        if (view == null) return;
        Animation pulse = AnimationUtils.loadAnimation(view.getContext(), R.anim.pulse_glow);
        view.startAnimation(pulse);
    }

    public static void stopPulse(View view) {
        if (view == null) return;
        view.clearAnimation();
        view.setScaleX(1f);
        view.setScaleY(1f);
        view.setAlpha(1f);
    }
}

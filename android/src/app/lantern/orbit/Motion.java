package app.lantern.orbit;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.StateListAnimator;
import android.animation.ValueAnimator;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

final class Motion {
    private Motion() {}

    static void press(View view) {
        StateListAnimator states = new StateListAnimator();
        states.addState(new int[]{android.R.attr.state_pressed, android.R.attr.state_enabled},
                scale(view, .97f, 80));
        states.addState(new int[]{}, scale(view, 1f, 130));
        view.setStateListAnimator(states);
    }

    private static ObjectAnimator scale(View view, float target, long duration) {
        ObjectAnimator animator = ObjectAnimator.ofPropertyValuesHolder(view,
                PropertyValuesHolder.ofFloat(View.SCALE_X, target),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, target));
        animator.setDuration(duration);
        return animator;
    }

    static void enter(View view, float offset, boolean vertical) {
        view.animate().cancel();
        view.setAlpha(1f);
        view.setTranslationX(0f);
        view.setTranslationY(0f);
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        view.setAlpha(.5f);
        if (vertical) view.setTranslationY(offset);
        else view.setTranslationX(offset);
        view.animate().alpha(1f).translationX(0f).translationY(0f)
                .setDuration(180).setInterpolator(new DecelerateInterpolator()).start();
    }

    static void cascade(android.view.ViewGroup page) {
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        int position = 0;
        for (int i=1; i<page.getChildCount() && position<6; i++) {
            View child=page.getChildAt(i);
            if (child instanceof android.widget.Space) continue;
            child.setAlpha(.15f);
            child.setTranslationY(18*child.getResources().getDisplayMetrics().density);
            child.animate().alpha(1).translationY(0).setStartDelay(26L*position++)
                .setDuration(310).setInterpolator(new DecelerateInterpolator(2))
                .withEndAction(()->child.animate().setStartDelay(0)).start();
        }
    }

    static void confirm(View view) {
        if (!ValueAnimator.areAnimatorsEnabled()) return;
        view.animate().cancel();
        view.setScaleX(.97f);
        view.setScaleY(.97f);
        view.animate().scaleX(1f).scaleY(1f).setDuration(180)
                .setInterpolator(new DecelerateInterpolator()).start();
    }
}

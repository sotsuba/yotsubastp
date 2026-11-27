package io.github.sotsuba.yotsubastp.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.drawable.Animatable
import android.os.Build
import android.provider.Settings
import android.view.View
import android.widget.ImageView

/**
 * Plays the mascot's animated drawable only while its view is on screen (M2.24). Nothing runs when the user turned
 * animations off in the system settings: the drawable then shows its still pose.
 */
object MascotMotion {

    /** Call once per view, e.g. when a view holder is created. */
    fun attach(view: ImageView) {
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = start(view)
            override fun onViewDetachedFromWindow(v: View) = stop(view)
        })
        if (view.isAttachedToWindow) start(view)
    }

    /** Swaps the pose (e.g. waiting → waving at the turn) and plays it if the view is on screen. */
    fun show(view: ImageView, drawableRes: Int) {
        (view.drawable as? Animatable)?.stop()
        view.setImageResource(drawableRes)
        if (view.isAttachedToWindow) start(view)
    }

    private fun start(view: ImageView) {
        val motion = view.drawable as? Animatable ?: return
        if (!motion.isRunning && animationsEnabled(view.context)) motion.start()
    }

    private fun stop(view: ImageView) {
        (view.drawable as? Animatable)?.stop()
    }

    private fun animationsEnabled(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ValueAnimator.areAnimatorsEnabled()
        } else {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
        }
}

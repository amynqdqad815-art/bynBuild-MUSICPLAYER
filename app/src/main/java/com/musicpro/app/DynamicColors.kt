package com.musicpro.app

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.View
import android.widget.ImageButton
import android.widget.SeekBar
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import com.google.android.material.card.MaterialCardView

object DynamicColors {
    private data class Scheme(val primary: Int, val secondary: Int, val accent: Int)

    private val fallback = Scheme(0xFF282828.toInt(), 0xFF181818.toInt(), 0xFFE8D9A8.toInt())
    private val cache = HashMap<Uri, Scheme>()
    private var current = fallback
    private var wanted: Uri? = null
    private var animator: ValueAnimator? = null

    @JvmStatic
    fun apply(activity: Activity, art: Uri) {
        wanted = art
        cache[art]?.let { animate(activity, it); return }
        Glide.with(activity).asBitmap().load(art).into(object : CustomTarget<Bitmap>(160, 160) {
            override fun onResourceReady(bitmap: Bitmap, transition: Transition<in Bitmap>?) {
                // Copy first: Glide may recycle its bitmap while Palette works in the background
                val copy = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                Palette.from(copy).generate { palette ->
                    val scheme = palette?.let { build(it) } ?: fallback
                    cache[art] = scheme
                    if (wanted == art && !activity.isDestroyed) animate(activity, scheme)
                }
            }

            override fun onLoadFailed(errorDrawable: Drawable?) {
                if (wanted == art) animate(activity, fallback)
            }

            override fun onLoadCleared(placeholder: Drawable?) {}
        })
    }

    private fun build(p: Palette): Scheme {
        val main = p.getVibrantColor(p.getDominantColor(fallback.primary))
        val second = p.getMutedColor(main)
        val light = p.getLightVibrantColor(main)
        return Scheme(
            ColorUtils.blendARGB(main, Color.BLACK, 0.55f),
            ColorUtils.blendARGB(second, Color.BLACK, 0.75f),
            ColorUtils.blendARGB(light, Color.WHITE, 0.45f)
        )
    }

    private fun animate(activity: Activity, target: Scheme) {
        animator?.cancel()
        val from = current
        val mix = ArgbEvaluator()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 450
            addUpdateListener {
                val f = it.animatedValue as Float
                fun step(a: Int, b: Int) = mix.evaluate(f, a, b) as Int
                current = Scheme(
                    step(from.primary, target.primary),
                    step(from.secondary, target.secondary),
                    step(from.accent, target.accent)
                )
                paint(activity, current)
            }
            start()
        }
    }

    private fun paint(a: Activity, s: Scheme) {
        a.findViewById<View>(R.id.playerPage).background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(s.primary, s.secondary, 0xFF101010.toInt())
        )
        a.findViewById<MaterialCardView>(R.id.mini).setCardBackgroundColor(s.secondary)
        val accent = ColorStateList.valueOf(s.accent)
        for (id in intArrayOf(R.id.seek, R.id.volume)) {
            a.findViewById<SeekBar>(id).apply {
                progressTintList = accent
                thumbTintList = accent
            }
        }
        a.findViewById<ImageButton>(R.id.playBtn).backgroundTintList = accent
        for (id in intArrayOf(R.id.prev, R.id.next, R.id.miniPlay, R.id.miniPrev, R.id.miniNext, R.id.close)) {
            a.findViewById<ImageButton>(id).imageTintList = accent
        }
    }
}

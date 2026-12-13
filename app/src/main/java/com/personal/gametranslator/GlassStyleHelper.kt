package com.personal.gametranslator

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.graphics.Typeface
import android.view.View
import android.widget.TextView

object GlassStyleHelper {

    const val THEME_DARK = "dark"
    const val THEME_WHITE = "white"
    const val THEME_BLUE = "blue"

    fun buildGlassBackground(
        theme: String,
        opacityPercent: Int,
        isEditing: Boolean,
        density: Float
    ): GradientDrawable {
        val alpha = ((opacityPercent.coerceIn(10, 100) / 100f) * 255).toInt()

        val (startColor, endColor, strokeColor) = when (theme) {
            THEME_WHITE -> Triple(
                Color.argb(alpha, 248, 250, 252),
                Color.argb((alpha * 0.88f).toInt(), 226, 232, 240),
                if (isEditing) Color.parseColor("#FF0284C7") else Color.argb(210, 255, 255, 255)
            )
            THEME_BLUE -> Triple(
                Color.argb(alpha, 11, 31, 58),
                Color.argb((alpha * 0.92f).toInt(), 21, 50, 91),
                if (isEditing) Color.parseColor("#FF38BDF8") else Color.argb(140, 186, 230, 253)
            )
            else -> Triple(
                Color.argb(alpha, 15, 23, 42),
                Color.argb((alpha * 0.92f).toInt(), 30, 41, 59),
                if (isEditing) Color.parseColor("#FF38BDF8") else Color.argb(120, 255, 255, 255)
            )
        }

        val strokeWidthPx = ((if (isEditing) 2.2f else 1.2f) * density).toInt().coerceAtLeast(1)
        return GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(startColor, endColor)).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 18f * density
            setStroke(strokeWidthPx, strokeColor)
        }
    }

    fun buildTopHighlight(theme: String, density: Float): GradientDrawable {
        val topAlpha = if (theme == THEME_WHITE) 110 else 48
        val start = Color.argb(topAlpha, 255, 255, 255)
        val end = Color.argb(0, 255, 255, 255)
        val r = 18f * density
        return GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(start, end)).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        }
    }

    fun applyTextStyling(
        tv: TextView,
        textColorHex: String,
        fontSizeSp: Float,
        enableShadow: Boolean
    ) {
        val color = runCatching { Color.parseColor(textColorHex) }.getOrDefault(Color.WHITE)
        tv.setTextColor(color)
        tv.textSize = fontSizeSp
        if (enableShadow) {
            val shadowColor = if (isLightColor(color)) Color.argb(180, 0, 0, 0) else Color.argb(120, 255, 255, 255)
            tv.setShadowLayer(3f, 1f, 1f, shadowColor)
        } else {
            tv.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
        }
    }

    fun formatColoredDialogue(
        speaker: String?,
        translatedBody: String,
        knownNames: Set<String>,
        speakerColorHex: String, highlightHex:String = speakerColorHex
    ): CharSequence {
        val highlightColor = runCatching { Color.parseColor(speakerColorHex) }
            .getOrDefault(Color.parseColor("#4FC3F7"))

        val fullText = if (!speaker.isNullOrBlank()) {
            "$speaker ။ ။ $translatedBody"
        } else {
            translatedBody
        }

        val ssb = SpannableStringBuilder(fullText)

        if (!speaker.isNullOrBlank()) {
            ssb.setSpan(
                ForegroundColorSpan(highlightColor),
                0,
                speaker.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            ssb.setSpan(
                StyleSpan(Typeface.BOLD),
                0,
                speaker.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }

        val startOffset = if (!speaker.isNullOrBlank()) speaker.length + 5 else 0
        if (knownNames.isNotEmpty() && startOffset < fullText.length) {
            val sortedNames = knownNames.filter { it.length >= 2 }.sortedByDescending { it.length }
            for (name in sortedNames) {
                val regex = Regex("(?<![A-Za-z0-9_])${Regex.escape(name)}(?![A-Za-z0-9_])", RegexOption.IGNORE_CASE)
                regex.findAll(fullText, startOffset).forEach { match ->
                    ssb.setSpan(
                        ForegroundColorSpan(Color.parseColor(highlightHex)),
                        match.range.first,
                        match.range.last + 1,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                    ssb.setSpan(
                        StyleSpan(Typeface.BOLD),
                        match.range.first,
                        match.range.last + 1,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                }
            }
        }

        return ssb
    }

    fun applyPreviewStyle(
        context: Context,
        container: View,
        highlightView: View?,
        tv: TextView,
        theme: String,
        opacity: Int,
        textColorHex: String,
        speakerColorHex: String,
        fontSizeSp: Float,
        enableShadow: Boolean
    ) {
        val density = context.resources.displayMetrics.density
        container.background = buildGlassBackground(theme, opacity, isEditing = false, density = density)
        highlightView?.background = buildTopHighlight(theme, density)
        applyTextStyling(tv, textColorHex, fontSizeSp, enableShadow)
        tv.text = formatColoredDialogue(
            speaker = "KO Kyaw",
            translatedBody = "နေကောင်းလား Sky! ဒီနေ့ အပြင်ထွက်ကြမလား။",
            knownNames = setOf("KO Kyaw", "Sky"),
            speakerColorHex = speakerColorHex, highlightHex = context.getSharedPreferences("translator_prefs",0).getString("highlight","#60F5DD")!!
        )
    }

    private fun isLightColor(color: Int): Boolean {
        val luminance = (0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)) / 255.0
        return luminance > 0.5
    }
}

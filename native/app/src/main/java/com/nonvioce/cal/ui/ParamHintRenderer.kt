package com.nonvioce.cal.ui

import android.graphics.Typeface
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import com.nonvioce.cal.parity.ParamHint

/**
 * 批次 47：把 [ParamHint] 渲染成带样式的提示文本。
 * 当前参数加粗 + 强调色；E-Ink 下再加下划线（黑白也能分清当前参数）。
 */
fun buildParamHintSpannable(
    hint: ParamHint,
    activeColor: Int,
    eInk: Boolean,
): CharSequence {
    val sb = SpannableStringBuilder()
    fun emphasize(start: Int, end: Int) {
        if (end <= start) return
        sb.setSpan(
            StyleSpan(Typeface.BOLD),
            start,
            end,
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
        )
        sb.setSpan(
            ForegroundColorSpan(activeColor),
            start,
            end,
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
        )
        if (eInk) {
            sb.setSpan(UnderlineSpan(), start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    sb.append(hint.functionName).append("(")
    hint.params.forEachIndexed { i, p ->
        if (i > 0) sb.append(", ")
        val start = sb.length
        sb.append(p)
        if (i == hint.activeIndex) emphasize(start, sb.length)
    }
    sb.append(")")
    sb.append("　← 第 ${hint.activeIndex + 1} 个参数 ")
    val activeStart = sb.length
    sb.append(hint.activeParam)
    emphasize(activeStart, sb.length)
    if (hint.example.isNotEmpty()) {
        sb.append("　例: ").append(hint.example)
    }
    return sb
}

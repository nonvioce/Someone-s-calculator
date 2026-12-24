package com.nonvioce.cal.ui

import android.content.Context
import android.graphics.Color
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import androidx.core.content.ContextCompat
import com.nonvioce.cal.AppSettings
import com.nonvioce.cal.AppTheme
import com.nonvioce.cal.parity.MathColors

/**
 * 批次 79（插件 API 2）：宿主给插件暴露的公式渲染实现。
 *
 * 复用宿主 [TexView]：不缩字号、超宽由外层 [HorizontalScrollView] 横向滚动、
 * TeX 解析失败由 TexView 自己退回 [plainText]；配色跟宿主 MD3 / E-Ink 主题一致。
 * 插件只通过 `PluginHost.createFormulaView(...)` 拿 `View`，不直接引用本类。
 */
object MathFormulaView {

    fun create(context: Context, tex: String, plainText: String, fontSizeSp: Float): View {
        val view = TexView(context).apply {
            mathColors = colorsFor(context)
            fontSizePx = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP,
                fontSizeSp,
                resources.displayMetrics,
            )
            setResult(tex, plainText, false)
        }
        return HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(
                view,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
    }

    /** 与 CalculatorActivity.applyMathColors 同口径：E-Ink 走灰阶，普通主题取 MD3 语义色。 */
    fun colorsFor(context: Context): MathColors {
        if (runCatching { AppSettings.theme(context) }.getOrDefault(AppTheme.DEFAULT) == AppTheme.EINK) {
            return MathPalette.eInk()
        }
        val surface = attrColor(context, com.google.android.material.R.attr.colorSurface, Color.WHITE)
        val onSurface = attrColor(context, com.google.android.material.R.attr.colorOnSurface, Color.BLACK)
        val primary = attrColor(context, com.google.android.material.R.attr.colorPrimary, onSurface)
        val outline = attrColor(
            context,
            com.google.android.material.R.attr.colorOutlineVariant,
            onSurface,
        )
        return MathPalette.themed(onSurface, primary, outline, surface)
    }

    private fun attrColor(context: Context, attr: Int, fallback: Int): Int {
        val tv = TypedValue()
        if (!context.theme.resolveAttribute(attr, tv, true)) return fallback
        return try {
            if (tv.resourceId != 0) ContextCompat.getColor(context, tv.resourceId) else tv.data
        } catch (_: Throwable) {
            fallback
        }
    }
}

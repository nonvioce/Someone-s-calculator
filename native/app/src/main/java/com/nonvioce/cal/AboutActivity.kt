package com.nonvioce.cal

import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.color.MaterialColors
import com.nonvioce.cal.plugin.ThemePalette

/**
 * 关于页（批次 6），对照 Dart `lib/about_page.dart`。
 *
 * · 版本号读 [BuildConfig.VERSION_NAME]（Gradle versionName），绝不硬编码；
 * · 作者 / 协议 / 第三方依赖 / LGPL 说明照 Dart 版与 NOTICE.md；
 * · 链接用 ClickableSpan + LinkMovementMethod，点按直接 ACTION_VIEW 交给系统浏览器，
 *   失败时明确提示（不谎报成功）；
 * · 链接颜色走主题角色（colorPrimary/colorTertiary），插件主题下取 palette.primary；点击高亮透明。
 */
class AboutActivity : AppCompatActivity() {

    private var palette: ThemePalette? = null
    private var themeKey = ""
    private var appTheme = AppTheme.DEFAULT
    private lateinit var root: LinearLayout
    private lateinit var toolbar: MaterialToolbar

    override fun onCreate(savedInstanceState: Bundle?) {
        appTheme = AppSettings.theme(this)
        AppThemes.apply(this, appTheme)
        super.onCreate(savedInstanceState)
        val resolved = AppThemes.resolve(this)
        palette = resolved.palette
        themeKey = resolved.storageValue
        WindowCompat.setDecorFitsSystemWindows(window, false)
        buildUi()
        applyInsets()
    }

    override fun onResume() {
        super.onResume()
        if (AppThemes.key(this) != themeKey) recreate()
    }

    private fun buildUi() {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pageBg())
        }
        setContentView(root)

        toolbar = MaterialToolbar(this).apply {
            title = "关于"
            setTitleTextColor(primaryText())
            setBackgroundColor(pageBg())
            setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
            setNavigationIconTint(primaryText())
            navigationContentDescription = "返回"
            setNavigationOnClickListener { finish() }
        }
        root.addView(
            toolbar,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                actionBarSize(),
            ),
        )

        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(32))
        }
        scroll.addView(
            content,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
            ).apply { weight = 1f },
        )

        // 名称 / 版本 / 简介（版本唯一来源：BuildConfig.VERSION_NAME）
        content.addView(titleText(AboutInfo.APP_NAME, 22f, primaryText()))
        content.addView(
            bodyText(
                AboutInfo.versionLine(BuildConfig.VERSION_NAME),
                13f,
                secondaryText(),
            ).apply { setPadding(0, dp(4), 0, 0) },
        )
        content.addView(
            bodyText(AboutInfo.TAGLINE, 14f, primaryText()).apply {
                setPadding(0, dp(10), 0, 0)
            },
        )

        sectionTitle(content, "作者与许可")
        row(content, plainRow("作者", AboutInfo.AUTHOR))
        row(
            content,
            linkRow(
                "开源仓库",
                AboutInfo.REPO_LABEL,
                AboutInfo.REPO_URL,
            ),
        )
        row(
            content,
            plainRow(
                "本软件协议",
                "${AboutInfo.LICENSE_NAME}\n${AboutInfo.COPYRIGHT}",
                valueSmallSecondLine = true,
            ),
        )

        sectionTitle(content, "第三方依赖")
        for (dep in AboutInfo.DEPENDENCIES) {
            content.addView(depRow(dep))
        }

        sectionTitle(content, "LGPL 说明")
        content.addView(
            bodyText(AboutInfo.LGPL_NOTE, 13f, primaryText()).apply {
                setPadding(0, dp(6), 0, dp(6))
                setLineSpacing(dp(3).toFloat(), 1f)
            },
        )

        sectionTitle(content, "致谢")
        content.addView(
            bodyText(AboutInfo.THANKS, 13f, primaryText()).apply {
                setPadding(0, dp(6), 0, dp(6))
            },
        )
    }

    // ------------------------------------------------------------------ 视图

    private fun sectionTitle(parent: LinearLayout, text: String) {
        parent.addView(
            TextView(this).apply {
                this.text = text
                textSize = 12f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(palette?.primary ?: colorPrimary())
                setPadding(0, dp(20), 0, dp(6))
            },
        )
    }

    private fun row(parent: LinearLayout, view: View) {
        parent.addView(
            view,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(6); bottomMargin = dp(6) },
        )
    }

    private fun plainRow(
        label: String,
        value: String,
        valueSmallSecondLine: Boolean = false,
    ): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            setPadding(0, dp(4), 0, dp(4))
        }
        row.addView(
            bodyText(label, 14f, primaryText()),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f },
        )
        val valueView = if (valueSmallSecondLine && value.contains('\n')) {
            val parts = value.split('\n', limit = 2)
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.END
                addView(bodyText(parts[0], 14f, primaryText()))
                addView(bodyText(parts[1], 12f, secondaryText()))
            }
        } else {
            bodyText(value, 14f, primaryText()).apply { gravity = Gravity.END }
        }
        row.addView(
            valueView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { leftMargin = dp(12) },
        )
        return row
    }

    private fun linkRow(label: String, text: String, url: String): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            minimumHeight = dp(48)
            setPadding(0, dp(4), 0, dp(4))
            setOnClickListener { openLink(url) }
        }
        row.addView(
            bodyText(label, 14f, primaryText()),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f },
        )
        val link = linkText(text, 14f, url).apply {
            gravity = Gravity.END
        }
        row.addView(
            link,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                weight = 1f
                leftMargin = dp(12)
            },
        )
        return row
    }

    private fun depRow(dep: AboutInfo.Dependency): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            setPadding(0, dp(8), 0, dp(8))
        }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        left.addView(
            bodyText(dep.name, 14f, primaryText()).apply {
                typeface = Typeface.MONOSPACE
            },
        )
        left.addView(bodyText(dep.version, 12f, secondaryText()))
        val link = linkText(dep.url, 11f, dep.url).apply {
            setPadding(0, dp(3), 0, 0)
            setOnClickListener { openLink(dep.url) }
        }
        left.addView(link)
        row.addView(
            left,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply { weight = 1f },
        )
        row.addView(
            bodyText(dep.license, 12f, palette?.onSurface ?: colorTertiary()).apply {
                gravity = Gravity.END
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { leftMargin = dp(8) },
        )
        return row
    }

    private fun linkText(text: String, sp: Float, url: String): TextView =
        bodyText(text, sp, linkColor()).apply {
            val span = object : ClickableSpan() {
                override fun onClick(widget: View) {
                    openLink(url)
                }

                override fun updateDrawState(ds: TextPaint) {
                    super.updateDrawState(ds)
                    ds.color = linkColor()
                    ds.linkColor = linkColor()
                    ds.isUnderlineText = true
                }
            }
            val spannable = SpannableString(text)
            spannable.setSpan(span, 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            this.text = spannable
            linksClickable = true
            movementMethod = LinkMovementMethod.getInstance()
            highlightColor = Color.TRANSPARENT
            paintFlags = paintFlags or Paint.UNDERLINE_TEXT_FLAG
        }

    private fun titleText(text: String, sp: Float, color: Int): TextView =
        TextView(this).apply {
            this.text = text
            textSize = sp
            setTextColor(color)
        }

    private fun bodyText(text: String, sp: Float, color: Int): TextView =
        TextView(this).apply {
            this.text = text
            textSize = sp
            setTextColor(color)
            setIncludeFontPadding(false)
        }

    // ------------------------------------------------------------------ 动作

    private fun openLink(url: String) {
        val uri = Uri.parse(url)
        if (uri.scheme != "http" && uri.scheme != "https") {
            Toast.makeText(this, AboutInfo.OPEN_URL_FAIL, Toast.LENGTH_LONG).show()
            return
        }
        val ok = try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
            true
        } catch (_: Exception) {
            false
        }
        if (!ok) {
            Toast.makeText(this, AboutInfo.OPEN_URL_FAIL, Toast.LENGTH_LONG).show()
        }
    }

    // ------------------------------------------------------------------ 颜色 / 尺寸

    private fun pageBg(): Int = palette?.background ?: color(
        com.google.android.material.R.attr.colorSurface,
        Color.WHITE,
    )

    private fun primaryText(): Int = palette?.onSurface ?: color(
        com.google.android.material.R.attr.colorOnSurface,
        Color.BLACK,
    )

    private fun secondaryText(): Int = palette?.onSurfaceVariant ?: color(
        com.google.android.material.R.attr.colorOnSurfaceVariant,
        Color.DKGRAY,
    )

    private fun linkColor(): Int = palette?.primary ?: colorPrimary()

    private fun colorPrimary(): Int = color(
        com.google.android.material.R.attr.colorPrimary,
        0xFF6750A4.toInt(),
    )

    private fun colorTertiary(): Int = color(
        com.google.android.material.R.attr.colorTertiary,
        0xFF7D5260.toInt(),
    )

    private fun color(attr: Int, fallback: Int): Int =
        MaterialColors.getColor(window.decorView, attr, fallback)

    private fun actionBarSize(): Int {
        val tv = TypedValue()
        theme.resolveAttribute(android.R.attr.actionBarSize, tv, true)
        return TypedValue.complexToDimensionPixelSize(tv.data, resources.displayMetrics)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun applyInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        WindowAppearance.applySystemBars(this, AppThemes.prefersLightSystemBars(this))
    }
}

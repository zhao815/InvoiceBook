package com.zhao815.invoicebook.ui

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.inputmethod.InputMethodManager
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.text.DecimalFormat

/**
 * 配色与字号按 Material 3（Android）规范：
 * - 表面用 M3 surface 体系，主色保留品牌橙（浅色 #A95500 / 深色 #FFB86B），正文对比度 ≥4.5:1。
 * - 字号对应 M3 type scale：large 28 / title 24·22·20 / body 16 / label 14·13·12·11，最小不小于 11。
 * - 深色、浅色两套语义色，跟随系统；不写死颜色在布局里。
 * - 所有可点元素最小 48dp×48dp（M3 触控下限）；卡片圆角 12dp、按钮全圆角 20dp。
 */
object Palette {
    var isDark = true
        private set

    var BG = 0
    var CARD = 0
    var FILL = 0
    var SEG = 0
    var SEPARATOR = 0
    var TEXT = 0
    var TEXT2 = 0
    var TEXT3 = 0
    var ACCENT = 0
    var ON_ACCENT = 0
    var DANGER = 0
    var GREEN = 0
    var BLUE = 0

    fun refresh(context: Context) {
        val cfg = context.resources.configuration
        isDark = (cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        if (isDark) {
            BG = Color.parseColor("#141218")        // surface
            CARD = Color.parseColor("#211F26")      // surfaceContainer
            FILL = Color.parseColor("#2B2930")      // surfaceContainerHigh
            SEG = Color.parseColor("#5C3A1E")       // 品牌橙的容器色（选中 chip / 分段）
            SEPARATOR = Color.parseColor("#49454F") // outlineVariant
            TEXT = Color.parseColor("#E6E1E5")      // onSurface
            TEXT2 = Color.parseColor("#CAC4D0")     // onSurfaceVariant
            TEXT3 = Color.parseColor("#938F99")     // outline
            ACCENT = Color.parseColor("#FFB86B")    // primary
            ON_ACCENT = Color.parseColor("#3B2000") // onPrimary
            DANGER = Color.parseColor("#F2B8B5")    // error
            GREEN = Color.parseColor("#7DDBA0")
            BLUE = Color.parseColor("#9FCAFF")
        } else {
            BG = Color.parseColor("#FEF7FF")        // surface
            CARD = Color.parseColor("#F7F2FA")      // surfaceContainerLow
            FILL = Color.parseColor("#ECE6F0")      // surfaceContainerHigh
            SEG = Color.parseColor("#FFDCC2")       // 品牌橙的容器色（选中 chip / 分段）
            SEPARATOR = Color.parseColor("#CAC4D0") // outlineVariant
            TEXT = Color.parseColor("#1D1B20")      // onSurface
            TEXT2 = Color.parseColor("#49454F")     // onSurfaceVariant
            TEXT3 = Color.parseColor("#79747E")     // outline
            ACCENT = Color.parseColor("#A95500")    // primary
            ON_ACCENT = Color.parseColor("#FFFFFF") // onPrimary
            DANGER = Color.parseColor("#B3261E")    // error
            GREEN = Color.parseColor("#1B6E3C")
            BLUE = Color.parseColor("#0061A4")
        }
    }
}

/** 字号阶梯：对应 Material 3 type scale（保留原常量名，调用处不用改）。 */
object Font {
    const val LARGE = 28f      // 大标题（首页）
    const val TITLE1 = 24f     // headline small
    const val TITLE2 = 22f     // title large（顶栏标题）
    const val TITLE3 = 20f     // title large 变体
    const val HEADLINE = 16f   // title medium（强调正文）
    const val BODY = 16f       // body large
    const val CALLOUT = 15f
    const val SUBHEAD = 14f    // body medium
    const val FOOTNOTE = 13f   // body small
    const val CAP1 = 12f       // label medium
    const val CAP2 = 11f       // label small
}

/** 间距常数，统一走一套。 */
object Space {
    const val SCREEN = 16      // 屏幕左右留白
    const val CARD = 16        // 卡片内边距
    const val ROW_MIN = 56     // 列表行最小高度（M3 list item）
    const val TAP = 48         // 最小触控目标（M3 下限）
    const val CARD_RADIUS = 12
    const val BUTTON_RADIUS = 20
    const val CHIP_RADIUS = 8
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

fun Context.rounded(color: Int, radiusDp: Int = Space.CARD_RADIUS): GradientDrawable =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusDp * resources.displayMetrics.density
    }

/** 描边圆角（M3 的 outlined chip / segmented 用）。 */
fun Context.roundedStroke(
    color: Int,
    radiusDp: Int = Space.CHIP_RADIUS,
    strokeColor: Int = Palette.SEPARATOR,
    strokeDp: Int = 1
): GradientDrawable = GradientDrawable().apply {
    setColor(color)
    cornerRadius = radiusDp * resources.displayMetrics.density
    setStroke(dp(strokeDp), strokeColor)
}

/** 把颜色调成半透明，用作浅色底的徽章、选中 chip。 */
fun tint(color: Int, alpha: Float): Int =
    Color.argb((alpha * 255).toInt(), Color.red(color), Color.green(color), Color.blue(color))

/** 手指按下去的反馈。 */
fun View.tapRipple(radiusDp: Int = Space.CARD_RADIUS) {
    val mask = context.rounded(Color.WHITE, radiusDp)
    foreground = RippleDrawable(
        ColorStateList.valueOf(if (Palette.isDark) 0x33FFFFFF else 0x1F000000),
        null,
        mask
    )
}

/**
 * 统一造文字。size 用 sp，系统字号调大时自动跟着放大。
 * medium 用默认字体加粗模拟（Android 默认字族没有 Medium 字重）。
 */
fun Context.tv(
    text: String,
    size: Float = Font.BODY,
    color: Int = Palette.TEXT,
    semibold: Boolean = false,
    maxLines: Int = Int.MAX_VALUE,
    align: Int = Gravity.START
): TextView = TextView(this).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
    setTextColor(color)
    if (semibold) typeface = Typeface.DEFAULT_BOLD
    this.maxLines = maxLines
    gravity = align
    includeFontPadding = false
    setLineSpacing(0f, 1.2f)
    if (maxLines == 1) ellipsize = TextUtils.TruncateAt.END
}

/** 一组表单项装一张 Material 卡片，行与行之间用分隔线切开。 */
fun Context.cardGroup(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    background = rounded(Palette.CARD, Space.CARD_RADIUS)
    clipToOutline = true
    outlineProvider = ViewOutlineProvider.BACKGROUND
    elevation = resources.displayMetrics.density * 1f
    layoutParams = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply {
        leftMargin = dp(Space.SCREEN)
        rightMargin = dp(Space.SCREEN)
    }
}

/** 1dp 分隔线，左端按内容缩进。 */
fun Context.separator(insetDp: Int = Space.CARD): View = View(this).apply {
    setBackgroundColor(Palette.SEPARATOR)
    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
        marginStart = dp(insetDp)
    }
}

/** 往卡片里加一行，自动在前面补一根分隔线。 */
fun LinearLayout.addRow(row: View, insetDp: Int = Space.CARD) {
    if (childCount > 0) addView(context.separator(insetDp))
    addView(row)
}

fun Context.sectionHeader(text: String): TextView = tv(text, Font.SUBHEAD, Palette.TEXT2, semibold = true).apply {
    setPadding(dp(Space.SCREEN + 4), dp(24), dp(Space.SCREEN + 4), dp(8))
}

/** 页面大标题 + 右上角动作（首页的「设置」）—— M3 large top app bar。 */
fun Context.largeHeader(title: String, actionText: String? = null, onAction: (() -> Unit)? = null): LinearLayout {
    val bar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(64)
        setPadding(dp(Space.SCREEN), dp(8), dp(Space.SCREEN), dp(8))
    }
    bar.addView(tv(title, Font.LARGE, Palette.TEXT, semibold = true, maxLines = 1).apply {
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    })
    if (actionText != null && onAction != null) {
        bar.addView(textButton(actionText, Palette.ACCENT, onAction))
    }
    return bar
}

/** 顶栏：左边返回箭头或文字，标题左对齐，右边动作 —— M3 top app bar 的摆法。 */
fun Context.navBar(
    title: String,
    leftText: String? = null,
    onLeft: (() -> Unit)? = null,
    rightText: String? = null,
    onRight: (() -> Unit)? = null,
    rightEnabled: Boolean = true
): LinearLayout {
    val bar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), 0, dp(4), 0)
        minimumHeight = dp(64)
        setBackgroundColor(Palette.BG)
    }
    if (leftText != null && onLeft != null) {
        // 「返回」用箭头图标（M3 惯例），「取消」这类动作用文字
        bar.addView(if (leftText.contains("返回")) backButton(onLeft) else textButton(leftText, Palette.ACCENT, onLeft))
    } else {
        bar.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(Space.TAP), dp(1)) })
    }
    bar.addView(tv(title, Font.TITLE2, Palette.TEXT, semibold = false, maxLines = 1).apply {
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        setPadding(dp(4), 0, dp(8), 0)
    })
    if (rightText != null && onRight != null) {
        val b = textButton(rightText, if (rightEnabled) Palette.ACCENT else Palette.TEXT3, onRight)
        b.isEnabled = rightEnabled
        bar.addView(b)
    }
    return bar
}

/** 顶栏返回箭头：48dp 触控区，画出来而不是依赖字体里的箭头字形。 */
private fun Context.backButton(onClick: () -> Unit): TextView = TextView(this).apply {
    text = "←"
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
    setTextColor(Palette.TEXT)
    gravity = Gravity.CENTER
    minWidth = dp(Space.TAP)
    minimumWidth = dp(Space.TAP)
    minHeight = dp(Space.TAP)
    minimumHeight = dp(Space.TAP)
    isClickable = true
    tapRipple(Space.TAP / 2)
    setOnClickListener { onClick() }
}

/** 文字按钮（M3 text button），自带 48dp 触控区。 */
fun Context.textButton(
    text: String,
    color: Int = Palette.ACCENT,
    onClick: () -> Unit
): TextView = TextView(this).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_SP, Font.SUBHEAD)
    setTextColor(color)
    if (color == Palette.ACCENT) typeface = Typeface.DEFAULT_BOLD
    gravity = Gravity.CENTER
    minWidth = dp(Space.TAP)
    minimumWidth = dp(Space.TAP)
    minHeight = dp(Space.TAP)
    minimumHeight = dp(Space.TAP)
    setPadding(dp(12), 0, dp(12), 0)
    isClickable = true
    tapRipple(Space.BUTTON_RADIUS)
    setOnClickListener { onClick() }
}

/** 主按钮：整宽、实色底、全圆角 —— M3 filled button。 */
fun Context.filledButton(text: String, onClick: () -> Unit): TextView = TextView(this).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_SP, Font.HEADLINE)
    setTextColor(Palette.ON_ACCENT)
    typeface = Typeface.DEFAULT_BOLD
    gravity = Gravity.CENTER
    background = rounded(Palette.ACCENT, Space.BUTTON_RADIUS)
    minHeight = dp(48)
    minimumHeight = dp(48)
    isClickable = true
    tapRipple(Space.BUTTON_RADIUS)
    setOnClickListener { onClick() }
}

/** 次要按钮：M3 outlined button，圆角 20、描边、主色字。 */
fun Context.outlinedButton(text: String, color: Int = Palette.ACCENT, onClick: () -> Unit): TextView = TextView(this).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_SP, Font.HEADLINE)
    setTextColor(color)
    if (color != Palette.TEXT3) typeface = Typeface.DEFAULT_BOLD
    gravity = Gravity.CENTER
    background = roundedStroke(Color.TRANSPARENT, Space.BUTTON_RADIUS, color, 1)
    minHeight = dp(48)
    minimumHeight = dp(48)
    isClickable = true
    tapRipple(Space.BUTTON_RADIUS)
    setOnClickListener { onClick() }
}

/** 表单一行：左边标签固定宽，右边输入框撑满；整行都能点，点了就聚焦输入。 */
/** 行程一行：起点 → 终点，两个输入框，箭头是固定装饰不是用户要打的字。 */
fun Context.routeRow(start: android.widget.EditText, end: android.widget.EditText): LinearLayout {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(Space.ROW_MIN)
        setPadding(dp(Space.CARD), dp(7), dp(Space.CARD), dp(7))
    }
    row.addView(tv("行程", Font.SUBHEAD, Palette.TEXT2, maxLines = 1).apply {
        layoutParams = LinearLayout.LayoutParams(dp(88), ViewGroup.LayoutParams.WRAP_CONTENT)
    })
    row.addView(start, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    row.addView(tv("→", Font.HEADLINE, Palette.TEXT3).apply { setPadding(dp(6), 0, dp(6), 0) })
    row.addView(end, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    return row
}

fun Context.formRow(label: String, edit: android.widget.EditText): LinearLayout {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(Space.ROW_MIN)
        setPadding(dp(Space.CARD), 0, dp(Space.CARD), 0)
        isClickable = true
        tapRipple(10)
        setOnClickListener {
            edit.requestFocus()
            edit.setSelection(edit.text.length)
            showKeyboard(edit)
        }
    }
    row.addView(tv(label, Font.SUBHEAD, Palette.TEXT2, maxLines = 1).apply {
        layoutParams = LinearLayout.LayoutParams(dp(88), ViewGroup.LayoutParams.WRAP_CONTENT)
    })
    row.addView(edit, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    return row
}

/** 只读的「标签 —— 值 ›」行（时间、备份这种点了弹东西的）。 */
fun Context.valueRow(
    label: String,
    value: String,
    placeholder: String = "未填写",
    chevron: Boolean = true,
    onClick: (() -> Unit)? = null
): LinearLayout {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(Space.ROW_MIN)
        setPadding(dp(Space.CARD), dp(10), dp(Space.CARD), dp(10))
        if (onClick != null) {
            isClickable = true
            tapRipple(10)
            setOnClickListener { onClick() }
        }
    }
    row.addView(tv(label, Font.SUBHEAD, Palette.TEXT2, maxLines = 1).apply {
        layoutParams = LinearLayout.LayoutParams(dp(88), ViewGroup.LayoutParams.WRAP_CONTENT)
    })
    row.addView(tv(
        if (value.isBlank()) placeholder else value,
        Font.BODY,
        if (value.isBlank()) Palette.TEXT3 else Palette.TEXT,
        maxLines = 2
    ).apply {
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    })
    if (chevron) {
        row.addView(tv("›", Font.TITLE2, Palette.TEXT3).apply { setPadding(dp(8), 0, 0, 0) })
    }
    return row
}

/** 分段控件 —— M3 segmented button：外框描边、选中段 secondaryContainer。 */
fun Context.segmented(labels: List<String>, selectedIndex: Int, onPick: (Int) -> Unit): LinearLayout {
    val track = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        background = roundedStroke(Color.TRANSPARENT, Space.BUTTON_RADIUS)
        clipToOutline = true
        outlineProvider = ViewOutlineProvider.BACKGROUND
        setPadding(dp(1), dp(1), dp(1), dp(1))
    }
    labels.forEachIndexed { index, label ->
        if (index > 0) {
            track.addView(View(this).apply {
                setBackgroundColor(Palette.SEPARATOR)
                layoutParams = LinearLayout.LayoutParams(1, ViewGroup.LayoutParams.MATCH_PARENT)
            })
        }
        val seg = TextView(this).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, Font.SUBHEAD)
            setTextColor(if (index == selectedIndex) Palette.ACCENT else Palette.TEXT2)
            if (index == selectedIndex) typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = if (index == selectedIndex) rounded(Palette.SEG, 0) else null
            isClickable = true
            tapRipple(0)
            setOnClickListener { onPick(index) }
        }
        track.addView(seg, LinearLayout.LayoutParams(0, dp(40), 1f))
    }
    return track
}

/** 快捷填充用的 M3 filter chip：未选描边透明底，选中 secondaryContainer。 */
fun Context.chip(text: String, selected: Boolean, onClick: () -> Unit): TextView = TextView(this).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_SP, Font.SUBHEAD)
    setTextColor(if (selected) Palette.ACCENT else Palette.TEXT2)
    if (selected) typeface = Typeface.DEFAULT_BOLD
    background = if (selected) rounded(Palette.SEG, Space.CHIP_RADIUS)
    else roundedStroke(Color.TRANSPARENT, Space.CHIP_RADIUS)
    setPadding(dp(14), 0, dp(14), 0)
    minHeight = dp(32)
    minimumHeight = dp(32)
    gravity = Gravity.CENTER
    isClickable = true
    tapRipple(Space.CHIP_RADIUS)
    setOnClickListener { onClick() }
}

/** 一行可横向滚动的 chip；selectedIndex = -1 表示都没选中。 */
fun Context.chipRow(labels: List<String>, selectedIndex: Int, onPick: (Int) -> Unit): HorizontalScrollView {
    val scroller = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        clipToPadding = false
        setPadding(dp(Space.SCREEN), 0, dp(Space.SCREEN), 0)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(2), 0, dp(2))
    }
    labels.forEachIndexed { index, label ->
        row.addView(chip(label, index == selectedIndex) { onPick(index) }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(8) }
        })
    }
    scroller.addView(row)
    return scroller
}

/** 小徽章，文字用彩色、底用同色淡染。 */
fun Context.badge(text: String, color: Int): TextView = TextView(this).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_SP, Font.CAP2)
    setTextColor(color)
    background = rounded(tint(color, 0.16f), 8)
    setPadding(dp(8), dp(2), dp(8), dp(2))
    includeFontPadding = false
    layoutParams = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    )
}

/** 空状态：图形 + 一句主文案 + 一句说明，居中留白。 */
fun Context.emptyState(glyph: String, title: String, message: String): LinearLayout =
    LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(32), dp(48), dp(32), dp(32))
        addView(tv(glyph, 48f, Palette.TEXT3, align = Gravity.CENTER))
        addView(tv(title, Font.TITLE1, Palette.TEXT, semibold = true, align = Gravity.CENTER).apply {
            setPadding(0, dp(14), 0, 0)
        })
        addView(tv(message, Font.SUBHEAD, Palette.TEXT2, align = Gravity.CENTER).apply {
            setPadding(0, dp(8), 0, 0)
            setLineSpacing(dp(4).toFloat(), 1f)
        })
    }

/** 关于页那种「小标题 + 一段说明」的行。 */
fun Context.infoRow(title: String, body: String): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(dp(Space.CARD), dp(12), dp(Space.CARD), dp(12))
    addView(tv(title, Font.BODY, Palette.TEXT, semibold = true))
    addView(tv(body, Font.FOOTNOTE, Palette.TEXT2).apply {
        setPadding(0, dp(4), 0, 0)
        setLineSpacing(dp(4).toFloat(), 1f)
    })
}

fun showKeyboard(view: View) {
    val imm = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    imm.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
}

fun hideKeyboard(view: View) {
    val imm = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    imm.hideSoftInputFromWindow(view.windowToken, 0)
}

fun Context.toast(msg: String) {
    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}

private val moneyFormat = DecimalFormat("#,##0.00")

/** 金额统一显示：¥123.00；解析不了就原样显示，不让用户输入的东西凭空消失。 */
fun money(amount: String): String {
    val v = amount.trim().replace("¥", "").replace(",", "").toDoubleOrNull() ?: return amount.ifBlank { "—" }
    return "¥" + moneyFormat.format(v)
}

/** 文件类型短标签，一眼能看出是 PDF 还是图片。 */
fun fileKind(name: String): String {
    val n = name.lowercase()
    return when {
        n.endsWith(".pdf") -> "PDF"
        n.endsWith(".ofd") -> "OFD"
        n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") ||
            n.endsWith(".webp") || n.endsWith(".bmp") || n.endsWith(".heic") -> "图片"
        else -> "文件"
    }
}

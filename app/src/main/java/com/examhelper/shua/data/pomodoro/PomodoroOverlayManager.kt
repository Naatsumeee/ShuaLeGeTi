package com.examhelper.shua.data.pomodoro

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import kotlin.math.abs

/**
 * 原生 View 驱动的系统悬浮窗管理器（无 Compose 生命周期依赖，稳定可靠）：
 * 1. 圆形悬浮球（外圈加深进度环 + 等宽倒计时 + 拖动吸附边缘）；
 * 2. 点击展开简易配置与状态卡（含今日/累计统计、时长调节、增强模式、二次确认强行停止）；
 * 3. 计时结束放大庆祝卡片（励志小句 + 数据 + 开始休息/再来一轮/关闭）；
 * 4. 增强模式全屏拦截罩（双保险防止后台拉起限制导致防切出失效）。
 */
class PomodoroOverlayManager(
    private val context: Context,
    private val controller: PomodoroController
) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val dm get() = context.resources.displayMetrics
    private fun dp(v: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, dm).toInt()

    private var orbView: PomodoroOrbView? = null
    private var orbParams: WindowManager.LayoutParams? = null
    private var panelView: View? = null
    private var shieldView: View? = null
    private var panelConfirmStop = false
    private var shieldConfirmStop = false
    private var lastPhase: PomodoroPhase = PomodoroPhase.IDLE
    private var panelVisible = false

    fun render(state: PomodoroState) {
        if (!PomodoroPermissionHelper.hasOverlayPermission(context)) {
            removeAll()
            return
        }
        when {
            state.phase == PomodoroPhase.IDLE -> {
                removeAll()
            }
            state.phase.isFinished -> {
                if (lastPhase != state.phase) {
                    panelConfirmStop = false
                    panelVisible = true
                    hideShield()
                    removeOrb()
                    showOrUpdatePanel(state)
                } else if (panelVisible) {
                    showOrUpdatePanel(state)
                }
            }
            else -> {
                if (panelVisible) {
                    removeOrb()
                    showOrUpdatePanel(state)
                } else {
                    removePanel()
                    showOrUpdateOrb(state)
                }
                if (shieldView != null) {
                    updateShieldCountdown(state)
                }
            }
        }
        lastPhase = state.phase
    }

    fun showShield(state: PomodoroState) {
        if (!PomodoroPermissionHelper.hasOverlayPermission(context)) return
        if (shieldView != null) {
            updateShieldCountdown(state)
            return
        }
        shieldConfirmStop = false
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.argb(232, 24, 21, 19))
            setPadding(dp(28f), dp(40f), dp(28f), dp(40f))
        }
        val title = TextView(context).apply {
            text = "专注增强保护中"
            setTextColor(Color.WHITE)
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }
        val timer = TextView(context).apply {
            tag = "shield_timer"
            text = "剩余 ${PomodoroEngine.formatCountdown(state.remainingMs)}"
            setTextColor(Color.rgb(255, 210, 175))
            textSize = 18f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            setPadding(0, dp(10f), 0, dp(24f))
        }
        val backBtn = Button(context).apply {
            text = "立即返回刷了个题"
            setTextColor(Color.WHITE)
            background = roundedBg(state.accentColorArgb, dp(14f))
            setPadding(dp(24f), dp(14f), dp(24f), dp(14f))
            setOnClickListener {
                hideShield()
                runCatching { context.startActivity(PomodoroPermissionHelper.bringAppToFrontIntent(context)) }
            }
        }
        val stopRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(22f), 0, 0)
        }
        val stopBtn = Button(context).apply {
            text = "强行停止"
            setTextColor(Color.rgb(255, 160, 150))
            background = roundedBg(Color.argb(40, 255, 255, 255), dp(12f))
            setOnClickListener {
                if (!shieldConfirmStop) {
                    shieldConfirmStop = true
                    text = "再次点击确认停止"
                    background = roundedBg(Color.rgb(185, 55, 55), dp(12f))
                    setTextColor(Color.WHITE)
                } else {
                    hideShield()
                    controller.forceStop()
                }
            }
        }
        stopRow.addView(stopBtn)
        root.addView(title)
        root.addView(timer)
        root.addView(backBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        root.addView(stopRow)

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        runCatching {
            wm.addView(root, lp)
            shieldView = root
        }
    }

    fun hideShield() {
        shieldView?.let { runCatching { wm.removeView(it) } }
        shieldView = null
        shieldConfirmStop = false
    }

    private fun updateShieldCountdown(state: PomodoroState) {
        val tv = shieldView?.findViewWithTag<TextView>("shield_timer") ?: return
        tv.text = "剩余 ${PomodoroEngine.formatCountdown(state.remainingMs)}"
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showOrUpdateOrb(state: PomodoroState) {
        val existing = orbView
        if (existing != null) {
            existing.update(state)
            return
        }
        val sizePx = dp(62f)
        val orb = PomodoroOrbView(context).apply { update(state) }
        val lp = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dm.widthPixels - sizePx - dp(14f)
            y = dp(180f)
        }
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        orb.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY
                    startX = lp.x; startY = lp.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - downX).toInt()
                    val dy = (e.rawY - downY).toInt()
                    if (abs(dx) > dp(4f) || abs(dy) > dp(4f)) moved = true
                    lp.x = (startX + dx).coerceIn(0, (dm.widthPixels - sizePx).coerceAtLeast(0))
                    lp.y = (startY + dy).coerceIn(dp(24f), (dm.heightPixels - sizePx - dp(24f)).coerceAtLeast(dp(24f)))
                    runCatching { wm.updateViewLayout(orb, lp) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        panelConfirmStop = false
                        panelVisible = true
                        removeOrb()
                        showOrUpdatePanel(controller.state.value)
                    } else {
                        val centerX = lp.x + sizePx / 2
                        lp.x = if (centerX < dm.widthPixels / 2) dp(10f) else (dm.widthPixels - sizePx - dp(10f))
                        runCatching { wm.updateViewLayout(orb, lp) }
                    }
                    true
                }
                else -> false
            }
        }
        runCatching {
            wm.addView(orb, lp)
            orbView = orb
            orbParams = lp
        }
    }

    private fun showOrUpdatePanel(state: PomodoroState) {
        val current = panelView
        if (current != null) {
            val tag = current.tag as? String
            val expectedTag = if (state.phase.isFinished) "finished" else "config"
            if (tag == expectedTag) {
                val tvTimer = current.findViewWithTag<TextView>("panel_timer")
                tvTimer?.text = PomodoroEngine.formatCountdown(state.remainingMs)
                val tvStats = current.findViewWithTag<TextView>("panel_stats")
                tvStats?.text = "今日专注 ${state.stats.todayCount} 次 · ${state.stats.todayMinutes} 分钟\n累计专注 ${state.stats.totalCount} 次 · ${state.stats.totalMinutes} 分钟"
                return
            }
            removePanel()
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            tag = if (state.phase.isFinished) "finished" else "config"
            background = roundedBg(Color.rgb(255, 253, 248), dp(22f)).apply {
                setStroke(dp(1.2f), state.accentColorArgb)
            }
            setPadding(dp(18f), dp(16f), dp(18f), dp(16f))
            elevation = dp(10f).toFloat()
        }

        val header = TextView(context).apply {
            text = when (state.phase) {
                PomodoroPhase.FINISHED_FOCUS -> "本轮专注圆满完成！"
                PomodoroPhase.FINISHED_BREAK -> "休息结束啦"
                PomodoroPhase.FOCUS_RUNNING -> "番茄钟 · 专注中"
                PomodoroPhase.FOCUS_PAUSED -> "番茄钟 · 已暂停"
                PomodoroPhase.BREAK_RUNNING -> "番茄钟 · 休息中"
                PomodoroPhase.BREAK_PAUSED -> "番茄钟 · 休息暂停"
                PomodoroPhase.IDLE -> "番茄钟"
            }
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(28, 27, 25))
            gravity = Gravity.CENTER
        }
        card.addView(header)

        if (state.phase.isFinished) {
            val quoteTv = TextView(context).apply {
                text = state.finishedQuote
                textSize = 13.5f
                setTextColor(Color.rgb(90, 84, 73))
                gravity = Gravity.CENTER
                setPadding(0, dp(8f), 0, dp(10f))
            }
            card.addView(quoteTv)
        } else {
            val timerTv = TextView(context).apply {
                tag = "panel_timer"
                text = PomodoroEngine.formatCountdown(state.remainingMs)
                textSize = 28f
                typeface = Typeface.MONOSPACE
                setTextColor(state.accentColorArgb)
                gravity = Gravity.CENTER
                setPadding(0, dp(6f), 0, dp(6f))
            }
            card.addView(timerTv)
        }

        val statsTv = TextView(context).apply {
            tag = "panel_stats"
            text = "今日专注 ${state.stats.todayCount} 次 · ${state.stats.todayMinutes} 分钟\n累计专注 ${state.stats.totalCount} 次 · ${state.stats.totalMinutes} 分钟"
            textSize = 12f
            setTextColor(Color.rgb(100, 94, 83))
            gravity = Gravity.CENTER
            background = roundedBg(Color.rgb(245, 240, 230), dp(12f))
            setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
        }
        card.addView(statsTv)

        if (state.phase.isFinished) {
            val actions = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(12f), 0, 0)
            }
            val primaryBtn = Button(context).apply {
                text = if (state.phase == PomodoroPhase.FINISHED_FOCUS) "开始休息 ${state.breakMinutes}m" else "再来一轮 ${state.focusMinutes}m"
                setTextColor(Color.WHITE)
                background = roundedBg(state.accentColorArgb, dp(12f))
                setOnClickListener {
                    panelVisible = false
                    removePanel()
                    if (state.phase == PomodoroPhase.FINISHED_FOCUS) controller.startBreak() else controller.startFocus()
                }
            }
            val closeBtn = Button(context).apply {
                text = "关闭"
                setTextColor(Color.rgb(90, 84, 73))
                background = roundedBg(Color.rgb(238, 234, 224), dp(12f))
                setOnClickListener {
                    panelVisible = false
                    removePanel()
                    controller.dismissFinished()
                }
            }
            actions.addView(primaryBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.4f).apply { marginEnd = dp(8f) })
            actions.addView(closeBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            card.addView(actions)
        } else {
            // 时长微调行
            val durRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(0, dp(10f), 0, dp(6f))
            }
            val focusTv = TextView(context).apply {
                text = "专注 ${state.focusMinutes}m"
                textSize = 12.5f
                setTextColor(Color.rgb(40, 38, 35))
            }
            val fMinus = miniChipBtn("-") { controller.updateConfig(focusMinutes = state.focusMinutes - 5); focusTv.text = "专注 ${controller.state.value.focusMinutes}m" }
            val fPlus = miniChipBtn("+") { controller.updateConfig(focusMinutes = state.focusMinutes + 5); focusTv.text = "专注 ${controller.state.value.focusMinutes}m" }
            val breakTv = TextView(context).apply {
                text = "休息 ${state.breakMinutes}m"
                textSize = 12.5f
                setTextColor(Color.rgb(40, 38, 35))
                setPadding(dp(12f), 0, 0, 0)
            }
            val bMinus = miniChipBtn("-") { controller.updateConfig(breakMinutes = state.breakMinutes - 1); breakTv.text = "休息 ${controller.state.value.breakMinutes}m" }
            val bPlus = miniChipBtn("+") { controller.updateConfig(breakMinutes = state.breakMinutes + 1); breakTv.text = "休息 ${controller.state.value.breakMinutes}m" }
            durRow.addView(fMinus); durRow.addView(focusTv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(4f), 0, dp(4f), 0) }); durRow.addView(fPlus)
            durRow.addView(breakTv); durRow.addView(bMinus); durRow.addView(bPlus)
            card.addView(durRow)

            // 增强模式开关
            val enhRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4f), 0, dp(8f))
            }
            enhRow.addView(TextView(context).apply {
                text = "增强模式（切出拉回）"
                textSize = 12.5f
                setTextColor(Color.rgb(40, 38, 35))
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            enhRow.addView(Switch(context).apply {
                isChecked = state.enhancedMode
                setOnCheckedChangeListener { _, checked ->
                    controller.updateConfig(enhancedMode = checked)
                }
            })
            card.addView(enhRow)

            // 暂停 / 收起
            val btnRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            val pauseBtn = Button(context).apply {
                text = if (state.phase.isRunning) "暂停" else "继续"
                setTextColor(Color.WHITE)
                background = roundedBg(state.accentColorArgb, dp(12f))
                setOnClickListener { controller.togglePause() }
            }
            val hideBtn = Button(context).apply {
                text = "收起"
                setTextColor(Color.rgb(70, 66, 60))
                background = roundedBg(Color.rgb(238, 234, 224), dp(12f))
                setOnClickListener {
                    panelVisible = false
                    panelConfirmStop = false
                    removePanel()
                    showOrUpdateOrb(controller.state.value)
                }
            }
            btnRow.addView(pauseBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8f) })
            btnRow.addView(hideBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            card.addView(btnRow)

            // 强行停止（二次确认）
            val stopBtn = Button(context).apply {
                text = "强行停止"
                setTextColor(Color.rgb(185, 55, 55))
                background = roundedBg(Color.rgb(252, 232, 230), dp(12f))
                setOnClickListener {
                    if (!panelConfirmStop) {
                        panelConfirmStop = true
                        text = "确认强行停止？再次点击停止"
                        setTextColor(Color.WHITE)
                        background = roundedBg(Color.rgb(185, 55, 55), dp(12f))
                    } else {
                        panelVisible = false
                        panelConfirmStop = false
                        controller.forceStop()
                    }
                }
            }
            card.addView(stopBtn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8f) })
        }

        val widthPx = (dm.widthPixels * 0.82f).toInt().coerceAtMost(dp(340f))
        val lp = WindowManager.LayoutParams(
            widthPx,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
        }
        runCatching {
            wm.addView(card, lp)
            panelView = card
        }
    }

    private fun miniChipBtn(label: String, onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        textSize = 14f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setTextColor(Color.rgb(40, 38, 35))
        background = roundedBg(Color.rgb(238, 234, 224), dp(8f))
        setPadding(dp(8f), dp(2f), dp(8f), dp(2f))
        setOnClickListener { onClick() }
    }

    private fun roundedBg(color: Int, radiusPx: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusPx.toFloat()
        setColor(color)
    }

    private fun removeOrb() {
        orbView?.let { runCatching { wm.removeView(it) } }
        orbView = null
        orbParams = null
    }

    private fun removePanel() {
        panelView?.let { runCatching { wm.removeView(it) } }
        panelView = null
    }

    fun removeAll() {
        removeOrb()
        removePanel()
        hideShield()
        panelVisible = false
        panelConfirmStop = false
    }

    /** 圆形倒计时悬浮球：实心圆底 + 外圈加深环形进度条 */
    private class PomodoroOrbView(context: Context) : View(context) {
        private var timeText = "25:00"
        private var subLabel = "专注"
        private var progress = 1f
        private var baseColor = 0xFFD97757.toInt()
        private var ringColor = darkenColor(baseColor, 0.72f)
        private val oval = RectF()
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(220, 255, 255, 255)
            textAlign = Paint.Align.CENTER
        }

        fun update(state: PomodoroState) {
            timeText = PomodoroEngine.formatCountdown(state.remainingMs)
            subLabel = when {
                state.phase.isPaused -> "暂停"
                state.phase.isBreak -> "休息"
                else -> "专注"
            }
            progress = PomodoroEngine.progressRemaining(state.remainingMs, state.totalDurationMs)
            baseColor = state.accentColorArgb
            ringColor = darkenColor(baseColor, 0.68f)
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val cx = w / 2f
            val cy = h / 2f
            val r = minOf(w, h) / 2f - 6f
            val stroke = (r * 0.14f).coerceAtLeast(4f)

            bgPaint.color = baseColor
            canvas.drawCircle(cx, cy, r, bgPaint)

            oval.set(cx - r + stroke / 2f, cy - r + stroke / 2f, cx + r - stroke / 2f, cy + r - stroke / 2f)
            trackPaint.strokeWidth = stroke
            trackPaint.color = Color.argb(70, 255, 255, 255)
            canvas.drawArc(oval, -90f, 360f, false, trackPaint)

            ringPaint.strokeWidth = stroke
            ringPaint.color = ringColor
            canvas.drawArc(oval, -90f, 360f * progress, false, ringPaint)

            textPaint.textSize = r * 0.44f
            canvas.drawText(timeText, cx, cy + textPaint.textSize * 0.16f, textPaint)

            subPaint.textSize = r * 0.25f
            canvas.drawText(subLabel, cx, cy + r * 0.48f, subPaint)
        }

        private fun darkenColor(color: Int, factor: Float): Int {
            val r = (Color.red(color) * factor).toInt().coerceIn(0, 255)
            val g = (Color.green(color) * factor).toInt().coerceIn(0, 255)
            val b = (Color.blue(color) * factor).toInt().coerceIn(0, 255)
            return Color.rgb(r, g, b)
        }
    }
}

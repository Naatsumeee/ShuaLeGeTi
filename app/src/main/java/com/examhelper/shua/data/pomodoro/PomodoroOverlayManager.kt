package com.examhelper.shua.data.pomodoro

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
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
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import com.examhelper.shua.ui.sound.Haptics
import kotlin.math.abs

/**
 * 原生 View 驱动的系统悬浮窗管理器：
 * 1. 圆形悬浮球：位置记忆、外圈加深进度环、拖动吸边、震动反馈；
 * 2. 点击从悬浮球位置丝滑展开菜单（无运行中时间调节、无异常矩形阴影、点击空白/返回键收起）；
 * 3. 进入刷题页时平滑飞入并收进进度条下方倒计时条，离开时从倒计时条飞回原位；
 * 4. 计时结束弹出放大庆祝卡片；增强模式支持全屏拦截罩。
 */
class PomodoroOverlayManager(
    private val context: Context,
    private val controller: PomodoroController
) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val dm get() = context.resources.displayMetrics
    private fun dp(v: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, dm).toInt()
    private val easeOut = PathInterpolator(0.22f, 1f, 0.36f, 1f)
    private val easeIn = PathInterpolator(0.4f, 0f, 1f, 1f)

    private var orbView: PomodoroOrbView? = null
    private var orbParams: WindowManager.LayoutParams? = null
    private var panelBackdrop: FrameLayout? = null
    private var panelCard: LinearLayout? = null
    private var shieldView: View? = null

    private var savedOrbX: Int? = null
    private var savedOrbY: Int? = null
    private var panelConfirmStop = false
    private var shieldConfirmStop = false
    private var lastPhase: PomodoroPhase = PomodoroPhase.IDLE
    private var panelVisible = false
    private var isDockedHidden = false
    private var panelAnimatingOut = false
    private var dockAnimator: ValueAnimator? = null

    private fun orbSizePx(): Int = dp(62f)

    private fun resolvedOrbX(sizePx: Int): Int {
        val maxX = (dm.widthPixels - sizePx).coerceAtLeast(0)
        return (savedOrbX ?: (maxX - dp(10f))).coerceIn(0, maxX)
    }

    private fun resolvedOrbY(sizePx: Int): Int {
        val minY = dp(28f)
        val maxY = (dm.heightPixels - sizePx - dp(28f)).coerceAtLeast(minY)
        return (savedOrbY ?: dp(180f)).coerceIn(minY, maxY)
    }

    fun render(state: PomodoroState, appInForeground: Boolean = true) {
        if (!PomodoroPermissionHelper.hasOverlayPermission(context)) {
            removeAll()
            return
        }
        when {
            state.phase == PomodoroPhase.IDLE -> {
                removeAll()
            }
            state.phase.isBreak && state.showBreakPrompt -> {
                if (lastPhase != state.phase || !panelVisible || panelCard?.tag != "break_prompt") {
                    dockAnimator?.cancel()
                    isDockedHidden = false
                    panelConfirmStop = false
                    panelVisible = true
                    hideShield()
                    removeOrb()
                    showOrUpdatePanel(state, animateIn = true)
                } else {
                    showOrUpdatePanel(state, animateIn = false)
                }
            }
            state.phase.isFinished -> {
                if (lastPhase != state.phase) {
                    dockAnimator?.cancel()
                    isDockedHidden = false
                    panelConfirmStop = false
                    panelVisible = true
                    hideShield()
                    removeOrb()
                    showOrUpdatePanel(state, animateIn = true)
                } else if (panelVisible) {
                    showOrUpdatePanel(state, animateIn = false)
                }
            }
            else -> {
                val shouldDock = state.dockedInStudy && appInForeground && !panelVisible
                if (panelVisible) {
                    removeOrb()
                    showOrUpdatePanel(state, animateIn = false)
                } else if (shouldDock) {
                    removePanelImmediate()
                    if (!isDockedHidden) {
                        isDockedHidden = true
                        animateOrbIntoDock(state)
                    }
                } else {
                    removePanelImmediate()
                    if (isDockedHidden) {
                        isDockedHidden = false
                        animateOrbOutOfDock(state)
                    } else {
                        showOrUpdateOrb(state)
                    }
                }
                if (shieldView != null) {
                    updateShieldCountdown(state)
                }
            }
        }
        lastPhase = state.phase
    }

    private fun animateOrbIntoDock(state: PomodoroState) {
        dockAnimator?.cancel()
        val orb = orbView ?: return
        val lp = orbParams ?: return
        val anchor = state.dockAnchor
        if (anchor == null || anchor.widthPx <= 0f) {
            removeOrb()
            return
        }
        val sizePx = orbSizePx()
        val startX = lp.x.toFloat()
        val startY = lp.y.toFloat()
        val targetX = anchor.leftPx + anchor.widthPx / 2f - sizePx / 2f
        val targetY = anchor.topPx + anchor.heightPx / 2f - sizePx / 2f

        dockAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 250L
            interpolator = easeIn
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                if (f >= 0.95f) {
                    orb.alpha = 0f
                    orb.visibility = View.INVISIBLE
                    return@addUpdateListener
                }
                lp.x = (startX + (targetX - startX) * f).toInt()
                lp.y = (startY + (targetY - startY) * f).toInt()
                orb.scaleX = 1f - 0.68f * f
                orb.scaleY = 1f - 0.68f * f
                orb.alpha = 1f - f
                runCatching { wm.updateViewLayout(orb, lp) }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    orb.alpha = 0f
                    orb.visibility = View.INVISIBLE
                    orb.post {
                        if (isDockedHidden) removeOrb()
                    }
                }
            })
            start()
        }
    }

    private fun animateOrbOutOfDock(state: PomodoroState) {
        dockAnimator?.cancel()
        val sizePx = orbSizePx()
        val targetX = resolvedOrbX(sizePx).toFloat()
        val targetY = resolvedOrbY(sizePx).toFloat()
        val anchor = state.dockAnchor

        showOrUpdateOrb(state)
        val orb = orbView ?: return
        val lp = orbParams ?: return
        if (anchor == null || anchor.widthPx <= 0f) {
            orb.scaleX = 1f; orb.scaleY = 1f; orb.alpha = 1f
            return
        }

        val startX = anchor.leftPx + anchor.widthPx / 2f - sizePx / 2f
        val startY = anchor.topPx + anchor.heightPx / 2f - sizePx / 2f
        lp.x = startX.toInt()
        lp.y = startY.toInt()
        orb.scaleX = 0.32f
        orb.scaleY = 0.32f
        orb.alpha = 0f
        runCatching { wm.updateViewLayout(orb, lp) }

        dockAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 270L
            interpolator = easeOut
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                lp.x = (startX + (targetX - startX) * f).toInt()
                lp.y = (startY + (targetY - startY) * f).toInt()
                orb.scaleX = 0.32f + 0.68f * f
                orb.scaleY = 0.32f + 0.68f * f
                orb.alpha = f
                runCatching { wm.updateViewLayout(orb, lp) }
            }
            start()
        }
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
        val backBtn = styledOverlayButton("立即返回刷了个题", state.accentColorArgb, Color.WHITE) {
            Haptics.tap()
            hideShield()
            runCatching { context.startActivity(PomodoroPermissionHelper.bringAppToFrontIntent(context)) }
        }
        val stopBtn = styledOverlayButton("强行停止", Color.argb(45, 255, 255, 255), Color.rgb(255, 170, 160)) { view ->
            if (!shieldConfirmStop) {
                Haptics.tick()
                shieldConfirmStop = true
                view.text = "再次点击确认停止"
                view.background = roundedBg(Color.rgb(185, 55, 55), dp(12f))
                view.setTextColor(Color.WHITE)
            } else {
                Haptics.ng()
                hideShield()
                controller.forceStop()
            }
        }
        root.addView(title)
        root.addView(timer)
        root.addView(backBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))
        root.addView(stopBtn, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(20f) })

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

    fun isShieldShowing(): Boolean = shieldView != null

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
        if (isDockedHidden) return
        val existing = orbView
        if (existing != null) {
            existing.update(state)
            return
        }
        val sizePx = orbSizePx()
        val orb = PomodoroOrbView(context).apply { update(state) }
        val initX = resolvedOrbX(sizePx)
        val initY = resolvedOrbY(sizePx)
        savedOrbX = initX
        savedOrbY = initY
        controller.updateOrbCenterXFrac((initX + sizePx / 2f) / dm.widthPixels.coerceAtLeast(1))

        val lp = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initX
            y = initY
        }
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        orb.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    dockAnimator?.cancel()
                    downX = e.rawX; downY = e.rawY
                    startX = lp.x; startY = lp.y
                    moved = false
                    orb.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90L).start()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - downX).toInt()
                    val dy = (e.rawY - downY).toInt()
                    if (abs(dx) > dp(4f) || abs(dy) > dp(4f)) moved = true
                    lp.x = (startX + dx).coerceIn(0, (dm.widthPixels - sizePx).coerceAtLeast(0))
                    lp.y = (startY + dy).coerceIn(dp(28f), (dm.heightPixels - sizePx - dp(28f)).coerceAtLeast(dp(28f)))
                    savedOrbX = lp.x
                    savedOrbY = lp.y
                    runCatching { wm.updateViewLayout(orb, lp) }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    orb.animate().scaleX(1f).scaleY(1f).setDuration(110L).start()
                    if (!moved && e.action == MotionEvent.ACTION_UP) {
                        Haptics.tap()
                        savedOrbX = lp.x
                        savedOrbY = lp.y
                        controller.updateOrbCenterXFrac((lp.x + sizePx / 2f) / dm.widthPixels.coerceAtLeast(1))
                        panelConfirmStop = false
                        panelVisible = true
                        removeOrb()
                        showOrUpdatePanel(controller.state.value, animateIn = true)
                    } else {
                        val centerX = lp.x + sizePx / 2
                        val snapX = if (centerX < dm.widthPixels / 2) dp(10f) else (dm.widthPixels - sizePx - dp(10f))
                        val fromX = lp.x
                        ValueAnimator.ofInt(fromX, snapX).apply {
                            duration = 170L
                            interpolator = easeOut
                            addUpdateListener { a ->
                                lp.x = a.animatedValue as Int
                                savedOrbX = lp.x
                                runCatching { wm.updateViewLayout(orb, lp) }
                            }
                            addListener(object : AnimatorListenerAdapter() {
                                override fun onAnimationEnd(animation: Animator) {
                                    savedOrbX = lp.x
                                    savedOrbY = lp.y
                                    controller.updateOrbCenterXFrac((lp.x + sizePx / 2f) / dm.widthPixels.coerceAtLeast(1))
                                    Haptics.tick()
                                }
                            })
                            start()
                        }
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

    private fun orbCenterOffsetFromScreenCenter(): Pair<Float, Float> {
        val sizePx = orbSizePx()
        val ox = resolvedOrbX(sizePx) + sizePx / 2f
        val oy = resolvedOrbY(sizePx) + sizePx / 2f
        return (ox - dm.widthPixels / 2f) to (oy - dm.heightPixels / 2f)
    }

    private fun collapsePanelToOrb() {
        if (panelAnimatingOut) return
        val card = panelCard
        val backdrop = panelBackdrop
        if (card == null || backdrop == null) {
            panelVisible = false
            removePanelImmediate()
            val s = controller.state.value
            if (s.phase.isActive) showOrUpdateOrb(s)
            return
        }
        panelAnimatingOut = true
        panelConfirmStop = false
        val (dx, dy) = orbCenterOffsetFromScreenCenter()
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 185L
            interpolator = easeIn
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                val inv = 1f - f
                backdrop.setBackgroundColor(Color.argb((88f * inv).toInt().coerceIn(0, 88), 0, 0, 0))
                card.translationX = dx * f
                card.translationY = dy * f
                val s = 1f - 0.72f * f
                card.scaleX = s
                card.scaleY = s
                card.alpha = inv
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    backdrop.visibility = View.INVISIBLE
                    card.visibility = View.INVISIBLE
                    backdrop.post {
                        panelAnimatingOut = false
                        panelVisible = false
                        removePanelImmediate()
                        Haptics.settle()
                        val s = controller.state.value
                        if (s.phase.isActive) {
                            if (s.dockedInStudy && controller.foregroundTracker.isForeground.value) {
                                isDockedHidden = true
                            } else {
                                showOrUpdateOrb(s)
                            }
                        }
                    }
                }
            })
            start()
        }
    }

    private fun showOrUpdatePanel(state: PomodoroState, animateIn: Boolean) {
        val isBreakPrompt = state.phase.isBreak && state.showBreakPrompt
        val expectedTag = when {
            isBreakPrompt -> "break_prompt"
            state.phase.isFinished -> "finished"
            else -> "config"
        }
        val current = panelCard
        if (current != null && panelBackdrop != null) {
            val tag = current.tag as? String
            if (tag == expectedTag) {
                current.findViewWithTag<TextView>("panel_timer")?.text = PomodoroEngine.formatCountdown(state.remainingMs)
                current.findViewWithTag<TextView>("panel_stats")?.text =
                    "今日专注 ${state.stats.todayCount} 次 · ${state.stats.todayMinutes} 分钟\n累计专注 ${state.stats.totalCount} 次 · ${state.stats.totalMinutes} 分钟"
                current.findViewWithTag<TextView>("panel_header")?.text =
                    if (isBreakPrompt) "专注完成" else phaseHeader(state.phase)
                current.findViewWithTag<TextView>("panel_pause_btn")?.text = if (state.phase.isRunning) "暂停" else "继续"
                return
            }
            removePanelImmediate()
        }

        val backdrop = object : FrameLayout(context) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    when {
                        isBreakPrompt -> {
                            controller.dismissBreakPrompt()
                            collapsePanelToOrb()
                        }
                        state.phase.isFinished -> {
                            panelVisible = false
                            removePanelImmediate()
                            controller.dismissFinished()
                        }
                        else -> collapsePanelToOrb()
                    }
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            setBackgroundColor(Color.argb(if (isBreakPrompt) 128 else 88, 0, 0, 0))
            isFocusableInTouchMode = true
            setOnClickListener {
                when {
                    isBreakPrompt -> {
                        Haptics.tick()
                        controller.dismissBreakPrompt()
                        collapsePanelToOrb()
                    }
                    state.phase.isFinished -> {
                        panelVisible = false
                        removePanelImmediate()
                        controller.dismissFinished()
                    }
                    else -> {
                        Haptics.tick()
                        collapsePanelToOrb()
                    }
                }
            }
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            tag = expectedTag
            isClickable = true // 拦截内部点击，不触发蒙层关闭
            background = roundedBg(Color.rgb(255, 253, 248), dp(26f)).apply {
                setStroke(dp(if (isBreakPrompt) 1.8f else 1.2f), state.accentColorArgb)
            }
            setPadding(
                dp(if (isBreakPrompt) 24f else 20f),
                dp(if (isBreakPrompt) 26f else 18f),
                dp(if (isBreakPrompt) 24f else 20f),
                dp(if (isBreakPrompt) 24f else 18f)
            )
            elevation = dp(12f).toFloat()
        }

        val header = TextView(context).apply {
            tag = "panel_header"
            text = if (isBreakPrompt) "专注完成" else phaseHeader(state.phase)
            textSize = if (isBreakPrompt) 21f else 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(28, 27, 25))
            gravity = Gravity.CENTER
        }
        card.addView(header)

        if (isBreakPrompt) {
            val quoteTv = TextView(context).apply {
                text = state.finishedQuote.ifBlank { "站起来活动一下、看看远处，让大脑充个电。" }
                textSize = 14f
                setTextColor(Color.rgb(90, 84, 73))
                gravity = Gravity.CENTER
                setPadding(0, dp(10f), 0, dp(4f))
            }
            card.addView(quoteTv)
            val timerTv = TextView(context).apply {
                tag = "panel_timer"
                text = PomodoroEngine.formatCountdown(state.remainingMs)
                textSize = 44f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                setTextColor(state.accentColorArgb)
                gravity = Gravity.CENTER
                setPadding(0, dp(12f), 0, dp(14f))
            }
            card.addView(timerTv)
        } else if (state.phase.isFinished) {
            val quoteTv = TextView(context).apply {
                text = state.finishedQuote
                textSize = 13.5f
                setTextColor(Color.rgb(90, 84, 73))
                gravity = Gravity.CENTER
                setPadding(0, dp(8f), 0, dp(12f))
            }
            card.addView(quoteTv)
        } else {
            val timerTv = TextView(context).apply {
                tag = "panel_timer"
                text = PomodoroEngine.formatCountdown(state.remainingMs)
                textSize = 30f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                setTextColor(state.accentColorArgb)
                gravity = Gravity.CENTER
                setPadding(0, dp(8f), 0, dp(8f))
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
            setPadding(dp(12f), dp(9f), dp(12f), dp(9f))
        }
        card.addView(statsTv)

        if (isBreakPrompt) {
            val actions = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(18f), 0, 0)
            }
            val closeBreakBtn = styledOverlayButton("关闭页面（继续休息）", state.accentColorArgb, Color.WHITE) {
                Haptics.tap()
                controller.dismissBreakPrompt()
                collapsePanelToOrb()
            }
            val skipBtn = styledOverlayButton("跳过休息", Color.rgb(238, 234, 224), Color.rgb(80, 75, 68)) {
                panelVisible = false
                removePanelImmediate()
                controller.skipBreak()
            }
            actions.addView(closeBreakBtn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
            actions.addView(skipBtn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10f) })
            card.addView(actions)
        } else if (state.phase.isFinished) {
            val actions = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(14f), 0, 0)
            }
            val primaryBtn = styledOverlayButton(
                if (state.phase == PomodoroPhase.FINISHED_FOCUS) "开始休息 ${state.breakMinutes}m" else "再来一轮 ${state.focusMinutes}m",
                state.accentColorArgb,
                Color.WHITE
            ) {
                Haptics.tap()
                panelVisible = false
                removePanelImmediate()
                if (state.phase == PomodoroPhase.FINISHED_FOCUS) controller.startBreak() else controller.startFocus()
            }
            val closeBtn = styledOverlayButton("关闭", Color.rgb(238, 234, 224), Color.rgb(80, 75, 68)) {
                Haptics.tap()
                panelVisible = false
                removePanelImmediate()
                controller.dismissFinished()
            }
            actions.addView(primaryBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.4f).apply { marginEnd = dp(8f) })
            actions.addView(closeBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            card.addView(actions)
        } else {
            // 运行中不再显示时间调整，只保留增强模式开关与操作按钮
            val enhRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(10f), 0, dp(12f))
            }
            enhRow.addView(TextView(context).apply {
                text = "增强模式（切出拉回）"
                textSize = 13f
                setTextColor(Color.rgb(40, 38, 35))
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            enhRow.addView(Switch(context).apply {
                isChecked = state.enhancedMode
                setOnCheckedChangeListener { _, checked ->
                    Haptics.tick()
                    controller.updateConfig(enhancedMode = checked)
                }
            })
            card.addView(enhRow)

            val btnRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            val pauseBtn = styledOverlayButton(
                if (state.phase.isRunning) "暂停" else "继续",
                state.accentColorArgb,
                Color.WHITE
            ) {
                controller.togglePause()
            }.apply { tag = "panel_pause_btn" }
            val hideBtn = styledOverlayButton("收起", Color.rgb(238, 234, 224), Color.rgb(70, 66, 60)) {
                Haptics.tick()
                collapsePanelToOrb()
            }
            btnRow.addView(pauseBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8f) })
            btnRow.addView(hideBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            card.addView(btnRow)

            val stopLabel = if (state.phase.isBreak) "跳过休息" else "强行停止"
            val stopBtn = styledOverlayButton(stopLabel, Color.rgb(252, 232, 230), Color.rgb(185, 55, 55)) { view ->
                if (state.phase.isBreak) {
                    panelVisible = false
                    panelConfirmStop = false
                    removePanelImmediate()
                    controller.skipBreak()
                } else if (!panelConfirmStop) {
                    Haptics.tick()
                    panelConfirmStop = true
                    view.text = "确认强行停止？再次点击停止"
                    view.setTextColor(Color.WHITE)
                    view.background = roundedBg(Color.rgb(185, 55, 55), dp(12f))
                } else {
                    panelVisible = false
                    panelConfirmStop = false
                    removePanelImmediate()
                    controller.forceStop()
                }
            }
            card.addView(stopBtn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10f) })
        }

        val widthPx = if (isBreakPrompt) {
            (dm.widthPixels * 0.92f).toInt().coerceAtMost(dp(380f))
        } else {
            (dm.widthPixels * 0.84f).toInt().coerceAtMost(dp(340f))
        }
        val cardLp = FrameLayout.LayoutParams(widthPx, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        backdrop.addView(card, cardLp)

        val winLp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )

        runCatching {
            wm.addView(backdrop, winLp)
            panelBackdrop = backdrop
            panelCard = card
            backdrop.requestFocus()
            if (animateIn) {
                val (dx, dy) = orbCenterOffsetFromScreenCenter()
                backdrop.alpha = 0f
                backdrop.animate().alpha(1f).setDuration(200L).start()
                card.translationX = dx
                card.translationY = dy
                card.scaleX = 0.28f
                card.scaleY = 0.28f
                card.alpha = 0f
                card.animate()
                    .translationX(0f)
                    .translationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(1f)
                    .setDuration(240L)
                    .setInterpolator(easeOut)
                    .withEndAction { Haptics.settle() }
                    .start()
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun styledOverlayButton(
        label: String,
        bgColor: Int,
        textColor: Int,
        onClick: (TextView) -> Unit
    ): TextView = TextView(context).apply {
        text = label
        textSize = 14f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setTextColor(textColor)
        background = roundedBg(bgColor, dp(12f))
        setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
        elevation = 0f
        isClickable = true
        setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> v.alpha = 0.78f
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.alpha = 1f
            }
            false
        }
        setOnClickListener { onClick(this) }
    }

    private fun phaseHeader(phase: PomodoroPhase): String = when (phase) {
        PomodoroPhase.FINISHED_FOCUS -> "本轮专注圆满完成！"
        PomodoroPhase.FINISHED_BREAK -> "休息结束啦"
        PomodoroPhase.FOCUS_RUNNING -> "番茄钟 · 专注中"
        PomodoroPhase.FOCUS_PAUSED -> "番茄钟 · 已暂停"
        PomodoroPhase.BREAK_RUNNING -> "番茄钟 · 休息中"
        PomodoroPhase.BREAK_PAUSED -> "番茄钟 · 休息暂停"
        PomodoroPhase.IDLE -> "番茄钟"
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

    private fun removePanelImmediate() {
        panelBackdrop?.let { runCatching { wm.removeView(it) } }
        panelBackdrop = null
        panelCard = null
    }

    fun removeAll() {
        dockAnimator?.cancel()
        removeOrb()
        removePanelImmediate()
        hideShield()
        panelVisible = false
        panelConfirmStop = false
        panelAnimatingOut = false
        isDockedHidden = false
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

package com.example.service

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.example.MainActivity
import com.example.engine.EngineState
import com.example.engine.PilotUiState

/**
 * Big floating top HUD bar shown during background listening when SYSTEM_ALERT_WINDOW is granted.
 * Displays live speech-to-text transcripts ("writes what I say"), engine status,
 * inline Confirm/Cancel buttons when gated, and an immediate Stop button.
 */
class VoiceOverlayBarController(
    private val context: Context,
    private val onStopClicked: () -> Unit,
    private val onConfirmClicked: () -> Unit,
    private val onCancelClicked: () -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var rootView: LinearLayout? = null
    private var pulseDot: View? = null
    private var statusBadge: TextView? = null
    private var backendBadge: TextView? = null
    private var transcriptView: TextView? = null
    private var replyView: TextView? = null
    private var actionRow: LinearLayout? = null
    private var confirmBtn: Button? = null
    private var cancelBtn: Button? = null
    private var pulseAnimator: ObjectAnimator? = null

    fun canShowOverlay(): Boolean = Settings.canDrawOverlays(context)

    fun show() {
        mainHandler.post {
            if (!canShowOverlay() || rootView != null) return@post

            val density = context.resources.displayMetrics.density
            fun dp(value: Int): Int = (value * density).toInt()

            val outer = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(20).toFloat()
                    setColor(Color.parseColor("#F20C1622"))
                    setStroke(dp(2), Color.parseColor("#00E5D4"))
                }
                elevation = dp(12).toFloat()
            }

            // Header row: pulsing dot + state badge + wake hint + STOP pill
            val headerRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val dot = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#00E5D4"))
                }
            }
            pulseDot = dot
            headerRow.addView(dot, LinearLayout.LayoutParams(dp(12), dp(12)).apply {
                marginEnd = dp(8)
            })

            val status = TextView(context).apply {
                text = "LISTENING"
                setTextColor(Color.parseColor("#00E5D4"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            }
            statusBadge = status
            headerRow.addView(status, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(8)
            })

            val backend = TextView(context).apply {
                text = "VoicePilot Top Bar"
                setTextColor(Color.parseColor("#9FB3C8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            backendBadge = backend
            headerRow.addView(backend, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

            val openBtn = TextView(context).apply {
                text = "OPEN"
                setTextColor(Color.parseColor("#EAF2FA"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(10), dp(6), dp(10), dp(6))
                background = GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    setColor(Color.parseColor("#1D3045"))
                }
                setOnClickListener {
                    val launch = android.content.Intent(context, MainActivity::class.java).apply {
                        addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    }
                    context.startActivity(launch)
                }
            }
            headerRow.addView(openBtn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(6) })

            val stopBtn = TextView(context).apply {
                text = "STOP"
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(12), dp(6), dp(12), dp(6))
                background = GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    setColor(Color.parseColor("#E5394D"))
                }
                setOnClickListener { onStopClicked() }
            }
            headerRow.addView(stopBtn)
            outer.addView(headerRow)

            // Big live transcript area ("writes what I say")
            val transcript = TextView(context).apply {
                text = "Listening… speak now"
                setTextColor(Color.parseColor("#FFFFFF"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(8), 0, dp(2))
            }
            transcriptView = transcript
            outer.addView(transcript)

            // Secondary reply / matched intent line
            val reply = TextView(context).apply {
                text = ""
                setTextColor(Color.parseColor("#9FB3C8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                visibility = View.GONE
            }
            replyView = reply
            outer.addView(reply)

            // Inline Confirm / Cancel row for confirmation or disambiguation
            val actions = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                visibility = View.GONE
                setPadding(0, dp(8), 0, 0)
            }
            val cancel = Button(context).apply {
                text = "Cancel"
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(Color.parseColor("#2B3D52"))
                }
                setOnClickListener { onCancelClicked() }
            }
            val confirm = Button(context).apply {
                text = "Confirm"
                setTextColor(Color.parseColor("#00201E"))
                typeface = Typeface.DEFAULT_BOLD
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(Color.parseColor("#00E5D4"))
                }
                setOnClickListener { onConfirmClicked() }
            }
            cancelBtn = cancel
            confirmBtn = confirm
            actions.addView(cancel, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(8) })
            actions.addView(confirm, LinearLayout.LayoutParams(0, dp(42), 1f))
            actionRow = actions
            outer.addView(actions)

            val statusBarHeight = getStatusBarHeightPx()
            val container = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), statusBarHeight + dp(6), dp(10), dp(4))
                addView(outer)
            }

            val windowType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                windowType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
            }

            runCatching {
                windowManager.addView(container, params)
                rootView = container
                startDotPulse(dot)
            }
        }
    }

    fun update(
        uiState: PilotUiState,
        partialText: String,
        rmsDb: Float,
        wakeWordEnabled: Boolean,
        wakePhrase: String
    ) {
        mainHandler.post {
            if (rootView == null) return@post

            val needsDecision = uiState.pendingAction != null || uiState.disambiguationPrompt != null
            val accentColor = when {
                needsDecision -> Color.parseColor("#FFB020")
                uiState.engineState == EngineState.FAILED -> Color.parseColor("#FF4D5E")
                uiState.engineState == EngineState.SUCCESS -> Color.parseColor("#2EE59D")
                else -> Color.parseColor("#00E5D4")
            }

            (pulseDot?.background as? GradientDrawable)?.setColor(accentColor)
            val containerCard = rootView?.getChildAt(0)
            (containerCard?.background as? GradientDrawable)?.setStroke(
                (2 * context.resources.displayMetrics.density).toInt(),
                accentColor
            )

            statusBadge?.setTextColor(accentColor)
            statusBadge?.text = uiState.engineState.name

            backendBadge?.text = if (wakeWordEnabled) {
                "Wake: \"$wakePhrase\""
            } else {
                "Always-On Commands"
            }

            // Live speech-to-text display: prioritize active partial speech, then latest transcript
            val displaySpeech = when {
                partialText.isNotBlank() -> "“$partialText”"
                uiState.rawTranscript.isNotBlank() -> "“${uiState.rawTranscript}”"
                wakeWordEnabled -> "Say \"$wakePhrase\" + command…"
                else -> "Listening… speak a command"
            }
            transcriptView?.text = displaySpeech

            val secondaryLine = when {
                uiState.pendingAction != null -> uiState.pendingAction.summaryPrompt
                uiState.disambiguationPrompt != null -> uiState.disambiguationPrompt.question
                uiState.spokenReply.isNotBlank() -> uiState.spokenReply
                uiState.errorDetail.isNotBlank() -> uiState.errorDetail
                else -> ""
            }
            if (secondaryLine.isNotBlank()) {
                replyView?.text = secondaryLine
                replyView?.visibility = View.VISIBLE
            } else {
                replyView?.visibility = View.GONE
            }

            actionRow?.visibility = if (needsDecision) View.VISIBLE else View.GONE
            if (uiState.disambiguationPrompt != null) {
                confirmBtn?.text = "Yes, ${uiState.disambiguationPrompt.suggestedLabel}"
            } else {
                confirmBtn?.text = "Confirm / Send"
            }

            // Subtle scale feedback from mic RMS
            val dotScale = 1.0f + (rmsDb.coerceIn(0f, 12f) / 24f)
            pulseDot?.scaleX = dotScale
            pulseDot?.scaleY = dotScale
        }
    }

    fun hide() {
        mainHandler.post {
            pulseAnimator?.cancel()
            pulseAnimator = null
            rootView?.let { view ->
                runCatching { windowManager.removeView(view) }
            }
            rootView = null
            pulseDot = null
            statusBadge = null
            backendBadge = null
            transcriptView = null
            replyView = null
            actionRow = null
        }
    }

    private fun startDotPulse(dot: View) {
        pulseAnimator?.cancel()
        pulseAnimator = ObjectAnimator.ofFloat(dot, View.ALPHA, 1.0f, 0.35f).apply {
            duration = 650
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            start()
        }
    }

    private fun getStatusBarHeightPx(): Int {
        val resId = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resId > 0) context.resources.getDimensionPixelSize(resId) else 0
    }
}

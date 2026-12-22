package com.neura.aura

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.text.method.PasswordTransformationMethod
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import kotlin.math.roundToInt

class MainActivity : Activity() {

    private enum class Tab(val key: String) {
        HOME("home"),
        NOTE("note"),
        TUNE("tune"),
        SYSTEM("system")
    }

    private lateinit var prefs: NeuraPrefs
    private lateinit var noteStore: NoteStore
    private lateinit var noteLockStore: NoteLockStore
    private lateinit var tracker: ScreenTimeTracker
    private val handler = Handler(Looper.getMainLooper())

    private var activeTab: Tab = Tab.HOME
    private var activeNoteKind: NoteKind = NoteKind.TODO
    private val unlockedKinds = mutableSetOf<NoteKind>()
    private var showSetLockPanel: Boolean = false
    private var showPreviewBar: Boolean = false
    private var previewOverrideProgress: Float? = null

    private var systemTopInset = 0
    private var systemBottomInset = 0

    // Tab hosts & nav
    private lateinit var homeScroll: ScrollView
    private lateinit var noteScroll: ScrollView
    private lateinit var tuneScroll: ScrollView
    private lateinit var systemScroll: ScrollView
    private lateinit var heroTopSpacer: View
    private lateinit var noteTopSpacer: View
    private lateinit var tuneTopSpacer: View
    private lateinit var systemTopSpacer: View
    private lateinit var bottomNavBar: LinearLayout
    private val navItems = mutableMapOf<Tab, NavItemViews>()

    // Home views
    private lateinit var heroAuraView: HeroAuraView
    private lateinit var topTargetPillText: TextView
    private lateinit var stateDotView: View
    private lateinit var heroDurationText: TextView
    private lateinit var heroTargetText: TextView
    private lateinit var heroSubtitleText: TextView
    private lateinit var previewPanel: LinearLayout
    private lateinit var previewSliderLabel: TextView
    private lateinit var previewSeekBar: SeekBar
    private lateinit var resetLiveBtn: TextView

    private lateinit var quickStartBox: FrameLayout
    private lateinit var quickStartIcon: ImageView
    private lateinit var quickStartDot: View
    private lateinit var quickStartLabel: TextView
    private lateinit var quickPreviewBox: FrameLayout
    private lateinit var quickPreviewDot: View

    private lateinit var bannerTitle: TextView
    private lateinit var bannerSubtitle: TextView
    private lateinit var bannerMetaLabel: TextView
    private lateinit var bannerPill: TextView
    private lateinit var summaryMetaText: TextView

    // Note views
    private lateinit var noteTabTodo: TextView
    private lateinit var noteTabNotTodo: TextView
    private lateinit var noteInputRow: LinearLayout
    private lateinit var noteInput: EditText
    private lateinit var noteListContainer: LinearLayout
    private lateinit var noteCountRow: LinearLayout
    private lateinit var noteCountText: TextView
    private lateinit var noteLockControlsRow: LinearLayout
    private lateinit var noteLockCard: LinearLayout
    private lateinit var noteUnlockTitle: TextView
    private lateinit var noteUnlockInput: EditText
    private lateinit var noteUnlockError: TextView
    private lateinit var noteSetLockCard: LinearLayout
    private lateinit var noteSetLockTitle: TextView
    private lateinit var noteNewPwInput: EditText
    private lateinit var noteConfirmPwInput: EditText
    private lateinit var noteSetLockError: TextView

    // Tune views
    private val targetChips = mutableMapOf<Int, TextView>()
    private lateinit var targetValueLabel: TextView
    private lateinit var targetSeekBar: SeekBar
    private lateinit var intensityValueLabel: TextView
    private lateinit var intensitySeekBar: SeekBar
    private lateinit var thicknessValueLabel: TextView
    private lateinit var thicknessSeekBar: SeekBar
    private val motionChips = mutableMapOf<MotionMode, TextView>()
    private lateinit var bootSwitch: Switch

    // System views
    private lateinit var daemonServiceStateText: TextView
    private lateinit var daemonWatchdogStateText: TextView
    private lateinit var tileOverlay: PermTileViews
    private lateinit var tileNotif: PermTileViews
    private lateinit var tileUsage: PermTileViews
    private lateinit var tileBattery: PermTileViews

    private data class NavItemViews(
        val pill: FrameLayout,
        val icon: ImageView,
        val label: TextView
    )

    private data class PermTileViews(
        val root: LinearLayout,
        val statusDot: View,
        val status: TextView
    )

    private val refreshTick = object : Runnable {
        override fun run() {
            if (previewOverrideProgress == null) renderUsageState()
            updateActionState()
            updateDaemonCard()
            handler.postDelayed(this, 1_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = NeuraPrefs(this)
        noteStore = NoteStore(this)
        noteLockStore = NoteLockStore(this)
        tracker = ScreenTimeTracker(this, prefs)

        window.setDecorFitsSystemWindows(false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(COLOR_OLED)
            // Prevent EditText in Note tab from popping the keyboard on launch.
            isFocusableInTouchMode = true
        }

        val pageHost = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        homeScroll = buildHomeTab()
        noteScroll = buildNoteTab()
        tuneScroll = buildTuneTab()
        systemScroll = buildSystemTab()
        pageHost.addView(homeScroll)
        pageHost.addView(noteScroll)
        pageHost.addView(tuneScroll)
        pageHost.addView(systemScroll)

        bottomNavBar = buildBottomNav()

        root.addView(pageHost)
        root.addView(bottomNavBar)

        root.setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            )
            systemTopInset = bars.top
            systemBottomInset = bars.bottom
            applyInsets()
            insets
        }

        setContentView(root)
        switchTab(Tab.HOME)
        applyTabFromIntent(intent)
        syncControlsFromPrefs()
        renderNotes()
        renderUsageState()
        refreshPermissions()
        updateDaemonCard()
        updateActionState()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent != null) applyTabFromIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        heroAuraView.setPaused(activeTab != Tab.HOME)
        AuraOverlayService.kickIfRunning()
        tracker.syncWithUsageStatsIfPermitted {
            if (previewOverrideProgress == null) renderUsageState()
        }
        syncControlsFromPrefs()
        refreshPermissions()
        updateDaemonCard()
        updateActionState()
        handler.removeCallbacks(refreshTick)
        handler.post(refreshTick)
    }

    override fun onPause() {
        handler.removeCallbacks(refreshTick)
        heroAuraView.setPaused(true)
        super.onPause()
    }

    override fun onStop() {
        // Re-lock protected note tabs whenever the user leaves the app.
        if (noteLockStore.isLockEnabled(NoteKind.TODO) || noteLockStore.isLockEnabled(NoteKind.NOT_TODO)) {
            unlockedKinds.clear()
            showSetLockPanel = false
            renderNotes()
        }
        super.onStop()
    }

    override fun onDestroy() {
        handler.removeCallbacks(refreshTick)
        AuraOverlayService.setPreviewProgress(null)
        tracker.shutdown()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshPermissions()
        updateActionState()
    }

    private fun applyTabFromIntent(intent: Intent) {
        val raw = intent.getStringExtra(EXTRA_TAB)?.lowercase() ?: return
        when (raw) {
            "note_nottodo" -> {
                activeNoteKind = NoteKind.NOT_TODO
                renderNotes()
                switchTab(Tab.NOTE)
            }
            "note", "note_todo" -> {
                activeNoteKind = NoteKind.TODO
                renderNotes()
                switchTab(Tab.NOTE)
            }
            "tune" -> switchTab(Tab.TUNE)
            "system" -> switchTab(Tab.SYSTEM)
            "home" -> switchTab(Tab.HOME)
        }
    }

    private fun applyInsets() {
        heroTopSpacer.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            systemTopInset + dp(10)
        )
        listOf(noteTopSpacer, tuneTopSpacer, systemTopSpacer).forEach {
            it.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                systemTopInset + dp(16)
            )
        }
        bottomNavBar.setPadding(dp(8), dp(8), dp(8), systemBottomInset + dp(8))
    }

    // =========================================================================
    // TAB 1: HOME (Optical glass horizon + 70:20:10 neutral layout)
    // =========================================================================
    private fun buildHomeTab(): ScrollView {
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            setBackgroundColor(COLOR_OLED)
            layoutParams = matchParentFrame()
        }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(24))
        }

        val heroFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        heroAuraView = HeroAuraView(this)
        heroFrame.addView(heroAuraView, matchParentFrame())

        val heroFg = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), 0, dp(18), dp(22))
        }

        heroTopSpacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34))
        }
        heroFg.addView(heroTopSpacer)
        heroFg.addView(buildHomeTopBar())
        heroFg.addView(spacer(dp(36)))

        // "Daily Screen Time"   >
        val labelRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener { switchTab(Tab.TUNE) }
            addView(TextView(context).apply {
                text = "Daily Screen Time"
                setTextColor(COLOR_TEXT_SECONDARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(iconView(R.drawable.ic_chevron_right, dp(18), COLOR_TEXT_PRIMARY))
        }
        heroFg.addView(labelRow)
        heroFg.addView(spacer(dp(10)))

        // Hero metric: (small accent dot)  38m  of 1h 00m
        val metricRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            stateDotView = View(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply {
                    rightMargin = dp(10)
                }
                background = roundedDrawable(COLOR_ACCENT, dp(999).toFloat(), 0x55FFFFFF, dp(1))
            }
            addView(stateDotView)

            heroDurationText = TextView(context).apply {
                text = "0m"
                setTextColor(COLOR_TEXT_PRIMARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 42f)
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                letterSpacing = -0.025f
                includeFontPadding = false
                layoutParams = wrapContentLinear()
            }
            addView(heroDurationText)

            heroTargetText = TextView(context).apply {
                text = "of 1h 00m"
                setTextColor(COLOR_TEXT_SECONDARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                layoutParams = wrapContentLinear().apply {
                    leftMargin = dp(8)
                    topMargin = dp(11)
                }
            }
            addView(heroTargetText)
        }
        heroFg.addView(metricRow)
        heroFg.addView(spacer(dp(6)))

        heroSubtitleText = TextView(this).apply {
            text = "≈ 1h 00m left • Calm"
            setTextColor(COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            layoutParams = wrapContentLinear()
        }
        heroFg.addView(heroSubtitleText)

        previewPanel = buildPreviewScrubberPanel().apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(16) }
        }
        heroFg.addView(previewPanel)

        heroFg.addView(spacer(dp(38)))
        heroFg.addView(buildQuickActionRow())

        heroFrame.addView(
            heroFg,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )
        col.addView(heroFrame)

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), 0)
        }

        // Banner (explicitly excluded from 70:20:10 rule)
        body.addView(buildStatusBannerCard())
        body.addView(spacer(dp(22)))

        body.addView(TextView(this).apply {
            text = "QUICK PRESETS"
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            letterSpacing = 0.05f
        })
        body.addView(spacer(dp(12)))
        body.addView(buildPresetsCarousel())
        body.addView(spacer(dp(18)))
        body.addView(buildSummaryBar())

        col.addView(body)
        scroll.addView(col)
        return scroll
    }

    private fun buildHomeTopBar(): View {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL

            val badge = FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
                background = roundedDrawable(0x14FFFFFF, dp(999).toFloat(), 0x99FFFFFF.toInt(), dp(1))
                addView(iconView(R.drawable.ic_launcher_foreground, dp(32), COLOR_TEXT_PRIMARY).apply {
                    layoutParams = FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER)
                })
            }
            addView(badge)

            val pill = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(8), dp(12), dp(8))
                background = roundedDrawable(COLOR_CARD_DARK, dp(999).toFloat(), COLOR_BORDER, dp(1))
                layoutParams = wrapContentLinear().apply { leftMargin = dp(10) }
                setOnClickListener { switchTab(Tab.TUNE) }

                topTargetPillText = TextView(context).apply {
                    text = "1h 00m target"
                    setTextColor(COLOR_TEXT_PRIMARY)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                }
                addView(topTargetPillText)
                addView(TextView(context).apply {
                    text = " ⌄"
                    setTextColor(COLOR_TEXT_SECONDARY)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setPadding(dp(2), 0, 0, dp(3))
                })
            }
            addView(pill)

            addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
            addView(topIconButton(R.drawable.ic_eye) { togglePreviewBar() })
            addView(topIconButton(R.drawable.ic_bell) { switchTab(Tab.SYSTEM) })
        }
    }

    /**
     * 3 uniform 70%-neutral squircles (#26262B fill, #42424A border).
     * Active state indicated cleanly by a small 8dp #8B6BFF (10% accent) indicator dot.
     */
    private fun buildQuickActionRow(): View {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )

            // 1. Start / Stop
            val startCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setOnClickListener { handlePrimaryToggle() }
                quickStartBox = FrameLayout(context).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(64), dp(64))
                    background = roundedDrawable(COLOR_SQUIRCLE, dp(18).toFloat(), COLOR_SQUIRCLE_BORDER, dp(1))
                    quickStartIcon = iconView(R.drawable.ic_play, dp(24), COLOR_TEXT_PRIMARY).apply {
                        layoutParams = FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER)
                    }
                    quickStartDot = View(context).apply {
                        visibility = View.GONE
                        background = roundedDrawable(COLOR_ACCENT, dp(999).toFloat(), 0, 0)
                        layoutParams = FrameLayout.LayoutParams(dp(8), dp(8), Gravity.TOP or Gravity.END).apply {
                            topMargin = dp(8)
                            rightMargin = dp(8)
                        }
                    }
                    addView(quickStartIcon)
                    addView(quickStartDot)
                }
                addView(quickStartBox)
                quickStartLabel = TextView(context).apply {
                    text = "Start"
                    setTextColor(COLOR_TEXT_PRIMARY)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                    layoutParams = wrapContentLinear().apply { topMargin = dp(8) }
                }
                addView(quickStartLabel)
            }
            addView(startCol)
            addView(hSpacer(dp(24)))

            // 2. Preview
            val previewCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setOnClickListener { togglePreviewBar() }
                quickPreviewBox = FrameLayout(context).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(64), dp(64))
                    background = roundedDrawable(COLOR_SQUIRCLE, dp(18).toFloat(), COLOR_SQUIRCLE_BORDER, dp(1))
                    addView(iconView(R.drawable.ic_eye, dp(23), COLOR_TEXT_PRIMARY).apply {
                        layoutParams = FrameLayout.LayoutParams(dp(23), dp(23), Gravity.CENTER)
                    })
                    quickPreviewDot = View(context).apply {
                        visibility = View.GONE
                        background = roundedDrawable(COLOR_ACCENT, dp(999).toFloat(), 0, 0)
                        layoutParams = FrameLayout.LayoutParams(dp(8), dp(8), Gravity.TOP or Gravity.END).apply {
                            topMargin = dp(8)
                            rightMargin = dp(8)
                        }
                    }
                    addView(quickPreviewDot)
                }
                addView(quickPreviewBox)
                addView(TextView(context).apply {
                    text = "Preview"
                    setTextColor(COLOR_TEXT_PRIMARY)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                    layoutParams = wrapContentLinear().apply { topMargin = dp(8) }
                })
            }
            addView(previewCol)
            addView(hSpacer(dp(24)))

            // 3. Notes shortcut
            val noteCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setOnClickListener { switchTab(Tab.NOTE) }
                addView(FrameLayout(context).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(64), dp(64))
                    background = roundedDrawable(COLOR_SQUIRCLE, dp(18).toFloat(), COLOR_SQUIRCLE_BORDER, dp(1))
                    addView(iconView(R.drawable.ic_note, dp(22), COLOR_TEXT_PRIMARY).apply {
                        layoutParams = FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)
                    })
                })
                addView(TextView(context).apply {
                    text = "Notes"
                    setTextColor(COLOR_TEXT_PRIMARY)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                    layoutParams = wrapContentLinear().apply { topMargin = dp(8) }
                })
            }
            addView(noteCol)
        }
    }

    private fun buildPreviewScrubberPanel(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = roundedDrawable(0xE0141417.toInt(), dp(16).toFloat(), COLOR_BORDER, dp(1))

            val header = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                previewSliderLabel = TextView(context).apply {
                    text = "Live • 0%"
                    setTextColor(COLOR_TEXT_PRIMARY)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                addView(previewSliderLabel)

                resetLiveBtn = TextView(context).apply {
                    text = "Reset live"
                    setTextColor(COLOR_ON_SECONDARY)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    setPadding(dp(10), dp(4), dp(10), dp(4))
                    background = roundedDrawable(COLOR_SECONDARY_PILL, dp(999).toFloat(), 0, 0)
                    setOnClickListener {
                        previewOverrideProgress = null
                        AuraOverlayService.setPreviewProgress(null)
                        renderUsageState()
                    }
                }
                addView(resetLiveBtn)
            }
            addView(header)

            previewSeekBar = SeekBar(context).apply {
                max = 130
                progressTintList = ColorStateList.valueOf(COLOR_ACCENT)
                thumbTintList = ColorStateList.valueOf(COLOR_TEXT_PRIMARY)
                progressBackgroundTintList = ColorStateList.valueOf(0x38FFFFFF)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(6) }
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                        if (!fromUser) return
                        val p = value / 100f
                        previewOverrideProgress = p
                        AuraOverlayService.setPreviewProgress(p)
                        renderUsageState()
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                    override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
                })
            }
            addView(previewSeekBar)
        }
    }

    private fun buildStatusBannerCard(): View {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            // Banner intentionally keeps deep plum surface (excluded from 70:20:10 rule).
            background = roundedDrawable(COLOR_BANNER_PLUM, dp(18).toFloat(), 0x26A78BFA, dp(1))
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) switchTab(Tab.SYSTEM)
                else switchTab(Tab.TUNE)
            }

            bannerTitle = TextView(context).apply {
                text = "24/7 Ambient Aura"
                setTextColor(COLOR_TEXT_PRIMARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
            }
            addView(bannerTitle)
            addView(spacer(dp(4)))

            bannerSubtitle = TextView(context).apply {
                text = "Auto-restarts if closed • 0% CPU when screen off."
                setTextColor(0xFFC8C2D8.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            }
            addView(bannerSubtitle)
            addView(spacer(dp(12)))

            val metaRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                bannerMetaLabel = TextView(context).apply {
                    text = "Shader pacing"
                    setTextColor(0xFFB5AECC.toInt())
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                }
                addView(bannerMetaLabel)
                addView(hSpacer(dp(10)))

                bannerPill = TextView(context).apply {
                    text = "30 fps"
                    setTextColor(COLOR_TEXT_PRIMARY)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                    typeface = Typeface.create("sans-serif", Typeface.BOLD)
                    setPadding(dp(12), dp(4), dp(12), dp(4))
                    background = roundedDrawable(COLOR_ACCENT, dp(999).toFloat(), 0, 0)
                }
                addView(bannerPill)
            }
            addView(metaRow)
        }
    }

    private fun buildPresetsCarousel(): View {
        val hsv = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

        data class Preset(
            val iconRes: Int,
            val title: String,
            val desc: String,
            val badge: String,
            val targetMin: Int,
            val intensity: Float,
            val thickness: Float,
            val mode: MotionMode
        )

        val presets = listOf(
            Preset(R.drawable.ic_clock, "Deep Focus", "Strict 30m limit with vivid edge glow", "30m", 30, 0.85f, 1.05f, MotionMode.ADAPTIVE),
            Preset(R.drawable.ic_layers, "Balanced Day", "Default 1h limit with 30fps plumes", "1h", 60, 0.78f, 1.00f, MotionMode.ADAPTIVE),
            Preset(R.drawable.ic_bolt, "Ultra Eco", "Gentle 12fps drift for max battery", "12 fps", 60, 0.68f, 0.92f, MotionMode.ECO),
            Preset(R.drawable.ic_eye, "Zero Motion", "Static edge halo, 0fps draw cost", "0 fps", 60, 0.62f, 0.85f, MotionMode.STATIC)
        )

        presets.forEachIndexed { idx, p ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(14), dp(14), dp(14))
                layoutParams = LinearLayout.LayoutParams(dp(166), dp(164)).apply {
                    if (idx > 0) leftMargin = dp(10)
                }
                background = roundedDrawable(COLOR_CARD_DARK, dp(16).toFloat(), COLOR_BORDER, dp(1))
                setOnClickListener {
                    prefs.targetMinutes = p.targetMin
                    prefs.intensity = p.intensity
                    prefs.thicknessScale = p.thickness
                    prefs.motionMode = p.mode
                    syncControlsFromPrefs()
                    renderUsageState()
                    updateActionState()
                    Toast.makeText(this@MainActivity, "${p.title} applied", Toast.LENGTH_SHORT).show()
                }

                addView(iconView(p.iconRes, dp(22), COLOR_TEXT_SECONDARY))
                addView(spacer(dp(10)))
                addView(TextView(context).apply {
                    text = p.title
                    setTextColor(COLOR_TEXT_PRIMARY)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                    typeface = Typeface.create("sans-serif", Typeface.BOLD)
                })
                addView(spacer(dp(4)))
                addView(TextView(context).apply {
                    text = p.desc
                    setTextColor(COLOR_TEXT_SECONDARY)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    maxLines = 2
                })
                addView(spacer(dp(0), weight = 1f))
                addView(TextView(context).apply {
                    text = p.badge
                    setTextColor(COLOR_TEXT_PRIMARY)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    typeface = Typeface.create("sans-serif", Typeface.BOLD)
                    setPadding(dp(10), dp(4), dp(10), dp(4))
                    background = roundedDrawable(COLOR_ACCENT, dp(999).toFloat(), 0, 0)
                    layoutParams = wrapContentLinear()
                })
            }
            row.addView(card)
        }
        hsv.addView(row)
        return hsv
    }

    private fun buildSummaryBar(): View {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(16), dp(16), dp(16))
            background = roundedDrawable(COLOR_CARD_DARK, dp(16).toFloat(), COLOR_BORDER, dp(1))
            setOnClickListener { switchTab(Tab.TUNE) }

            val textCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(context).apply {
                    text = "Today's Status"
                    setTextColor(COLOR_TEXT_PRIMARY)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    typeface = Typeface.create("sans-serif", Typeface.BOLD)
                })
                summaryMetaText = TextView(context).apply {
                    text = "On-device only • Zero telemetry"
                    setTextColor(COLOR_TEXT_SECONDARY)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                    layoutParams = wrapContentLinear().apply { topMargin = dp(2) }
                }
                addView(summaryMetaText)
            }
            addView(textCol)
            addView(TextView(context).apply {
                text = "Tune"
                setTextColor(COLOR_TEXT_PRIMARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            })
            addView(hSpacer(dp(4)))
            addView(iconView(R.drawable.ic_chevron_right, dp(18), COLOR_TEXT_PRIMARY))
        }
    }

    // =========================================================================
    // TAB 2: NOTE (Two sub-tabs: To Do & Not To Do)
    // =========================================================================
    private fun buildNoteTab(): ScrollView {
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            setBackgroundColor(COLOR_OLED)
            visibility = View.GONE
            layoutParams = matchParentFrame()
        }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(28))
        }

        noteTopSpacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40))
        }
        col.addView(noteTopSpacer)

        col.addView(TextView(this).apply {
            text = "Notes"
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 23f)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        })
        col.addView(spacer(dp(4)))
        col.addView(TextView(this).apply {
            text = "Intentional to do and not to do rules for your day."
            setTextColor(COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
        })
        col.addView(spacer(dp(18)))

        // Segmented 2-tab pill switcher (To Do / Not To Do)
        val segContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = roundedDrawable(COLOR_CARD_SUBTLE, dp(14).toFloat(), COLOR_BORDER, dp(1))

            noteTabTodo = TextView(context).apply {
                text = "To Do"
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f)
                setOnClickListener {
                    activeNoteKind = NoteKind.TODO
                    showSetLockPanel = false
                    renderNotes()
                }
            }
            noteTabNotTodo = TextView(context).apply {
                text = "Not To Do"
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f)
                setOnClickListener {
                    activeNoteKind = NoteKind.NOT_TODO
                    showSetLockPanel = false
                    renderNotes()
                }
            }
            addView(noteTabTodo)
            addView(noteTabNotTodo)
        }
        col.addView(segContainer)
        col.addView(spacer(dp(14)))

        // Pure-black bordered add bar
        noteInputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(52)
            setPadding(dp(14), dp(6), dp(8), dp(6))
            background = roundedDrawable(COLOR_OLED, dp(14).toFloat(), COLOR_SQUIRCLE_BORDER, dp(1))

            noteInput = EditText(context).apply {
                hint = "Add a to do..."
                setHintTextColor(0xFF7B7D87.toInt())
                setTextColor(COLOR_TEXT_PRIMARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                gravity = Gravity.CENTER_VERTICAL
                includeFontPadding = false
                minHeight = dp(38)
                setPadding(0, dp(4), 0, dp(4))
                background = null
                maxLines = 2
                imeOptions = EditorInfo.IME_ACTION_DONE
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    gravity = Gravity.CENTER_VERTICAL
                }
                setOnEditorActionListener { _, actionId, _ ->
                    if (actionId == EditorInfo.IME_ACTION_DONE) {
                        submitNewNote()
                        true
                    } else false
                }
            }
            addView(noteInput)

            val addBtn = FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply { leftMargin = dp(8) }
                background = roundedDrawable(COLOR_ACCENT, dp(11).toFloat(), 0, 0)
                setOnClickListener { submitNewNote() }
                addView(iconView(R.drawable.ic_plus, dp(20), Color.WHITE).apply {
                    layoutParams = FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER)
                })
            }
            addView(addBtn)
        }
        col.addView(noteInputRow)
        col.addView(spacer(dp(12)))

        // Inline Unlock Card (shown when active tab is locked)
        noteLockCard = buildNoteUnlockCard().apply { visibility = View.GONE }
        col.addView(noteLockCard)

        // Inline Set Password Card (shown only when user taps "Set lock")
        noteSetLockCard = buildNoteSetLockCard().apply { visibility = View.GONE }
        col.addView(noteSetLockCard)

        // Count row + optional lock controls on right (balanced 12dp spacing above and below)
        noteCountRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(32)
            noteCountText = TextView(context).apply {
                text = "0 ITEMS"
                setTextColor(COLOR_TEXT_SECONDARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                letterSpacing = 0.06f
                includeFontPadding = false
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            addView(noteCountText)
            noteLockControlsRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            addView(noteLockControlsRow)
        }
        col.addView(noteCountRow)
        col.addView(spacer(dp(12)))

        noteListContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        col.addView(noteListContainer)

        scroll.addView(col)
        return scroll
    }

    private fun buildNoteUnlockCard(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(26), dp(20), dp(22))
            background = roundedDrawable(COLOR_CARD_SUBTLE, dp(16).toFloat(), COLOR_BORDER, dp(1))

            addView(FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
                background = roundedDrawable(COLOR_SECONDARY_COBALT, dp(999).toFloat(), 0, 0)
                addView(iconView(R.drawable.ic_lock, dp(22), Color.WHITE).apply {
                    layoutParams = FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)
                })
            })
            addView(spacer(dp(14)))
            noteUnlockTitle = TextView(context).apply {
                text = "Note Locked"
                setTextColor(COLOR_TEXT_PRIMARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                layoutParams = wrapContentLinear()
            }
            addView(noteUnlockTitle)
            addView(spacer(dp(4)))
            addView(TextView(context).apply {
                text = "Enter your password to view or edit."
                setTextColor(COLOR_TEXT_SECONDARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                layoutParams = wrapContentLinear()
            })
            addView(spacer(dp(18)))

            noteUnlockInput = makePasswordInput("Password")
            noteUnlockInput.setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    attemptUnlockNotTodo()
                    true
                } else false
            }
            addView(noteUnlockInput)

            noteUnlockError = TextView(context).apply {
                visibility = View.GONE
                text = "Incorrect password"
                setTextColor(0xFFFF7A90.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            }
            addView(noteUnlockError)
            addView(spacer(dp(16)))

            addView(TextView(context).apply {
                text = "Unlock"
                gravity = Gravity.CENTER
                setTextColor(COLOR_TEXT_PRIMARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                background = roundedDrawable(COLOR_ACCENT, dp(12).toFloat(), 0, 0)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(46)
                )
                setOnClickListener { attemptUnlockNotTodo() }
            })
        }
    }

    private fun buildNoteSetLockCard(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = roundedDrawable(COLOR_CARD_SUBTLE, dp(16).toFloat(), COLOR_BORDER, dp(1))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }

            noteSetLockTitle = TextView(context).apply {
                text = "Protect Note"
                setTextColor(COLOR_TEXT_PRIMARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
            }
            addView(noteSetLockTitle)
            addView(spacer(dp(4)))
            addView(TextView(context).apply {
                text = "Optional password stored locally as a salted SHA-256 hash."
                setTextColor(COLOR_TEXT_SECONDARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            })
            addView(spacer(dp(12)))

            noteNewPwInput = makePasswordInput("New password (min 4 chars)")
            addView(noteNewPwInput)
            addView(spacer(dp(8)))
            noteConfirmPwInput = makePasswordInput("Confirm password")
            addView(noteConfirmPwInput)

            noteSetLockError = TextView(context).apply {
                visibility = View.GONE
                setTextColor(0xFFFF7A90.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(6) }
            }
            addView(noteSetLockError)
            addView(spacer(dp(12)))

            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(TextView(context).apply {
                    text = "Cancel"
                    gravity = Gravity.CENTER
                    setTextColor(COLOR_TEXT_SECONDARY)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    background = roundedDrawable(COLOR_SQUIRCLE, dp(12).toFloat(), COLOR_SQUIRCLE_BORDER, dp(1))
                    layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f)
                    setOnClickListener {
                        showSetLockPanel = false
                        noteNewPwInput.setText("")
                        noteConfirmPwInput.setText("")
                        noteSetLockError.visibility = View.GONE
                        renderNotes()
                    }
                })
                addView(hSpacer(dp(10)))
                addView(TextView(context).apply {
                    text = "Save Lock"
                    gravity = Gravity.CENTER
                    setTextColor(COLOR_TEXT_PRIMARY)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                    typeface = Typeface.create("sans-serif", Typeface.BOLD)
                    background = roundedDrawable(COLOR_ACCENT, dp(12).toFloat(), 0, 0)
                    layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f)
                    setOnClickListener { saveNewNotePassword() }
                })
            })
        }
    }

    private fun makePasswordInput(hintText: String): EditText {
        return EditText(this).apply {
            hint = hintText
            setHintTextColor(0xFF7B7D87.toInt())
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            transformationMethod = PasswordTransformationMethod.getInstance()
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_DONE
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = roundedDrawable(COLOR_OLED, dp(12).toFloat(), COLOR_SQUIRCLE_BORDER, dp(1))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
    }

    private fun attemptUnlockNotTodo() {
        val kind = activeNoteKind
        val candidate = noteUnlockInput.text.toString()
        if (noteLockStore.verify(kind, candidate)) {
            unlockedKinds.add(kind)
            noteUnlockInput.setText("")
            noteUnlockError.visibility = View.GONE
            renderNotes()
        } else {
            noteUnlockError.visibility = View.VISIBLE
        }
    }

    private fun saveNewNotePassword() {
        val kind = activeNoteKind
        val label = if (kind == NoteKind.TODO) "To Do" else "Not To Do"
        val p1 = noteNewPwInput.text.toString()
        val p2 = noteConfirmPwInput.text.toString()
        if (p1.length < 4) {
            noteSetLockError.text = "Password must be at least 4 characters"
            noteSetLockError.visibility = View.VISIBLE
            return
        }
        if (p1 != p2) {
            noteSetLockError.text = "Passwords do not match"
            noteSetLockError.visibility = View.VISIBLE
            return
        }
        noteLockStore.setPassword(kind, p1)
        unlockedKinds.add(kind)
        showSetLockPanel = false
        noteNewPwInput.setText("")
        noteConfirmPwInput.setText("")
        noteSetLockError.visibility = View.GONE
        Toast.makeText(this, "$label lock enabled", Toast.LENGTH_SHORT).show()
        renderNotes()
    }

    private fun makeSmallLockPill(label: String, withIcon: Boolean, onClick: () -> Unit): View {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = roundedDrawable(COLOR_SQUIRCLE, dp(999).toFloat(), COLOR_SQUIRCLE_BORDER, dp(1))
            setOnClickListener { onClick() }
            if (withIcon) {
                addView(iconView(R.drawable.ic_lock, dp(12), COLOR_TEXT_PRIMARY))
                addView(hSpacer(dp(5)))
            }
            addView(TextView(context).apply {
                text = label
                setTextColor(COLOR_TEXT_PRIMARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            })
        }
    }

    private fun submitNewNote() {
        val text = noteInput.text.toString().trim()
        if (text.isEmpty()) {
            Toast.makeText(this, "Enter note text first", Toast.LENGTH_SHORT).show()
            return
        }
        noteStore.add(text, activeNoteKind)
        noteInput.setText("")
        renderNotes()
    }

    private fun renderNotes() {
        val kind = activeNoteKind
        val isTodo = kind == NoteKind.TODO
        val kindTitle = if (isTodo) "To Do" else "Not To Do"
        if (isTodo) {
            noteTabTodo.setTextColor(COLOR_ON_SECONDARY)
            noteTabTodo.background = roundedDrawable(COLOR_SECONDARY_PILL, dp(10).toFloat(), 0, 0)
            noteTabNotTodo.setTextColor(COLOR_TEXT_SECONDARY)
            noteTabNotTodo.background = null
            noteInput.hint = "Add a to do..."
        } else {
            noteTabNotTodo.setTextColor(COLOR_ON_SECONDARY)
            noteTabNotTodo.background = roundedDrawable(COLOR_SECONDARY_PILL, dp(10).toFloat(), 0, 0)
            noteTabTodo.setTextColor(COLOR_TEXT_SECONDARY)
            noteTabTodo.background = null
            noteInput.hint = "Add a not to do..."
        }

        val lockEnabled = noteLockStore.isLockEnabled(kind)
        val isLockedView = lockEnabled && !unlockedKinds.contains(kind)
        noteUnlockTitle.text = "$kindTitle Locked"
        noteSetLockTitle.text = "Protect $kindTitle"

        noteLockCard.visibility = if (isLockedView) View.VISIBLE else View.GONE
        noteSetLockCard.visibility = if (!isLockedView && showSetLockPanel) View.VISIBLE else View.GONE
        noteInputRow.visibility = if (isLockedView) View.GONE else View.VISIBLE
        noteCountRow.visibility = if (isLockedView) View.GONE else View.VISIBLE
        noteListContainer.visibility = if (isLockedView) View.GONE else View.VISIBLE

        noteLockControlsRow.removeAllViews()
        if (!isLockedView) {
            if (lockEnabled) {
                noteLockControlsRow.addView(makeSmallLockPill("Lock", true) {
                    unlockedKinds.remove(kind)
                    renderNotes()
                })
                noteLockControlsRow.addView(hSpacer(dp(6)))
                noteLockControlsRow.addView(makeSmallLockPill("Remove", false) {
                    noteLockStore.clearPassword(kind)
                    unlockedKinds.remove(kind)
                    Toast.makeText(this, "$kindTitle lock removed", Toast.LENGTH_SHORT).show()
                    renderNotes()
                })
            } else {
                noteLockControlsRow.addView(makeSmallLockPill("Set lock", true) {
                    showSetLockPanel = !showSetLockPanel
                    renderNotes()
                })
            }
        }

        if (isLockedView) return

        val items = noteStore.getItems(kind)
        val kindTag = if (isTodo) "TO DO" else "NOT TO DO"
        noteCountText.text = "${items.size} $kindTag ${if (items.size == 1) "ITEM" else "ITEMS"}"

        noteListContainer.removeAllViews()
        if (items.isEmpty()) {
            noteListContainer.addView(TextView(this).apply {
                text = if (isTodo) "No to dos yet. Add one focus task above."
                else "No not to dos yet. Add one distraction rule above."
                setTextColor(COLOR_TEXT_SECONDARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(28), dp(16), dp(28))
                background = roundedDrawable(COLOR_OLED, dp(14).toFloat(), COLOR_BORDER, dp(1))
            })
            return
        }

        items.forEachIndexed { idx, item ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(14), dp(10), dp(14))
                background = roundedDrawable(COLOR_CARD_SUBTLE, dp(14).toFloat(), COLOR_BORDER, dp(1))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (idx > 0) topMargin = dp(8)
                }

                // Toggle circle
                val checkCircle = FrameLayout(context).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)).apply { rightMargin = dp(12) }
                    background = if (item.checked) {
                        roundedDrawable(COLOR_ACCENT, dp(999).toFloat(), 0, 0)
                    } else {
                        roundedDrawable(Color.TRANSPARENT, dp(999).toFloat(), COLOR_SQUIRCLE_BORDER, dp(1))
                    }
                    if (item.checked) {
                        addView(iconView(
                            if (isTodo) R.drawable.ic_check else R.drawable.ic_close,
                            dp(14),
                            Color.WHITE
                        ).apply {
                            layoutParams = FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER)
                        })
                    }
                    setOnClickListener {
                        noteStore.toggle(item.id)
                        renderNotes()
                    }
                }
                addView(checkCircle)

                val textView = TextView(context).apply {
                    text = item.text
                    setTextColor(if (item.checked) COLOR_TEXT_SECONDARY else COLOR_TEXT_PRIMARY)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                    if (item.checked) {
                        paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                    }
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    setOnClickListener {
                        noteStore.toggle(item.id)
                        renderNotes()
                    }
                }
                addView(textView)

                val delBtn = FrameLayout(context).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
                    setOnClickListener {
                        noteStore.delete(item.id)
                        renderNotes()
                    }
                    addView(iconView(R.drawable.ic_close, dp(16), 0xFF7B7D87.toInt()).apply {
                        layoutParams = FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER)
                    })
                }
                addView(delBtn)
            }
            noteListContainer.addView(row)
        }
    }

    // =========================================================================
    // TAB 3: TUNE (70:20:10 neutral cards, cobalt icons, lavender active chips)
    // =========================================================================
    private fun buildTuneTab(): ScrollView {
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            setBackgroundColor(COLOR_OLED)
            visibility = View.GONE
            layoutParams = matchParentFrame()
        }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(28))
        }

        tuneTopSpacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40))
        }
        col.addView(tuneTopSpacer)

        col.addView(TextView(this).apply {
            text = "Aura Tuning"
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 23f)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        })
        col.addView(spacer(dp(4)))
        col.addView(TextView(this).apply {
            text = "Adjust daily limit, edge plume depth, and frame pacing."
            setTextColor(COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
        })
        col.addView(spacer(dp(20)))

        val targetCard = borderedCard().apply {
            addView(cardIconTitleRow(R.drawable.ic_clock, "Daily Target") {
                targetValueLabel = TextView(context).apply {
                    text = "1h 00m"
                    setTextColor(COLOR_SECONDARY_PILL)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    typeface = Typeface.create("sans-serif", Typeface.BOLD)
                }
                addView(targetValueLabel)
            })
            addView(spacer(dp(14)))

            val chipRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                listOf(30 to "30m", 60 to "1h", 90 to "1.5h", 120 to "2h").forEachIndexed { idx, (mins, label) ->
                    val chip = makeOptionChip(label) {
                        prefs.targetMinutes = mins
                        targetSeekBar.progress = ((mins - 15) / 5).coerceIn(0, 45)
                        targetValueLabel.text = Formatters.formatDuration(mins * 60_000L)
                        updateTargetChipStyles(mins)
                        renderUsageState()
                        updateActionState()
                    }
                    val lp = LinearLayout.LayoutParams(0, dp(38), 1f)
                    if (idx > 0) lp.leftMargin = dp(8)
                    chip.layoutParams = lp
                    targetChips[mins] = chip
                    addView(chip)
                }
            }
            addView(chipRow)
            targetSeekBar = makeSlider(45) { value, fromUser ->
                val mins = 15 + value * 5
                targetValueLabel.text = Formatters.formatDuration(mins * 60_000L)
                if (fromUser) {
                    prefs.targetMinutes = mins
                    updateTargetChipStyles(mins)
                    renderUsageState()
                }
            }
            addView(targetSeekBar)
        }
        col.addView(targetCard)
        col.addView(spacer(dp(14)))

        val shaderCard = borderedCard().apply {
            addView(cardIconTitleRow(R.drawable.ic_layers, "Neural Expression"))
            addView(spacer(dp(14)))
            addView(valueLabelRow("Glow intensity") { intensityValueLabel = it })
            intensitySeekBar = makeSlider(80) { value, fromUser ->
                val pct = 20 + value
                intensityValueLabel.text = "$pct%"
                if (fromUser) {
                    prefs.intensity = pct / 100f
                    renderUsageState()
                }
            }
            addView(intensitySeekBar)
            addView(spacer(dp(16)))
            addView(valueLabelRow("Edge & plume scale") { thicknessValueLabel = it })
            thicknessSeekBar = makeSlider(90) { value, fromUser ->
                val pct = 60 + value
                thicknessValueLabel.text = "$pct%"
                if (fromUser) prefs.thicknessScale = pct / 100f
            }
            addView(thicknessSeekBar)
        }
        col.addView(shaderCard)
        col.addView(spacer(dp(14)))

        val motionCard = borderedCard().apply {
            addView(cardIconTitleRow(R.drawable.ic_bolt, "Motion & Battery"))
            addView(spacer(dp(6)))
            addView(TextView(context).apply {
                text = "Auto-pauses to 0% CPU when screen turns off."
                setTextColor(COLOR_TEXT_SECONDARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            })
            addView(spacer(dp(14)))

            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                MotionMode.entries.forEachIndexed { idx, mode ->
                    val chip = makeOptionChip("${mode.label}\n${mode.fpsLabel}") {
                        prefs.motionMode = mode
                        updateMotionChipStyles(mode)
                        renderUsageState()
                        updateActionState()
                    }.apply {
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                        setPadding(0, dp(8), 0, dp(8))
                    }
                    val lp = LinearLayout.LayoutParams(0, dp(52), 1f)
                    if (idx > 0) lp.leftMargin = dp(8)
                    chip.layoutParams = lp
                    motionChips[mode] = chip
                    addView(chip)
                }
            }
            addView(row)
        }
        col.addView(motionCard)
        col.addView(spacer(dp(14)))

        val bootCard = borderedCard().apply {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    addView(TextView(context).apply {
                        text = "Start on reboot"
                        setTextColor(COLOR_TEXT_PRIMARY)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                        typeface = Typeface.create("sans-serif", Typeface.BOLD)
                    })
                    addView(TextView(context).apply {
                        text = "Automatically restore aura after restart"
                        setTextColor(COLOR_TEXT_SECONDARY)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                    })
                })
                bootSwitch = Switch(context).apply {
                    isChecked = prefs.startOnBoot
                    thumbTintList = ColorStateList.valueOf(Color.WHITE)
                    trackTintList = ColorStateList(
                        arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                        intArrayOf(COLOR_ACCENT, 0xFF2D2D33.toInt())
                    )
                    setOnCheckedChangeListener { _, isChecked -> prefs.startOnBoot = isChecked }
                }
                addView(bootSwitch)
            }
            addView(row)
        }
        col.addView(bootCard)

        scroll.addView(col)
        return scroll
    }

    // =========================================================================
    // TAB 4: SYSTEM (24/7 Daemon Status + uniform cobalt 70:20:10 grid)
    // =========================================================================
    private fun buildSystemTab(): ScrollView {
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            setBackgroundColor(COLOR_OLED)
            visibility = View.GONE
            layoutParams = matchParentFrame()
        }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(28))
        }

        systemTopSpacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40))
        }
        col.addView(systemTopSpacer)

        col.addView(TextView(this).apply {
            text = "System"
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 23f)
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        })
        col.addView(spacer(dp(4)))
        col.addView(TextView(this).apply {
            text = "24/7 self-healing daemon & required overlay permissions."
            setTextColor(COLOR_TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
        })
        col.addView(spacer(dp(18)))

        // 24/7 Background Daemon card
        val daemonCard = borderedCard().apply {
            addView(cardIconTitleRow(R.drawable.ic_system, "24/7 Daemon Guard"))
            addView(spacer(dp(12)))
            addView(valueLabelRow("Overlay service") { daemonServiceStateText = it })
            addView(spacer(dp(8)))
            addView(valueLabelRow("JobScheduler watchdog") { daemonWatchdogStateText = it })
            addView(spacer(dp(8)))
            addView(TextView(context).apply {
                text = "Auto-recovers after swipe-away, OS kill, app update, or reboot."
                setTextColor(COLOR_TEXT_SECONDARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            })
        }
        col.addView(daemonCard)
        col.addView(spacer(dp(16)))

        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            tileOverlay = makePermTile(R.drawable.ic_layers, "Overlay\nAccess", "Required") {
                safeStartActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                )
            }
            tileNotif = makePermTile(R.drawable.ic_bell, "Silent\nStatus", "Recommended") {
                if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
                }
            }
            addView(tileOverlay.root, LinearLayout.LayoutParams(0, dp(144), 1f))
            addView(hSpacer(dp(10)))
            addView(tileNotif.root, LinearLayout.LayoutParams(0, dp(144), 1f))
        }
        col.addView(row1)
        col.addView(spacer(dp(10)))

        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            tileUsage = makePermTile(R.drawable.ic_chart, "Usage\nSync", "Exact timer") {
                safeStartActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }
            tileBattery = makePermTile(R.drawable.ic_battery, "Unrestricted\nBattery", "24/7 uptime") {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                }
                safeStartActivity(intent) {
                    safeStartActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }
            }
            addView(tileUsage.root, LinearLayout.LayoutParams(0, dp(144), 1f))
            addView(hSpacer(dp(10)))
            addView(tileBattery.root, LinearLayout.LayoutParams(0, dp(144), 1f))
        }
        col.addView(row2)
        col.addView(spacer(dp(16)))

        val tipCard = borderedCard().apply {
            addView(TextView(context).apply {
                text = "Quick Settings Tile"
                setTextColor(COLOR_TEXT_PRIMARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
            })
            addView(spacer(dp(6)))
            addView(TextView(context).apply {
                text = "Pull down Quick Settings, tap Edit, and add \"Neura Aura\" to toggle the overlay anytime. Android 12+ hides overlays on top of System Settings automatically."
                setTextColor(COLOR_TEXT_SECONDARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setLineSpacing(dp(2).toFloat(), 1f)
            })
        }
        col.addView(tipCard)

        scroll.addView(col)
        return scroll
    }

    // =========================================================================
    // BOTTOM NAVIGATION BAR (4 tabs, #EAE4FA pill indicator)
    // =========================================================================
    private fun buildBottomNav(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(COLOR_OLED)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setPadding(dp(8), dp(8), dp(8), dp(12))
        }

        val items = listOf(
            Triple(Tab.HOME, R.drawable.ic_home, "Home"),
            Triple(Tab.NOTE, R.drawable.ic_note, "Note"),
            Triple(Tab.TUNE, R.drawable.ic_tune, "Tune"),
            Triple(Tab.SYSTEM, R.drawable.ic_system, "System")
        )

        items.forEach { (tab, iconRes, title) ->
            lateinit var pill: FrameLayout
            lateinit var icon: ImageView
            lateinit var label: TextView

            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { switchTab(tab) }

                pill = FrameLayout(context).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(56), dp(30))
                    icon = iconView(iconRes, dp(20), COLOR_TEXT_PRIMARY).apply {
                        layoutParams = FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER)
                    }
                    addView(icon)
                }
                addView(pill)

                label = TextView(context).apply {
                    text = title
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                    layoutParams = wrapContentLinear().apply { topMargin = dp(4) }
                }
                addView(label)
            }
            navItems[tab] = NavItemViews(pill, icon, label)
            bar.addView(item)
        }
        return bar
    }

    private fun switchTab(tab: Tab) {
        activeTab = tab
        homeScroll.visibility = if (tab == Tab.HOME) View.VISIBLE else View.GONE
        noteScroll.visibility = if (tab == Tab.NOTE) View.VISIBLE else View.GONE
        tuneScroll.visibility = if (tab == Tab.TUNE) View.VISIBLE else View.GONE
        systemScroll.visibility = if (tab == Tab.SYSTEM) View.VISIBLE else View.GONE
        heroAuraView.setPaused(tab != Tab.HOME)

        navItems.forEach { (t, views) ->
            if (t == tab) {
                views.pill.background = roundedDrawable(COLOR_SECONDARY_PILL, dp(15).toFloat(), 0, 0)
                views.icon.setColorFilter(COLOR_ON_SECONDARY)
                views.label.setTextColor(COLOR_TEXT_PRIMARY)
                views.label.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            } else {
                views.pill.background = null
                views.icon.setColorFilter(COLOR_TEXT_PRIMARY)
                views.label.setTextColor(COLOR_TEXT_SECONDARY)
                views.label.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            }
        }
        if (tab == Tab.SYSTEM) {
            refreshPermissions()
            updateDaemonCard()
        }
    }

    private fun togglePreviewBar() {
        showPreviewBar = !showPreviewBar
        previewPanel.visibility = if (showPreviewBar) View.VISIBLE else View.GONE
        quickPreviewDot.visibility = if (showPreviewBar) View.VISIBLE else View.GONE
        if (!showPreviewBar) {
            previewOverrideProgress = null
            AuraOverlayService.setPreviewProgress(null)
            renderUsageState()
        } else if (activeTab != Tab.HOME) {
            switchTab(Tab.HOME)
        }
    }

    private fun handlePrimaryToggle() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Grant Overlay Access first", Toast.LENGTH_SHORT).show()
            switchTab(Tab.SYSTEM)
            return
        }
        if (AuraOverlayService.isRunning || prefs.enabled) {
            AuraOverlayService.stop(this)
            prefs.enabled = false
        } else {
            AuraOverlayService.start(this)
            prefs.enabled = true
        }
        updateActionState()
        updateDaemonCard()
        handler.postDelayed({
            updateActionState()
            updateDaemonCard()
        }, 400L)
    }

    private fun syncControlsFromPrefs() {
        val mins = prefs.targetMinutes
        targetSeekBar.progress = ((mins - 15) / 5).coerceIn(0, 45)
        targetValueLabel.text = Formatters.formatDuration(mins * 60_000L)
        topTargetPillText.text = "${Formatters.formatDuration(mins * 60_000L)} target"
        updateTargetChipStyles(mins)

        val intPct = (prefs.intensity * 100f).roundToInt().coerceIn(20, 100)
        intensitySeekBar.progress = intPct - 20
        intensityValueLabel.text = "$intPct%"

        val thickPct = (prefs.thicknessScale * 100f).roundToInt().coerceIn(60, 150)
        thicknessSeekBar.progress = thickPct - 60
        thicknessValueLabel.text = "$thickPct%"

        updateMotionChipStyles(prefs.motionMode)
        bootSwitch.isChecked = prefs.startOnBoot
    }

    private fun renderUsageState() {
        val targetMs = prefs.targetMinutes * 60_000L
        val realUsedMs = tracker.getCurrentUsageMs()
        val realProgress = if (targetMs > 0L) realUsedMs.toFloat() / targetMs.toFloat() else 0f

        val override = previewOverrideProgress
        val activeProgress = override ?: realProgress
        val displayUsedMs = if (override != null) (override * targetMs).toLong() else realUsedMs

        val visual = AuraPalette.evaluate(activeProgress)
        heroAuraView.setState(activeProgress, prefs.intensity, prefs.motionMode)

        val dotColor = Color.rgb(
            (visual.primaryRgb[0] * 255f).roundToInt().coerceIn(0, 255),
            (visual.primaryRgb[1] * 255f).roundToInt().coerceIn(0, 255),
            (visual.primaryRgb[2] * 255f).roundToInt().coerceIn(0, 255)
        )
        stateDotView.background = roundedDrawable(dotColor, dp(999).toFloat(), 0x77FFFFFF, dp(1))

        val secs = ((displayUsedMs.coerceAtLeast(0L) / 1_000L) % 60L).toString().padStart(2, '0')
        heroDurationText.text = Formatters.formatDuration(displayUsedMs)
        heroTargetText.text = if (override != null) {
            "of ${Formatters.formatDuration(targetMs)}"
        } else {
            "${secs}s • of ${Formatters.formatDuration(targetMs)}"
        }
        topTargetPillText.text = "${Formatters.formatDuration(targetMs)} target"
        heroSubtitleText.text = "≈ ${Formatters.formatRemaining(displayUsedMs, targetMs)} • ${visual.label}"

        val pctInt = (activeProgress * 100f).roundToInt()
        summaryMetaText.text = "$pctInt% of daily limit • ${prefs.motionMode.label} (${prefs.motionMode.fpsLabel})"

        if (override != null) {
            previewSliderLabel.text = "Preview • $pctInt%"
            resetLiveBtn.visibility = View.VISIBLE
        } else {
            previewSeekBar.progress = pctInt.coerceIn(0, 130)
            previewSliderLabel.text = "Live • $pctInt%"
            resetLiveBtn.visibility = View.GONE
        }
    }

    private fun refreshPermissions() {
        val hasOverlay = Settings.canDrawOverlays(this)
        val hasNotif = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        val hasUsage = ScreenTimeTracker.hasUsageStatsPermission(this)
        val pm = getSystemService(PowerManager::class.java)
        val hasBattery = pm?.isIgnoringBatteryOptimizations(packageName) == true

        stylePermTile(tileOverlay, hasOverlay, "Granted")
        stylePermTile(tileNotif, hasNotif, "Allowed")
        stylePermTile(tileUsage, hasUsage, "Synced")
        stylePermTile(tileBattery, hasBattery, "Unrestricted")
    }

    private fun stylePermTile(tile: PermTileViews, granted: Boolean, okLabel: String) {
        if (granted) {
            tile.statusDot.background = roundedDrawable(COLOR_ACCENT, dp(999).toFloat(), 0, 0)
            tile.status.text = okLabel
            tile.status.setTextColor(COLOR_SECONDARY_PILL)
        } else {
            tile.statusDot.background = roundedDrawable(COLOR_SQUIRCLE_BORDER, dp(999).toFloat(), 0, 0)
            tile.status.text = "Tap to grant"
            tile.status.setTextColor(COLOR_TEXT_SECONDARY)
        }
    }

    private fun updateDaemonCard() {
        val running = AuraOverlayService.isRunning
        val watchdogArmed = AuraWatchdogJobService.isScheduled(this)
        daemonServiceStateText.text = if (running) "Running 24/7" else "Inactive"
        daemonServiceStateText.setTextColor(if (running) COLOR_SECONDARY_PILL else COLOR_TEXT_SECONDARY)
        daemonWatchdogStateText.text = if (watchdogArmed) "Armed • 15m check" else "Standby"
        daemonWatchdogStateText.setTextColor(if (watchdogArmed) COLOR_SECONDARY_PILL else COLOR_TEXT_SECONDARY)
    }

    private fun updateActionState() {
        val active = AuraOverlayService.isRunning || prefs.enabled
        val hasOverlay = Settings.canDrawOverlays(this)

        // Keep all squircles 70%-neutral charcoal; indicate running state with crisp 10% accent dot.
        if (active) {
            quickStartIcon.setImageResource(R.drawable.ic_pause)
            quickStartLabel.text = "Stop"
            quickStartDot.visibility = View.VISIBLE
        } else {
            quickStartIcon.setImageResource(R.drawable.ic_play)
            quickStartLabel.text = "Start"
            quickStartDot.visibility = View.GONE
        }

        if (!hasOverlay) {
            bannerTitle.text = "Finish setup for 24/7 aura"
            bannerSubtitle.text = "Grant Overlay Access to render the edge shader over all apps."
            bannerMetaLabel.text = "Required step"
            bannerPill.text = "Setup"
        } else if (active) {
            bannerTitle.text = "24/7 Ambient Aura Active"
            bannerSubtitle.text = "Watchdog armed • auto-pauses to 0% CPU when screen off."
            bannerMetaLabel.text = "Shader pacing"
            bannerPill.text = prefs.motionMode.fpsLabel
        } else {
            bannerTitle.text = "Ready for ambient tracking"
            bannerSubtitle.text = "Tap Start above to activate the edge aura 24/7."
            bannerMetaLabel.text = "Shader mode"
            bannerPill.text = prefs.motionMode.label
        }
    }

    private fun updateTargetChipStyles(selectedMins: Int) {
        targetChips.forEach { (mins, chip) -> styleChip(chip, mins == selectedMins) }
    }

    private fun updateMotionChipStyles(selected: MotionMode) {
        motionChips.forEach { (mode, chip) -> styleChip(chip, mode == selected) }
    }

    private fun styleChip(chip: TextView, selected: Boolean) {
        if (selected) {
            chip.setTextColor(COLOR_ON_SECONDARY)
            chip.background = roundedDrawable(COLOR_SECONDARY_PILL, dp(12).toFloat(), 0, 0)
        } else {
            chip.setTextColor(COLOR_TEXT_SECONDARY)
            chip.background = roundedDrawable(COLOR_CARD_SUBTLE, dp(12).toFloat(), COLOR_BORDER, dp(1))
        }
    }

    // =========================================================================
    // SHARED UI HELPERS
    // =========================================================================
    private fun borderedCard(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = roundedDrawable(COLOR_OLED, dp(16).toFloat(), COLOR_BORDER, dp(1))
        }
    }

    private fun makePermTile(
        iconRes: Int,
        title: String,
        defaultSub: String,
        onClick: () -> Unit
    ): PermTileViews {
        lateinit var dot: View
        lateinit var statusText: TextView

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(14))
            background = roundedDrawable(COLOR_OLED, dp(16).toFloat(), COLOR_BORDER, dp(1))
            setOnClickListener { onClick() }

            // Uniform 20%-secondary cobalt icon well (strict 70:20:10 discipline)
            addView(FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
                background = roundedDrawable(COLOR_SECONDARY_COBALT, dp(999).toFloat(), 0, 0)
                addView(iconView(iconRes, dp(20), Color.WHITE).apply {
                    layoutParams = FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER)
                })
            })
            addView(spacer(dp(0), weight = 1f))
            addView(TextView(context).apply {
                text = title
                setTextColor(COLOR_TEXT_PRIMARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
            })
            addView(spacer(dp(4)))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                dot = View(context).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(7), dp(7)).apply { rightMargin = dp(6) }
                }
                addView(dot)
                statusText = TextView(context).apply {
                    text = defaultSub
                    setTextColor(COLOR_TEXT_SECONDARY)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                }
                addView(statusText)
            })
        }
        return PermTileViews(root, dot, statusText)
    }

    private fun cardIconTitleRow(
        iconRes: Int,
        title: String,
        trailing: (LinearLayout.() -> Unit)? = null
    ): View {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { rightMargin = dp(12) }
                background = roundedDrawable(COLOR_SECONDARY_COBALT, dp(999).toFloat(), 0, 0)
                addView(iconView(iconRes, dp(18), Color.WHITE).apply {
                    layoutParams = FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER)
                })
            })
            addView(TextView(context).apply {
                text = title
                setTextColor(COLOR_TEXT_PRIMARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            trailing?.invoke(this)
        }
    }

    private fun valueLabelRow(title: String, capture: (TextView) -> Unit): View {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(context).apply {
                text = title
                setTextColor(COLOR_TEXT_PRIMARY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            val v = TextView(context).apply {
                setTextColor(COLOR_SECONDARY_PILL)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
            }
            capture(v)
            addView(v)
        }
    }

    private fun makeOptionChip(label: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setOnClickListener { onClick() }
        }
    }

    private fun makeSlider(max: Int, onChange: (Int, Boolean) -> Unit): SeekBar {
        return SeekBar(this).apply {
            this.max = max
            progressTintList = ColorStateList.valueOf(COLOR_ACCENT)
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = ColorStateList.valueOf(0x33FFFFFF)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    onChange(progress, fromUser)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }
    }

    private fun topIconButton(iconRes: Int, onClick: () -> Unit): FrameLayout {
        return FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            setOnClickListener { onClick() }
            addView(iconView(iconRes, dp(22), COLOR_TEXT_PRIMARY).apply {
                layoutParams = FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)
            })
        }
    }

    private fun iconView(resId: Int, sizePx: Int, tint: Int): ImageView {
        return ImageView(this).apply {
            setImageResource(resId)
            setColorFilter(tint)
            layoutParams = ViewGroup.LayoutParams(sizePx, sizePx)
        }
    }

    private fun matchParentFrame() = FrameLayout.LayoutParams(
        FrameLayout.LayoutParams.MATCH_PARENT,
        FrameLayout.LayoutParams.MATCH_PARENT
    )

    private fun wrapContentLinear() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    )

    private fun spacer(heightPx: Int, weight: Float = 0f): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, heightPx, weight)
    }

    private fun hSpacer(widthPx: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(widthPx, 1)
    }

    private fun roundedDrawable(
        fillColor: Int,
        radiusPx: Float,
        strokeColor: Int,
        strokeWidthPx: Int
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusPx
        setColor(fillColor)
        if (strokeWidthPx > 0) setStroke(strokeWidthPx, strokeColor)
    }

    private fun safeStartActivity(intent: Intent, fallback: (() -> Unit)? = null) {
        try {
            startActivity(intent)
        } catch (_: Throwable) {
            if (fallback != null) fallback()
            else Toast.makeText(this, "Cannot open settings on this device", Toast.LENGTH_SHORT).show()
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    companion object {
        const val EXTRA_TAB = "tab"
        private const val REQ_NOTIF = 100

        // 70% Dominant — Pure OLED Black & Neutral Charcoal Surfaces
        private const val COLOR_OLED = 0xFF000000.toInt()
        private const val COLOR_CARD_SUBTLE = 0xFF141417.toInt()
        private const val COLOR_CARD_DARK = 0xFF1D1D21.toInt()
        private const val COLOR_SQUIRCLE = 0xFF26262B.toInt()
        private const val COLOR_SQUIRCLE_BORDER = 0xFF42424A.toInt()
        private const val COLOR_BORDER = 0xFF2A2A30.toInt()
        private const val COLOR_TEXT_PRIMARY = 0xFFFFFFFF.toInt()
        private const val COLOR_TEXT_SECONDARY = 0xFF9E9FA8.toInt()

        // 20% Secondary — Unified Soft Lavender-White Pills & Cobalt Icon Wells
        private const val COLOR_SECONDARY_PILL = 0xFFEAE4FA.toInt()
        private const val COLOR_ON_SECONDARY = 0xFF0A0A0C.toInt()
        private const val COLOR_SECONDARY_COBALT = 0xFF1D4ED8.toInt()

        // 10% Focal Accent — Single Electric Violet (sliders, micro-pills, active dot, + button)
        private const val COLOR_ACCENT = 0xFF8B6BFF.toInt()

        // Banner surface (explicitly excluded from 70:20:10 rule)
        private const val COLOR_BANNER_PLUM = 0xFF1F1533.toInt()
    }
}

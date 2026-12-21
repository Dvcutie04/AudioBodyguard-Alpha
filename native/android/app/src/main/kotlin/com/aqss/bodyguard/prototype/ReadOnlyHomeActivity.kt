package com.aqss.bodyguard.prototype

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Bundle
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.aqss.nativefeedback.CapabilityFacts
import com.aqss.nativefeedback.SessionEvidenceView
import com.aqss.nativefeedback.SessionState
import com.aqss.nativefeedback.TutorialContent
import com.aqss.nativefeedback.SoundCheckRecaps
import com.aqss.nativefeedback.PrivateSupportReportSnapshot
import com.aqss.nativefeedback.InterfaceContent
import com.aqss.nativefeedback.InterfaceSetting
import com.aqss.nativefeedback.SettingSwitchState
import java.util.ArrayDeque

/** Presentation only: navigation and appearance cannot authorize an audio action. */
class ReadOnlyHomeActivity : Activity() {
    companion object { private const val PICTURE_REQUEST = 4101; private const val PHOTO_REQUEST = 4102 }
    private var pendingPictureTarget: String? = null
    private var selectedSetupSystem: String? = null
    private var page = "home"
    private var optionsExpanded = false
    private var advancedExpanded = false
    private val settingSwitches = SettingSwitchState()
    private val settingHandler = Handler(Looper.getMainLooper())
    private val settingControls = mutableMapOf<String, Pair<SettingSwitchControl, TextView>>()
    private var refreshingSettings = false
    private val settingsConnectionVerified get() = coverage.state == SessionState.ACTIVE && capability.label == "AVAILABLE_FOR_REVIEW"
    private val settingReset = Runnable {
        settingSwitches.expire(settingClock()); refreshSettingControls(); scheduleSettingReset()
    }
    private var checklistExpanded = false
    private var deviceDetails = false
    private val detailSections = mutableSetOf<String>()
    private val pageHistory = ArrayDeque<Bundle>()
    private var showingExample = false
    private var chartValuesVisible = false
    private var beginnerTourFinished = false
    private lateinit var skin: InterfaceTheme
    private lateinit var root: LinearLayout
    private lateinit var column: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var nav: LinearLayout
    private lateinit var tutorial: TutorialGuide
    private lateinit var help: Button
    private lateinit var pageBack: Button
    private lateinit var brand: TextView
    private val targets = mutableMapOf<String, View>()
    private var backCallback: OnBackInvokedCallback? = null
    private var dismissStartup: (() -> Unit)? = null
    private var hintView: TextView? = null
    private var hintText = ""
    private var deviceCallback: AudioDeviceCallback? = null
    private var observationEpoch = 0
    private var observing = false
    private val coverage = SessionEvidenceView.coverage(null, "prototype", "prototype", 0.0)
    private val capability = SessionEvidenceView.capability(CapabilityFacts(null, null, null, null, null, null, 0.0, 0.0, "prototype"), "prototype", 0.0)
    private var appearance: String
        get() = getSharedPreferences("aqss-presentation", MODE_PRIVATE).getString("appearance", "daylight") ?: "daylight"
        set(value) { getSharedPreferences("aqss-presentation", MODE_PRIVATE).edit().putString("appearance", value).apply() }

    private fun logLaunchKind(saved: Bundle?) {
        val launchKind = if (saved == null) "fresh" else "restored"
        Log.i("AQSSStartupDiag", "event=launch_kind launch_kind=$launchKind api=${Build.VERSION.SDK_INT}")
        if (Build.VERSION.SDK_INT < 31) {
            Log.i(
                "AQSSStartupDiag",
                "event=platform_splash_listener_not_applicable launch_kind=$launchKind api=${Build.VERSION.SDK_INT}"
            )
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = savedInstanceState?.getString("page")?.takeIf { id -> InterfaceContent.pages.any { it.id == id } } ?: "home"
        optionsExpanded = savedInstanceState?.getBoolean("optionsExpanded") ?: false
        advancedExpanded = savedInstanceState?.getBoolean("advancedExpanded") ?: false
        checklistExpanded = savedInstanceState?.getBoolean("checklistExpanded") ?: false
        deviceDetails = savedInstanceState?.getBoolean("deviceDetails") ?: false
        showingExample = savedInstanceState?.getBoolean("showingExample") ?: false
        chartValuesVisible = savedInstanceState?.getBoolean("chartValuesVisible") ?: false
        detailSections.addAll(savedInstanceState?.getStringArrayList("detailSections") ?: emptyList())
        @Suppress("DEPRECATION")
        savedInstanceState?.getParcelableArrayList<Bundle>("pageHistory")?.takeLast(32)?.forEach { pageHistory.addLast(it) }
        beginnerTourFinished = savedInstanceState?.getBoolean("beginnerTourFinished") ?: false
        pendingPictureTarget = savedInstanceState?.getString("pendingPictureTarget")?.takeIf { it in listOf("connectionPlan", "connectionCheck") }
        selectedSetupSystem = savedInstanceState?.getString("selectedSetupSystem")
        require(coverage.state == SessionState.UNKNOWN_PHYSICAL_STATE && coverage.reason == "NO_OBSERVATION")
        build(savedInstanceState)
    }

    private fun build(saved: Bundle?) {
        logLaunchKind(saved)
        val dark = when (appearance) { "daylight" -> false; "system" -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES; else -> true }
        setTheme(if (dark) R.style.AQSSMidnightTheme else R.style.AQSSReadOnlyTheme)
        skin = InterfaceTheme(this, dark)
        hintText = getString(R.string.hint_waiting)
        root = vertical().apply { setBackgroundColor(skin.background) }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(4), dp(16), dp(4)) }
        pageBack = button("‹ Back") { backPage() }.apply { contentDescription = "Back to previous page" }
        header.addView(pageBack, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
        brand = TextView(this).apply { text = if (resources.configuration.fontScale >= 1.5f) "AQSS" else "BODYGUARD"; textSize = 12f; setTypeface(null, Typeface.BOLD); setTextColor(skin.accent); letterSpacing = .13f }
        header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(button("Jump to") { tutorial.chooseSection() }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
        help = button("? Help") { tutorial.chooseTopic() }.apply { contentDescription = "Help & tutorials" }
        header.addView(help)
        root.addView(header)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        scroll = ScrollView(this).apply { isFillViewport = false; clipToPadding = true }
        column = vertical().apply { setPadding(dp(20), dp(18), dp(20), dp(20)) }
        scroll.addView(column, ViewGroup.LayoutParams(-1, -2))
        body.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        tutorial = TutorialGuide(this, scroll, targets, skin,
            currentPage = { page },
            openSetup = { group -> openSetup(group) },
            currentSetupSystem = { selectedSetupSystem },
            setSetupSystem = { selectedSetupSystem = it },
            openPhoto = { openInputTool("photo", fromTutorial = tutorial.isActive) },
            openTool = { tool -> if (tool == "voice") openInputTool("voice") else startActivity(Intent(this, LiveSoundCheckActivity::class.java).putExtra("dark", skin.dark)) },
            navigate = { target, area ->
                val destination = InterfaceContent.targetPages[target] ?: "home"
                if (destination != page || (destination == "settings" && !advancedExpanded && target != "appearance")) rememberPage()
                showingExample = false
                chartValuesVisible = false
                page = InterfaceContent.targetPages[target] ?: "home"
                if (page == "sound") optionsExpanded = true
                if (page == "settings") advancedExpanded = target != "appearance"
                if (page == "devices") deviceDetails = true
                detailSections.add(target)
                if (area == "checklist") checklistExpanded = true
                renderPage()
            },
            restorePage = { previous -> if (page != previous) rememberPage(); page = previous; renderPage() },
            focusHelp = { help.requestFocus(); help.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED) },
            finished = { id -> if (id == "getting_started") beginnerTourFinished = true },
            stateChanged = {
                val visible = if (tutorial.isActive) View.GONE else View.VISIBLE
                header.visibility = visible; scroll.visibility = visible
                if (::nav.isInitialized) nav.visibility = visible
                if (!tutorial.isActive) getSharedPreferences("aqss-presentation", MODE_PRIVATE).edit().putBoolean("guideDismissedV1", true).apply()
                syncBackCallback()
            })
        body.addView(tutorial.footer, LinearLayout.LayoutParams(-1, -1))
        nav = LinearLayout(this).apply { setPadding(dp(8), dp(8), dp(8), dp(8)); setBackgroundColor(skin.surface) }
        root.addView(nav)
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            root.setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
        if (saved == null) {
            // The system splash is icon-sized on Android 12+. Keep the owner's full
            // opening artwork readable; tapping skips it without waiting for a timer.
            val frame = FrameLayout(this)
            val artwork = StartupArtworkView(this).apply {
                setBackgroundColor(Color.WHITE)
                contentDescription = getString(R.string.startup_artwork_description)
                isFocusable = true
                if (Build.VERSION.SDK_INT >= 30) {
                    setOnApplyWindowInsetsListener { view, insets ->
                        val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                        view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                        insets
                    }
                }
            }
            root.visibility = View.INVISIBLE
            frame.addView(root, FrameLayout.LayoutParams(-1, -1))
            frame.addView(artwork, FrameLayout.LayoutParams(-1, -1))
            setContentView(frame)
            setSystemBars(false, true)
            var firstFrameDrawn = false
            var systemSplashExited = Build.VERSION.SDK_INT < 31
            var startupTimeoutScheduled = false
            fun startupDiagnostic(event: String) {
                Log.i(
                    "AQSSStartupDiag",
                    "event=$event wall_ms=${System.currentTimeMillis()} elapsed_ms=${SystemClock.elapsedRealtime()} " +
                        "api=${Build.VERSION.SDK_INT} firstFrameDrawn=$firstFrameDrawn " +
                        "systemSplashExited=$systemSplashExited timeoutScheduled=$startupTimeoutScheduled " +
                        "dismissPending=${dismissStartup != null} finishing=$isFinishing destroyed=$isDestroyed"
                )
            }
            startupDiagnostic("artwork_installed")
            val finishStartup = Runnable {
                startupDiagnostic("finish_runnable")
                dismissStartup = null
                frame.removeView(artwork)
                root.visibility = View.VISIBLE
                setSystemBars(dark)
            }
            dismissStartup = {
                startupDiagnostic("dismiss_requested")
                artwork.removeCallbacks(finishStartup)
                finishStartup.run()
            }
            artwork.setOnClickListener { dismissStartup?.invoke() }
            fun scheduleStartupEnd() {
                startupDiagnostic("schedule_check")
                if (!firstFrameDrawn || !systemSplashExited || startupTimeoutScheduled || dismissStartup == null) return
                startupTimeoutScheduled = true
                startupDiagnostic("timeout_scheduled")
                artwork.postOnAnimation {
                    startupDiagnostic("post_animation_callback")
                    if (dismissStartup != null && !isFinishing && !isDestroyed) {
                        artwork.postDelayed(finishStartup, 1500L)
                        startupDiagnostic("dismiss_delay_1500ms_posted")
                    }
                }
            }
            if (Build.VERSION.SDK_INT >= 31) {
                Log.i("AQSSStartupDiag", "event=splash_listener_registration_begin api=${Build.VERSION.SDK_INT}")
                splashScreen.setOnExitAnimationListener { systemSplash ->
                    startupDiagnostic("system_splash_exit_callback")
                    systemSplash.remove()
                    systemSplashExited = true
                    startupDiagnostic("system_splash_removed")
                    scheduleStartupEnd()
                }
                Log.i("AQSSStartupDiag", "event=splash_listener_registration_complete api=${Build.VERSION.SDK_INT}")
            }
            val listener = object : ViewTreeObserver.OnDrawListener {
                override fun onDraw() {
                    if (firstFrameDrawn) return
                    firstFrameDrawn = true
                    startupDiagnostic("first_frame_drawn")
                    artwork.postOnAnimation {
                        if (artwork.viewTreeObserver.isAlive) artwork.viewTreeObserver.removeOnDrawListener(this)
                        startupDiagnostic("first_frame_listener_removed")
                        artwork.postDelayed({
                            if (!systemSplashExited && dismissStartup != null &&
                                !isFinishing && !isDestroyed
                            ) {
                                startupDiagnostic("system_splash_callback_fallback")
                                systemSplashExited = true
                                scheduleStartupEnd()
                            }
                        }, 1000L)
                        scheduleStartupEnd()
                    }
                }
            }
            artwork.viewTreeObserver.addOnDrawListener(listener)
        } else {
            setContentView(root)
            setSystemBars(dark)
        }
        renderPage(); tutorial.restore(saved)
        saved?.getInt("scrollY")?.let { y -> scroll.post { scroll.scrollTo(0, y) } }
        if (!tutorial.isActive && !getSharedPreferences("aqss-presentation", MODE_PRIVATE).getBoolean("guideDismissedV1", false)) tutorial.start("getting_started")
        syncBackCallback()
    }

    private fun setSystemBars(dark: Boolean, launching: Boolean = false) {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (launching || !dark) View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0
        @Suppress("DEPRECATION")
        window.statusBarColor = if (launching) Color.WHITE else skin.background
        @Suppress("DEPRECATION")
        window.navigationBarColor = if (launching) Color.WHITE else skin.surface
    }

    private fun dp(value: Int) = skin.dp(value)
    private fun vertical() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun button(label: String, primary: Boolean = false, action: () -> Unit) = Button(this).apply { text = label; skin.style(this, primary); setOnClickListener { action() } }
    private fun label(parent: LinearLayout, value: String, size: Float = 16f, color: Int = skin.text, bold: Boolean = false): TextView {
        val view = TextView(this).apply {
            text = value; textSize = size; setTextColor(color); setPadding(0, 0, 0, dp(8))
            if (bold) { setTypeface(null, Typeface.BOLD); if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true }
        }
        parent.addView(view, LinearLayout.LayoutParams(-1, -2)); return view
    }
    private fun card(target: String? = null, content: (LinearLayout) -> Unit): LinearLayout {
        val box = vertical().apply { setPadding(dp(18), dp(18), dp(18), dp(18)); background = skin.card() }
        column.addView(box, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(18) })
        target?.let { targets[it] = box }
        content(box); return box
    }
    private fun action(parent: LinearLayout, title: String, primary: Boolean = false, expanded: Boolean? = null, description: String? = null, onClick: () -> Unit) {
        parent.addView(button(title, primary, onClick).apply {
            description?.let { contentDescription = it }
            expanded?.let { value ->
                val state = if (value) "Expanded" else "Collapsed"
                if (Build.VERSION.SDK_INT >= 30) stateDescription = state else contentDescription = "${description ?: title}. $state"
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
    }
    private fun section(title: String, detail: String, explanation: String, target: String) = card(target) { c ->
        val heading = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        label(heading, title, 20f, bold = true).layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        heading.addView(question(title, explanation, target))
        c.addView(heading)
        label(c, detail, 16f, if (detail.contains("Unknown") || detail == "Unavailable") skin.warning else skin.text, true)
    }
    private fun destination(title: String, subtitle: String, action: () -> Unit) {
        column.addView(button("$title\n$subtitle    ›", action = action).apply { gravity = Gravity.START or Gravity.CENTER_VERTICAL; contentDescription = "$title. $subtitle" }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(16) })
    }

    private fun renderPage(preserveScroll: Boolean = false) {
        val previousScroll = if (preserveScroll) scroll.scrollY else 0
        if (::tutorial.isInitialized) tutorial.detachTarget()
        hintView = null; settingControls.clear(); targets.clear(); column.removeAllViews(); scroll.scrollTo(0, 0)
        val current = InterfaceContent.pages.single { it.id == page }
        val advanced = page == "settings" && advancedExpanded
        val config = resources.configuration
        val stacked = advanced || config.fontScale >= 1.3f || config.screenWidthDp < 360
        val heading = LinearLayout(this).apply {
            orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = label(heading, if (advanced) "Advanced Settings" else current.title.uppercase(), 28f, bold = true)
        if (!stacked) title.layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        heading.addView(FeaturePictureGuide.button(skin, if (advanced) "settings-advanced" else page))
        column.addView(heading, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        val task = when {
            advanced -> "switch-help" to "Tap the question mark beside a switch to learn what it does."
            page == "sound" -> "start-mic" to "Choose a sound tool below. Start begins a check; Stop ends it."
            page == "devices" -> "choose-tv" to "Choose your TV brand, then follow the pictures for your TV system."
            page == "insights" -> "recent" to "Open Recent sound checks to see the checks you completed."
            page == "settings" -> "day-night" to "Tap Appearance to choose a light or dark background."
            else -> "open-guide" to "Open the TV guide below. Follow one picture at a time."
        }
        column.addView(FeaturePictureGuide.step(skin, task.first, task.second))
        when (page) {
            "sound" -> soundPage()
            "devices" -> devicesPage()
            "insights" -> insightsPage()
            "settings" -> settingsPage()
            else -> homePage()
        }
        renderNav(); syncBackCallback()
        pageBack.visibility = if (pageHistory.isEmpty()) View.GONE else View.VISIBLE
        brand.text = if (pageHistory.isEmpty()) { if (resources.configuration.fontScale >= 1.5f) "AQSS" else "BODYGUARD" } else ""
        tutorial.refreshHighlight()
        if (preserveScroll) scroll.post { scroll.scrollTo(0, previousScroll) }
    }
    private fun renderNav() {
        nav.removeAllViews()
        if (resources.configuration.fontScale >= 1.5f) {
            val title = InterfaceContent.pages.single { it.id == page }.title
            nav.addView(button("Pages · $title") {
                skin.menu("Choose a page", InterfaceContent.pages.map { it.title to { openPage(it.id) } })
            }, LinearLayout.LayoutParams(-1, -2))
        } else {
            InterfaceContent.pages.forEach { item ->
                nav.addView(button(item.title) { openPage(item.id) }.apply {
                    textSize = 12f; minHeight = dp(58); setPadding(dp(1), dp(4), dp(1), dp(4))
                    val ink = if (page == item.id) skin.accent else skin.muted
                    setTextColor(ink)
                    setCompoundDrawablesWithIntrinsicBounds(null, InterfaceSymbol(skin, item.id, ink), null, null)
                    compoundDrawablePadding = dp(4)
                    background = skin.shape(if (page == item.id) skin.raised else skin.surface, 14)
                    if (page == item.id) text = "• ${item.title}"
                    contentDescription = item.title; isSelected = page == item.id
                    if (Build.VERSION.SDK_INT >= 30) stateDescription = if (isSelected) "Selected" else "Not selected"
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(4) })
            }
        }
    }
    private fun openPage(id: String) {
        if (id == page) return
        rememberPage()
        tutorial.close(restore = false); showingExample = false; chartValuesVisible = false; page = id
        optionsExpanded = false; advancedExpanded = false; checklistExpanded = false; deviceDetails = false
        detailSections.clear()
        renderPage()
    }
    private fun location() = Bundle().apply {
        putString("page", page); putInt("scrollY", scroll.scrollY)
        putBoolean("optionsExpanded", optionsExpanded); putBoolean("advancedExpanded", advancedExpanded)
        putBoolean("checklistExpanded", checklistExpanded); putBoolean("deviceDetails", deviceDetails)
        putStringArrayList("detailSections", ArrayList(detailSections))
        putBoolean("showingExample", showingExample); putBoolean("chartValuesVisible", chartValuesVisible)
    }
    private fun rememberPage() {
        pageHistory.addLast(location())
        if (pageHistory.size > 32) pageHistory.removeFirst()
    }
    private fun backPage(): Boolean {
        val previous = pageHistory.pollLast() ?: return false
        page = previous.getString("page") ?: "home"
        optionsExpanded = previous.getBoolean("optionsExpanded"); advancedExpanded = previous.getBoolean("advancedExpanded")
        checklistExpanded = previous.getBoolean("checklistExpanded"); deviceDetails = previous.getBoolean("deviceDetails")
        detailSections.clear(); detailSections.addAll(previous.getStringArrayList("detailSections") ?: emptyList())
        showingExample = previous.getBoolean("showingExample"); chartValuesVisible = previous.getBoolean("chartValuesVisible")
        renderPage()
        scroll.post { scroll.scrollTo(0, previous.getInt("scrollY")) }
        return true
    }
    private fun toggleDetails(target: String) {
        if (!detailSections.remove(target)) detailSections.add(target)
        renderPage(true)
    }
    private fun jump(target: String) { tutorial.jump(target) }

    private fun homePage() {
        card("welcome") { c ->
            c.addView(ConnectionHeadView(this, coverage.state == SessionState.ACTIVE), LinearLayout.LayoutParams(-1, dp(220)).apply { bottomMargin = dp(12) })
            label(c, if (coverage.state == SessionState.ACTIVE) "Connection active" else "Connection not verified", 18f, bold = true)
            action(c, if (beginnerTourFinished) "Replay connection guide" else "TV & smart-home guide", true) { tutorial.start("getting_started") }
            if (tutorial.hasPausedTutorial) c.addView(roseButton(this, skin, "Back to Tutorial") { tutorial.returnToTutorial() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            action(c, if ("coverage" in detailSections) "? Hide status help" else "? Status help", expanded = "coverage" in detailSections) { toggleDetails("coverage") }
            if ("coverage" in detailSections) {
                label(c, "Unknown physical state", 18f, skin.warning, true)
                label(c, "No output observation", 15f)
                label(c, "This preview has no verified TV connection. Setup pictures explain the official apps.", 15f, skin.muted)
                targets["coverage"] = c
                action(c, "Review readiness", true) { checklistExpanded = true; jump("capability") }
            }
        }
    }
    private fun openSetup(group: String = "") {
        pendingPictureTarget = tutorial.pictureTarget
        @Suppress("DEPRECATION")
        val currentBrand = tutorial.selectedTV
        val remembered = selectedSetupSystem?.takeIf { currentBrand.isEmpty() || it == currentBrand || it.startsWith(currentBrand + "_") }
        val destination = remembered?.takeIf { group.isNotEmpty() && it.startsWith(group + "_") && com.aqss.nativefeedback.SetupContent.groups.any { item -> item.id == it } } ?: group
        startActivityForResult(Intent(this, SetupGuideActivity::class.java).putExtra("group", if (group == "phone_wifi") "phone" else destination).putExtra("deviceGroup", if (group == "phone_wifi") "" else remembered ?: currentBrand).putExtra("returningToTutorial", tutorial.isActive).putExtra("dark", skin.dark), PICTURE_REQUEST)
    }
    @Deprecated("Existing framework Activity shell; validates local learning results only")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PHOTO_REQUEST) {
            if (resultCode == RESULT_OK && ::tutorial.isInitialized) tutorial.useSuggestedTV(data?.getStringExtra("suggestedBrand"))
            return
        }
        if (requestCode != PICTURE_REQUEST) return
        val expected = pendingPictureTarget
        pendingPictureTarget = null
        val system = data?.getStringExtra(SetupGuideActivity.SELECTED_SYSTEM)
            ?.takeIf { id -> com.aqss.nativefeedback.SetupContent.groups.any { it.id == id } }
        if (system != null) {
            // Viewing another brand from mismatch help does not replace the tutorial TV.
            val brand = if (expected != null && ::tutorial.isInitialized) tutorial.selectedTV else ""
            if (brand !in listOf("", "other", "unsure") && system != brand && !system.startsWith(brand + "_")) return
            selectedSetupSystem = system
        }
        if (resultCode == RESULT_OK && expected != null && ::tutorial.isInitialized) {
            val partOne = data?.getStringExtra(SetupGuideActivity.COMPLETED_TV_ROUTE)
            if (expected == "connectionPlan" && partOne != null) tutorial.completePictures(expected, partOne)
            data?.getStringExtra(SetupGuideActivity.COMPLETED_ROUTE)?.let { route ->
                tutorial.completePictures(if (partOne != null && expected == "connectionPlan") "connectionCheck" else expected, route)
            }
        }
    }
    @Suppress("DEPRECATION")
    private fun openInputTool(mode: String, fromTutorial: Boolean = false) {
        val intent = Intent(this, InputAssistanceActivity::class.java).putExtra("mode", mode).putExtra("dark", skin.dark).putExtra("fromTutorial", fromTutorial)
        if (fromTutorial) {
            startActivityForResult(intent, PHOTO_REQUEST)
        } else startActivity(intent)
    }

    private fun soundPage() {
        destination("Live sound check", "Try the phone microphone for 30 seconds") {
            startActivity(Intent(this, LiveSoundCheckActivity::class.java).putExtra("dark", skin.dark))
        }
        destination("Voice check", "See microphone activity and recognized words") { openInputTool("voice") }
        action(column, "? More sound tools") {
            skin.menu("More sound tools", listOf(
                "Jump to Test setup" to { startActivity(Intent(this, TestSetupActivity::class.java).putExtra("dark", skin.dark)) },
                "Jump to Output inventory" to { startActivity(Intent(this, OutputInventoryActivity::class.java).putExtra("dark", skin.dark)) },
                "Jump to recent sound checks" to { showRecentSoundChecks(this, skin) }
            ))
        }
        card("options") { c ->
            label(c, "Sound options", 22f, bold = true)
            action(c, if (optionsExpanded) "? Hide sound options" else "? Sound options", expanded = optionsExpanded) { tutorial.close(false); optionsExpanded = !optionsExpanded; renderPage(true) }
            if (optionsExpanded) {
                action(c, "Help with options") { tutorial.start("sound") }
            }
        }
        if (optionsExpanded) {
            section("Volume", "Unavailable", "No qualified device volume control is connected.", "volume")
            card("sound") { c ->
                label(c, "UNAVAILABLE", 12f, skin.warning, true)
                label(c, "Sound presets", 22f, bold = true)
                for (id in listOf("dialogue", "night")) {
                    val item = InterfaceContent.settings.single { it.id == id }
                    val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
                    label(row, item.title, 20f, bold = true).layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    row.addView(question(item.title, item.explanation, id)); c.addView(row)
                }
            }
            section("Custom Equalizer", "Unavailable", "Frequency-band adjustments need a qualified device capability. No bands are being changed.", "equalizer")
            section("Captions option", "Unavailable", "No authored caption track or selectable caption mode is connected.", "captionOption")
            section("Defaults and Undo", "Unavailable", "No confirmed device settings or verified change are available to save, restore, or undo.", "defaults")
        }
        section("Captions", "Not observed", "No authored caption track has been discovered or selected.", "captions")
    }
    private fun devicesPage() {
        destination("Set up your TV", "One picture at a time") { tutorial.start("getting_started") }
        label(column, "Connection not verified", 16f, skin.muted)
        action(column, if (deviceDetails) "? Hide device help" else "? Device help", expanded = deviceDetails) { deviceDetails = !deviceDetails; renderPage(true) }
        if (!deviceDetails) return
        label(column, "Testing with friends", 20f, bold = true)
        label(column, com.aqss.nativefeedback.TVTrialReport.BETA_SCOPE, 16f, skin.muted)
        destination("VIZIO network check", "Check one TV address on home Wi-Fi") {
            startActivity(Intent(this, TVNetworkCheckActivity::class.java).putExtra("dark", skin.dark))
        }
        destination("TV photo setup", "Read a model label or settings photo") { openInputTool("photo") }
        destination("Illustrated setup guides", "Jump to a TV or home app") { openSetup() }
        action(column, "TV & smart-home guide") { tutorial.start("getting_started") }
        column.addView(tutorial.connectionOverview(), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(18) })
        card("capability") { c ->
            label(c, "Readiness checklist", 22f, bold = true)
            label(c, if (capability.label == "UNKNOWN" && !capability.canActuate && capability.reasons.size == 6) "Six setup checks unknown" else "Unavailable — checklist unconfirmed", 17f, skin.warning)
            label(c, "Hardware, qualification, permission, route, runtime and independent observation.", 16f, skin.muted)
            action(c, if (checklistExpanded) "Hide readiness checklist" else "Show readiness checklist", true, checklistExpanded) { tutorial.close(false); checklistExpanded = !checklistExpanded; renderPage(true) }
            action(c, "Help with readiness") { tutorial.start("readiness") }
        }
        if (checklistExpanded) TutorialContent.topics.single { it.id == "readiness" }.steps.forEach { section(it.title, "Unknown", it.explanation, it.target) }
        card("hint") { c ->
            val heading = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            label(heading, "Foreground OS hint", 20f, bold = true).layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            heading.addView(question("Foreground OS hint", "Only this app's callbacks while active. These cannot verify playback, another app's route, or physical output.", "hint"))
            c.addView(heading)
            hintView = label(c, hintText, 16f)
        }
        section("Move this session", "Unavailable", "No supported endpoint or verified transfer path is connected. Moving between iPhone and Android needs qualification in both directions.", "handoff")
        action(column, "Help with session transfer") { tutorial.start("handoff") }
    }
    private fun insightsPage() {
        action(column, "Recent sound checks") { showRecentSoundChecks(this, skin) }
        card("trends") { c ->
            label(c, "Audio trends", 22f, bold = true)
            if (showingExample) {
                label(c, InterfaceContent.exampleLabel, 13f, skin.warning, true)
                label(c, InterfaceContent.exampleTitle, 18f, bold = true)
                label(c, "Invented values for learning this graph. They are not microphone readings, dB measurements or proof of protection.", 15f, skin.muted)
                val graph = LinearLayout(this)
                val axis = vertical()
                for (n in listOf("100", "50", "0")) axis.addView(TextView(this).apply { text = n; textSize = 12f; setTextColor(skin.muted); gravity = if (n == "0") Gravity.BOTTOM else if (n == "50") Gravity.CENTER_VERTICAL else Gravity.TOP }, LinearLayout.LayoutParams(-2, 0, 1f))
                graph.addView(axis, LinearLayout.LayoutParams(dp(34), -1))
                graph.addView(InterfaceGraphic(this, skin, "chart"), LinearLayout.LayoutParams(0, -1, 1f))
                c.addView(graph, LinearLayout.LayoutParams(-1, dp(155)))
                val ends = LinearLayout(this)
                for ((index, name) in listOf("Sample 1", "Sample 8").withIndex()) ends.addView(TextView(this).apply {
                    text = name; textSize = 12f; setTextColor(skin.muted)
                    gravity = if (index == 0) Gravity.START else Gravity.END
                }, LinearLayout.LayoutParams(0, -2, 1f))
                c.addView(ends)
                label(c, InterfaceContent.exampleUnit, 12f, skin.muted)
                action(c, if (chartValuesVisible) "Hide chart values" else "Read chart values") { chartValuesVisible = !chartValuesVisible; renderPage(true) }
                if (chartValuesVisible) InterfaceContent.exampleValues.forEachIndexed { i, v -> label(c, "Sample ${i + 1}: ${v.toInt()} relative units", 15f, skin.muted) }
                action(c, "Close example") { showingExample = false; chartValuesVisible = false; renderPage() }
            } else {
                c.addView(InterfaceGraphic(this, skin, "wave"), LinearLayout.LayoutParams(-1, dp(70)))
                label(c, "No measurements yet", 21f, bold = true)
                action(c, if ("trends" in detailSections) "Hide measurement details" else "Measurement details", expanded = "trends" in detailSections) { toggleDetails("trends") }
                if ("trends" in detailSections) label(c, "A qualified observation source is needed before a real trend can appear. Missing measurements cannot establish safe audio.", 16f, skin.muted)
                action(c, "? Insights help") { skin.menu("Insights help", listOf("Explore an example" to { showingExample = true; renderPage() }), "Real recent checks are shown separately. The example graph uses invented values.") }
            }
        }
        section("Session history", "No observed events", "A missing history cannot establish continuous coverage. Requests and verified results will need distinct records.", "history")
    }
    private fun settingsPage() {
        if (advancedExpanded) {
            whiteSettingsCard("advanced") { c ->
                InterfaceContent.settings.forEachIndexed { index, item ->
                    settingRow(c, item)
                    if (index != InterfaceContent.settings.lastIndex) settingsDivider(c)
                }
            }
            whiteSettingsCard { c ->
                settingInfo(c, "Device and route", "Unknown", "No qualified output hardware or route has been identified. Use the matching device guide, then independently verify its output path.", "route")
                settingsDivider(c)
                settingInfo(c, "Physical output", "Unknown", "No independent observation is available. Options cannot verify audible output. A completed guide or an app button does not prove a physical connection.", "physical")
                settingsDivider(c)
                settingInfo(c, "Privacy and storage", "", "No audio files saved by this app. Appearance and guide progress stay on this phone. Voice check uses the microphone only after you start it. Audio, recognized words and photo details are not saved by AQSS or uploaded. Closing the tool clears its details.", "privacy")
                settingsDivider(c)
                settingInfo(c, "Move this session", "Unavailable", "No authorized endpoint or verified transfer path is connected. Moving a session between iPhone and Android requires qualification in both directions.", "handoffOption")
                settingsDivider(c)
                settingInfo(c, "Private support report", "Review before sharing", InterfaceContent.future.single { it.id == "support" }.explanation, "support")
            }
            action(column, "Advanced Settings tutorial") { tutorial.start("advanced") }
            return
        }
        card("appearance") { c ->
            val heading = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            label(heading, "Appearance", 22f, bold = true).layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            heading.addView(question("Appearance", "Midnight uses a dark background. Daylight uses a light background. System follows your phone’s appearance. This choice is saved on this phone and works without a TV connection.", "appearance"))
            c.addView(heading)
            action(c, "Appearance · ${appearance.replaceFirstChar { it.uppercase() }}") {
                skin.menu("Appearance", listOf("midnight", "daylight", "system").map { value -> value.replaceFirstChar { it.uppercase() } to {
                    val state = Bundle(); savePresentation(state); tutorial.pause(); appearance = value; build(state)
                } })
            }
        }
        action(column, "? More settings", description = "More settings") {
            skin.menu("More settings", listOf(
                "Jump to Advanced Settings" to { rememberPage(); tutorial.close(false); advancedExpanded = true; renderPage() },
                "Build details" to { showBuildDetails() },
                "Private support report" to { showSupportReport() }
            ))
        }
    }

    private fun installedBuildDetails() = installedAppBuildDetails(this)

    private fun showBuildDetails() {
        val details = installedBuildDetails()
        showInformation("Build details", "$details\n\nInclude the version and build when reporting a problem.", "build", shareText = details)
    }

    private fun showSupportReport() {
        val report = PrivateSupportReportSnapshot(installedBuildDetails(), SoundCheckRecaps.process.snapshot())
        showPrivateSupportReport(this, skin, report)
    }

    private fun showInformation(title: String, explanation: String, target: String, shareText: String? = null, shareTitle: String = "Share build details") {
        val content = vertical().apply { setPadding(dp(20), dp(14), dp(20), dp(14)); setBackgroundColor(skin.background) }
        val holder = ScrollView(this).apply { addView(content) }
        val dialog = AlertDialog.Builder(this).setView(holder).create()
        val heading = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        label(heading, title, 22f, bold = true).layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        heading.addView(roseButton(this, skin, "Back", compact = true) { dialog.dismiss() })
        content.addView(heading)
        label(content, explanation, 17f)
        if (shareText != null) action(content, shareTitle) {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, shareText)
            }
            try {
                startActivity(Intent.createChooser(send, null))
            } catch (error: RuntimeException) {
                if (error !is ActivityNotFoundException && error !is SecurityException) throw error
                Toast.makeText(this, "Sharing is unavailable. You can read the details shown here.", Toast.LENGTH_LONG).show()
            }
        }
        if (InterfaceContent.targetPages.containsKey(target)) action(content, "Jump to this setting") { dialog.dismiss(); jump(target) }
        if (target == "voice") action(content, "Show voice steps") { dialog.dismiss(); openSetup("voice") }
        dialog.show()
    }

    private fun question(title: String, explanation: String, target: String, light: Boolean = false): Button = button("[?]") {
        if (target == "support") showSupportReport() else showInformation(title, explanation, target)
    }.apply {
        contentDescription = "About $title"; tag = "help-$target"
        if (light) { setTextColor(Color.BLACK); background = skin.shape(Color.WHITE, 8) }
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 18f)
        setPadding(0, 0, 0, 0)
    }
    private fun whiteSettingsCard(target: String? = null, content: (LinearLayout) -> Unit) {
        val c = vertical().apply { setPadding(dp(14), dp(4), dp(14), dp(4)); background = skin.shape(Color.WHITE, 20) }
        column.addView(c, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(18) })
        target?.let { targets[it] = c }; content(c)
    }
    private fun settingsDivider(parent: LinearLayout) { parent.addView(View(this).apply { setBackgroundColor(Color.rgb(222, 222, 224)) }, LinearLayout.LayoutParams(-1, dp(1))) }
    private fun settingRow(parent: LinearLayout, item: InterfaceSetting) {
        val box = vertical().apply { setPadding(0, dp(8), 0, dp(8)) }
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val title = TextView(this).apply { text = item.title; textSize = 17f; setTextColor(Color.BLACK); setTypeface(null, Typeface.BOLD) }
        val control = SettingSwitchControl(this, skin).apply {
            contentDescription = item.title; tag = "setting-${item.id}"
            isChecked = settingSwitches.isOn(item.id)
            setOnCheckedChangeListener { _, _ ->
                if (!refreshingSettings) {
                    settingSwitches.press(item.id, settingsConnectionVerified, settingClock())
                    refreshSettingControls(); scheduleSettingReset()
                }
            }
        }
        if (resources.configuration.fontScale >= 1.5f) {
            box.addView(title)
            row.addView(question(item.title, item.explanation, item.id, true))
            row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        } else {
            row.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(question(item.title, item.explanation, item.id, true))
        }
        row.addView(control, LinearLayout.LayoutParams(dp(64), dp(48)))
        box.addView(row)
        val prompt = TextView(this).apply {
            text = "Not connected."; textSize = 15f; setTextColor(Color.BLACK)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            visibility = if (settingSwitches.isAttempting(item.id)) View.VISIBLE else View.GONE
        }
        box.addView(prompt); parent.addView(box); targets[item.id] = box
        settingControls[item.id] = control to prompt
        refreshSettingControls()
    }
    private fun settingInfo(parent: LinearLayout, title: String, detail: String, explanation: String, target: String) {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(8), 0, dp(8)) }
        val words = vertical()
        label(words, title, 17f, Color.BLACK, true)
        if (detail.isNotEmpty()) label(words, detail, 15f, Color.DKGRAY)
        row.addView(words, LinearLayout.LayoutParams(0, -2, 1f)); row.addView(question(title, explanation, target, true))
        if (target == "support") row.setOnClickListener { showSupportReport() }
        parent.addView(row); targets[target] = row
    }
    private fun settingClock() = SystemClock.elapsedRealtime() / 1000.0
    private fun refreshSettingControls() {
        refreshingSettings = true
        settingControls.forEach { (id, pair) ->
            pair.first.isChecked = settingSwitches.isOn(id)
            if (Build.VERSION.SDK_INT >= 30) pair.first.stateDescription = if (settingSwitches.isAttempting(id)) "On temporarily. Not connected." else if (settingSwitches.isOn(id)) "On" else "Off"
            pair.second.visibility = if (settingSwitches.isAttempting(id)) View.VISIBLE else View.GONE
        }
        refreshingSettings = false
    }
    private fun scheduleSettingReset() {
        settingHandler.removeCallbacks(settingReset)
        settingSwitches.nextExpiry?.let { expiry -> settingHandler.postDelayed(settingReset, ((expiry - settingClock()) * 1000).toLong().coerceAtLeast(1)) }
    }
    private fun resetSettingSwitches() {
        settingHandler.removeCallbacks(settingReset); settingSwitches.connectionLost(); refreshSettingControls()
    }
    private fun handleLocalBack(): Boolean {
        when {
            tutorial.isActive -> tutorial.back()
            showingExample -> { showingExample = false; chartValuesVisible = false; renderPage() }
            pageHistory.isNotEmpty() -> backPage()
            else -> return false
        }
        return true
    }
    private fun syncBackCallback() {
        if (Build.VERSION.SDK_INT < 33 || !::tutorial.isInitialized) return
        val needed = tutorial.isActive || showingExample || pageHistory.isNotEmpty()
        if (needed && backCallback == null) {
            val callback = OnBackInvokedCallback { handleLocalBack() }
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback); backCallback = callback
        } else if (!needed) { backCallback?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }; backCallback = null }
    }
    @Deprecated("Legacy Back fallback for Android 8–12")
    @android.annotation.SuppressLint("GestureBackNavigation") // API 33+ uses syncBackCallback's platform dispatcher.
    override fun onBackPressed() { if (!handleLocalBack()) super.onBackPressed() }
    override fun onPause() {
        dismissStartup?.invoke()
        super.onPause()
    }
    override fun onDestroy() {
        dismissStartup?.invoke()
        resetSettingSwitches()
        if (Build.VERSION.SDK_INT >= 33) backCallback?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
        backCallback = null; super.onDestroy()
    }
    private fun savePresentation(outState: Bundle) {
        outState.putAll(location())
        outState.putParcelableArrayList("pageHistory", ArrayList(pageHistory))
        outState.putBoolean("beginnerTourFinished", beginnerTourFinished)
        outState.putString("pendingPictureTarget", pendingPictureTarget)
        outState.putString("selectedSetupSystem", selectedSetupSystem)
        tutorial.save(outState)
    }
    override fun onSaveInstanceState(outState: Bundle) { savePresentation(outState); super.onSaveInstanceState(outState) }
    private fun updateHint(id: Int) { hintText = getString(id); hintView?.text = hintText }

    override fun onStart() {
        super.onStart()
        tutorial.resume()
        observationEpoch += 1
        val epoch = observationEpoch
        updateHint(R.string.hint_waiting)
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                if (observing && observationEpoch == epoch) updateHint(R.string.hint_added)
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                if (observing && observationEpoch == epoch) updateHint(R.string.hint_removed)
            }
        }
        try {
            (getSystemService(AUDIO_SERVICE) as AudioManager).registerAudioDeviceCallback(
                callback, Handler(Looper.getMainLooper())
            )
            deviceCallback = callback
            observing = true
        } catch (_: RuntimeException) {
            updateHint(R.string.hint_unavailable)
        }
    }

    override fun onStop() {
        resetSettingSwitches()
        tutorial.pause()
        observationEpoch += 1
        observing = false
        deviceCallback?.let { callback ->
            runCatching {
                (getSystemService(AUDIO_SERVICE) as AudioManager).unregisterAudioDeviceCallback(callback)
            }
        }
        deviceCallback = null
        updateHint(R.string.hint_paused)
        super.onStop()
    }
}

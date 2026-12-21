package app.foyer.tv.system

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Intent
import android.graphics.Path
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.os.Bundle
import app.foyer.protocol.model.InputFocus
import app.foyer.protocol.model.RemoteKey
import app.foyer.tv.core.FoyerGraph
import app.foyer.tv.core.KeyCapture
import app.foyer.protocol.model.KeyBinding
import app.foyer.protocol.model.KeyBindings
import android.accessibilityservice.AccessibilityServiceInfo
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Home takeover (stock launcher in front -> start Foyer) and remote control target.
 * Public entry points are thread-safe: they hop to the main thread.
 */
class FoyerAccessibilityService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private var pointer: PointerOverlay? = null

    private var lastTakeoverAt = 0L
    private var homeComponent: ComponentName? = null

    private var lastEditableNode: AccessibilityNodeInfo? = null
    private var lastEmitted: InputFocus? = null

    private var scrollDx = 0f
    private var scrollDy = 0f
    private var scrollPending = false
    private var gestureBusy = false

    private val scope = MainScope()
    private var bindingsJob: Job? = null
    private var keyBindings: Map<Int, KeyBinding> = emptyMap()
    private var gestureTimer: Runnable? = null
    private var swallowUpOf = -1
    private val gesture = KeyGesture(
        schedule = { ms, action -> val r = Runnable(action); gestureTimer = r; main.postDelayed(r, ms) },
        cancel = { gestureTimer?.let(main::removeCallbacks); gestureTimer = null },
        launch = ::launchApp,
    )

    override fun onServiceConnected() {
        super.onServiceConnected()
        pointer = PointerOverlay(this)
        SystemBridge.attach(this)
        Log.i(TAG, "connected")
        bindingsJob?.cancel()
        bindingsJob = scope.launch {
            kotlinx.coroutines.flow.combine(
                FoyerGraph.configStore.config.map { it.keyBindings }.distinctUntilChanged(),
                KeyCapture.active,
            ) { list, capturing -> list to capturing }.collect { (list, capturing) -> applyKeyBindings(list, capturing) }
        }
        if (SelfUpdateImpl.reopen) {
            SelfUpdateImpl.reopen = false
            startFoyerHome()
        }
        // After an update or reboot the stock launcher may already be in front; no window event follows.
        main.postDelayed(::takeOverIfStockInFront, CONNECT_CHECK_MS)
    }

    private fun takeOverIfStockInFront() {
        val pkg = rootInActiveWindow?.packageName?.toString() ?: return
        if (pkg !in STOCK_LAUNCHERS) return
        if (!FoyerGraph.configStore.config.value.homeTakeover) return
        lastTakeoverAt = SystemClock.elapsedRealtime()
        startFoyerHome()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        teardown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        teardown()
        super.onDestroy()
    }

    override fun onInterrupt() {}

    private fun teardown() {
        bindingsJob?.cancel()
        bindingsJob = null
        SystemBridge.detach(this)
        main.removeCallbacksAndMessages(null)
        pointer?.destroy()
        pointer = null
    }

    // ---------------------------------------------------------------- events

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                handleWindowChange(event)
                checkEditableLost()
                // The active window can update after the event (dialog closing, HOME): check again.
                main.postDelayed(::checkEditableLost, FOCUS_RECHECK_MS)
            }
            AccessibilityEvent.TYPE_VIEW_FOCUSED,
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> handleFocusOrText(event)
        }
    }

    private fun handleWindowChange(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (pkg !in STOCK_LAUNCHERS) return
        // Popups and dialogs report framework classes; only activities of the stock launcher count.
        val cls = event.className?.toString().orEmpty()
        if (cls.startsWith("android.") || cls.startsWith("androidx.")) return
        if (!FoyerGraph.configStore.config.value.homeTakeover) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastTakeoverAt < TAKEOVER_COOLDOWN_MS) return
        lastTakeoverAt = now
        startFoyerHome()
    }

    private fun startFoyerHome() {
        val component = homeComponent ?: resolveHome()?.also { homeComponent = it }
        if (component == null) {
            Log.w(TAG, "no home activity found for $packageName")
            return
        }
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .setComponent(component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        runCatching { startActivity(intent) }.onFailure { Log.w(TAG, "start home failed", it) }
    }

    private fun resolveHome(): ComponentName? {
        val pm = packageManager
        for (category in listOf(Intent.CATEGORY_HOME, Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
            val probe = Intent(Intent.ACTION_MAIN).addCategory(category).setPackage(packageName)
            val info = pm.resolveActivity(probe, 0)?.activityInfo ?: continue
            return ComponentName(info.packageName, info.name)
        }
        return null
    }

    private fun handleFocusOrText(event: AccessibilityEvent) {
        val source = event.source ?: return
        if (source.isEditable) {
            lastEditableNode = AccessibilityNodeInfo.obtain(source)
            emitFocus(describe(source))
        } else if (event.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED) {
            checkEditableLost()
        }
    }

    private fun describe(n: AccessibilityNodeInfo): InputFocus = InputFocus(
        editable = true,
        text = if (n.isShowingHintText) "" else n.text?.toString().orEmpty(),
        hint = n.hintText?.toString().orEmpty(),
        inputType = n.inputType,
    )

    /** Emits editable=false once, when the input focus left an editable field. */
    private fun checkEditableLost() {
        if (lastEmitted?.editable != true) return
        // Only the active window counts: a closing dialog can linger in [windows] with its field.
        val focused = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused == null || !focused.isEditable) {
            lastEditableNode = null
            emitFocus(InputFocus(editable = false))
        }
    }

    private fun emitFocus(f: InputFocus) {
        if (f == lastEmitted) return
        lastEmitted = f
        SystemBridge.focusEvents.tryEmit(f)
    }

    // ------------------------------------------------------------ text input

    private fun findInputFocus(): AccessibilityNodeInfo? {
        rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { return it }
        for (w in windows) {
            w.root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { return it }
        }
        return null
    }

    private fun editableTarget(): AccessibilityNodeInfo? {
        findInputFocus()?.takeIf { it.isEditable }?.let { return it }
        return lastEditableNode?.takeIf { it.refresh() && it.isEditable }
    }

    fun setText(text: String) = main.post {
        val node = editableTarget() ?: return@post
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) Log.w(TAG, "ACTION_SET_TEXT refused")
    }.let {}

    fun submit() = main.post {
        val node = editableTarget() ?: return@post
        val ok = node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        if (!ok) Log.w(TAG, "ACTION_IME_ENTER refused")
    }.let {}

    // ------------------------------------------------------------------ keys

    fun key(key: RemoteKey) = main.post { handleKey(key) }.let {}

    private fun handleKey(key: RemoteKey) {
        when (key) {
            RemoteKey.BACK -> performGlobalAction(GLOBAL_ACTION_BACK)
            RemoteKey.HOME -> performGlobalAction(GLOBAL_ACTION_HOME)
            RemoteKey.RECENTS -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            RemoteKey.SETTINGS -> runCatching {
                startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            RemoteKey.DPAD_UP, RemoteKey.DPAD_DOWN, RemoteKey.DPAD_LEFT, RemoteKey.DPAD_RIGHT -> moveFocus(key)
            RemoteKey.DPAD_CENTER -> activateFocus()
            RemoteKey.PLAY_PAUSE -> mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            RemoteKey.VOLUME_UP -> adjustVolume(AudioManager.ADJUST_RAISE)
            RemoteKey.VOLUME_DOWN -> adjustVolume(AudioManager.ADJUST_LOWER)
            RemoteKey.MUTE -> adjustVolume(AudioManager.ADJUST_TOGGLE_MUTE)
        }
    }

    private fun mediaKey(code: Int) {
        val am = getSystemService(AUDIO_SERVICE) as AudioManager
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    private fun adjustVolume(dir: Int) {
        val am = getSystemService(AUDIO_SERVICE) as AudioManager
        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI)
    }

    private fun moveFocus(key: RemoteKey) {
        val direction = NodeSearch.direction(key) ?: return
        val root = rootInActiveWindow ?: return
        val current = NodeSearch.currentFocus(root)
        val target = if (current != null) {
            current.focusSearch(direction)?.takeIf { it != current } ?: NodeSearch.geometric(root, current, direction)
        } else {
            NodeSearch.collectFocusable(root).firstOrNull()
        }
        if (target == null) return
        if (!target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)) {
            target.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)
        }
    }

    private fun activateFocus() {
        val root = rootInActiveWindow ?: return
        val node = NodeSearch.currentFocus(root) ?: return
        (NodeSearch.clickable(node) ?: node).performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    // ------------------------------------------------------------ key bindings

    /** Key filtering is on only while bindings exist, so unbound remotes never wait for Foyer. */
    private fun applyKeyBindings(list: List<KeyBinding>, capturing: Boolean) {
        keyBindings = list.filter { !it.isEmpty && KeyBindings.canBind(it.keyCode) }.associateBy { it.keyCode }
        val info = serviceInfo ?: return
        val flag = AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        val want = keyBindings.isNotEmpty() || capturing
        if (want != (info.flags and flag != 0)) {
            info.flags = if (want) info.flags or flag else info.flags and flag.inv()
            serviceInfo = info
        }
        Log.i(TAG, "key bindings: ${keyBindings.keys.joinToString { KeyEvent.keyCodeToString(it) }}")
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        // Learning: take the key before the system acts on it, including its key-up.
        if (code == swallowUpOf && event.action == KeyEvent.ACTION_UP) { swallowUpOf = -1; return true }
        if (KeyCapture.active.value) {
            if (!KeyBindings.canBind(code)) return false
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                swallowUpOf = code
                KeyCapture.report(code)
            }
            return true
        }
        val binding = keyBindings[code] ?: return false
        when (event.action) {
            KeyEvent.ACTION_DOWN -> gesture.onDown(binding, event.repeatCount)
            KeyEvent.ACTION_UP -> gesture.onUp(binding)
        }
        return true
    }

    private fun launchApp(packageName: String) {
        val pm = packageManager
        val intent = pm.getLeanbackLaunchIntentForPackage(packageName) ?: pm.getLaunchIntentForPackage(packageName)
        if (intent == null) {
            Log.w(TAG, "no launch intent for $packageName")
            return
        }
        runCatching { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onSuccess { Log.i(TAG, "key opened $packageName") }
            .onFailure { Log.w(TAG, "key launch failed for $packageName", it) }
    }

    // --------------------------------------------------------------- pointer

    fun movePointer(dx: Float, dy: Float) = main.post { pointer?.move(dx * POINTER_GAIN, dy * POINTER_GAIN) }.let {}

    fun tap(long: Boolean) = main.post {
        val p = pointer ?: return@post
        p.show()
        val (x, y) = p.position
        val path = Path().apply { moveTo(x, y) }
        val duration = if (long) ViewConfiguration.getLongPressTimeout() + 250L else 50L
        dispatch(path, duration)
    }.let {}

    fun scroll(dx: Float, dy: Float) = main.post {
        scrollDx += dx
        scrollDy += dy
        if (!scrollPending) {
            scrollPending = true
            main.postDelayed(::flushScroll, SCROLL_BATCH_MS)
        }
    }.let {}

    private fun flushScroll() {
        if (gestureBusy) { main.postDelayed(::flushScroll, SCROLL_BATCH_MS); return }
        scrollPending = false
        val p = pointer ?: return
        val dx = scrollDx * SCROLL_GAIN
        val dy = scrollDy * SCROLL_GAIN
        scrollDx = 0f
        scrollDy = 0f
        if (abs(dx) < MIN_SWIPE_PX && abs(dy) < MIN_SWIPE_PX) return
        p.show()
        val (x, y) = p.position
        val bounds = resources.displayMetrics
        // Protocol: positive dy = reveal content further down, like a mouse wheel.
        // A touch swipe does that by moving the finger the opposite way.
        val ex = (x - dx).coerceIn(1f, (bounds.widthPixels - 1).toFloat())
        val ey = (y - dy).coerceIn(1f, (bounds.heightPixels - 1).toFloat())
        val path = Path().apply { moveTo(x, y); lineTo(ex, ey) }
        dispatch(path, SWIPE_MS)
    }

    private fun dispatch(path: Path, durationMs: Long) {
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs))
            .build()
        gestureBusy = true
        val accepted = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(g: GestureDescription?) { gestureBusy = false }
            override fun onCancelled(g: GestureDescription?) { gestureBusy = false }
        }, main)
        if (!accepted) gestureBusy = false
    }

    companion object {
        private const val TAG = "FoyerA11y"
        private const val TAKEOVER_COOLDOWN_MS = 800L
        private const val POINTER_GAIN = 1.8f
        private const val SCROLL_GAIN = 3f
        private const val SCROLL_BATCH_MS = 60L
        private const val FOCUS_RECHECK_MS = 400L
        private const val CONNECT_CHECK_MS = 800L
        private const val SWIPE_MS = 160L
        private const val MIN_SWIPE_PX = 12f

        /** Packages whose activities count as "stock launcher". */
        val STOCK_LAUNCHERS = setOf(
            "com.google.android.tvlauncher",
            "com.google.android.apps.tv.launcherx",
            "com.nvidia.shield.launcher",
        )
    }
}

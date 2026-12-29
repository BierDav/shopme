package at.quickme.shopme.keyboard

import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import at.quickme.shopme.ShoppingListState
import at.quickme.shopme.storage.EntryRecord
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Uses the list like an impatient person and watches every frame, with the real keyboard of the device.
 *
 * `-e runs 50` changes how often, and `-e seed 7` repeats run 7 alone.
 */
class KeyboardFuzzDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val automation = instrumentation.uiAutomation
    private var keyboardHeight = 0f

    @Test
    fun keyboardAndListMoveCalmly() {
        val arguments = InstrumentationRegistry.getArguments()
        val seed = arguments.getString("seed")?.toInt()
        val seeds = seed?.let { it..it } ?: (0 until (arguments.getString("runs")?.toInt() ?: 20))
        val counts = sortedMapOf<String, Int>()
        val failures = ArrayList<String>()
        ActivityScenario.launch(ListActivity::class.java).use { scenario ->
            lateinit var activity: ListActivity
            scenario.onActivity { activity = it }
            SystemClock.sleep(1300)
            for (run in seeds) {
                val problems = run(activity, run, verbose = seed != null)
                problems.forEach { counts.merge(it.kind, 1, Int::plus) }
                if (problems.isNotEmpty()) failures += "seed $run\n" + problems.joinToString("\n") { "  $it" }
                Log.i(TAG, "seed $run: ${problems.size} problems")
            }
        }
        failures.forEach { report -> report.lines().forEach { Log.w(TAG, it) } }
        Log.w(TAG, "TOTAL $counts in ${seeds.count()} runs")
        assertTrue(failures.isEmpty(), "$counts\n" + failures.joinToString("\n"))
    }

    @Test
    fun onlyPullingTheListDownHidesTheKeyboard() {
        ActivityScenario.launch(ListActivity::class.java).use { scenario ->
            lateinit var activity: ListActivity
            scenario.onActivity { activity = it }
            SystemClock.sleep(1300)
            val px = activity.resources.displayMetrics.density
            val records = List(40) { EntryRecord(it + 1L, if (it == 0) EntryRecord.GROUP else EntryRecord.ITEM, "Entry $it", "a${it + 1000}n") }
            val topBar = show(activity, ShoppingListState().apply { merge(records, emptyMap()) }, px)
            fun after(action: Action): Frame {
                perform(activity, action, topBar, px)
                SystemClock.sleep(1500)
                lateinit var frame: Frame
                instrumentation.runOnMainSync { frame = activity.frames.last() }
                return frame
            }
            assertTrue(after(Action.TapText(3)).keyboardOpen, "The keyboard should open")
            val further = after(Action.Scroll(distance = -0.5f, millis = 400, holdMillis = 0, andBack = 0f))
            assertTrue(further.keyboardOpen && further.focused != null, "Scrolling further down should keep the keyboard")
            val pulled = after(Action.Scroll(distance = 0.55f, millis = 400, holdMillis = 0, andBack = 0f))
            assertTrue(!pulled.keyboardOpen && pulled.focused == null, "Pulling the list down should hide the keyboard")
        }
    }

    /** Returns the lower edge of the title. */
    private fun show(activity: ListActivity, list: ShoppingListState, px: Float): Float {
        instrumentation.runOnMainSync {
            activity.state = list
            activity.frames.clear()
            activity.action = 0
        }
        val deadline = SystemClock.uptimeMillis() + 5000
        while (activity.frames.isEmpty()) {
            check(SystemClock.uptimeMillis() < deadline) { "The list does not show. Is the screen on?" }
            SystemClock.sleep(50)
        }
        SystemClock.sleep(400)
        var topBar = 0f
        instrumentation.runOnMainSync {
            topBar = ViewCompat.getRootWindowInsets(activity.window.decorView)!!.getInsets(WindowInsetsCompat.Type.systemBars()).top + 48 * px
        }
        return topBar
    }

    private fun run(activity: ListActivity, seed: Int, verbose: Boolean): List<Problem> {
        val random = Random(seed)
        val list = randomList(random)
        val steps = randomSteps(random, 14)
        val px = activity.resources.displayMetrics.density
        val topBar = show(activity, list, px)
        for ((index, step) in steps.withIndex()) {
            if (verbose) Log.i(TAG, "${SystemClock.uptimeMillis()} action ${index + 1}: $step")
            activity.action = index + 1
            perform(activity, step.action, topBar, px)
            SystemClock.sleep(step.pauseMillis.toLong())
        }
        SystemClock.sleep(1300)
        lateinit var frames: List<Frame>
        // A field without a keyboard has a moment to notice.
        instrumentation.runOnMainSync { frames = activity.frames.toList() }
        if (frames.last().focused != null && !frames.last().keyboardOpen) SystemClock.sleep(3500)
        instrumentation.runOnMainSync {
            // A last frame, also if nothing moved for a while.
            activity.window.decorView.invalidate()
        }
        SystemClock.sleep(100)
        instrumentation.runOnMainSync { frames = activity.frames.toList() }
        val problems = findProblems(frames, steps, px, topBar)
        if (verbose) {
            Log.i(TAG, list.describe())
            for (f in frames) {
                val rows = f.rows.entries.sortedBy { it.value.top }.take(4).joinToString { "${it.key % 1000}:${it.value.top.toInt()}" }
                Log.d(TAG, "${f.millis} a${f.action} ${if (f.fingerDown) "finger" else ""} kb=${f.keyboardTop.toInt()} focus=${f.focused} ${f.focused?.let(f.rows::get)} | $rows")
            }
        }
        // Leave no keyboard for the next run.
        instrumentation.runOnMainSync {
            activity.currentFocus?.clearFocus()
            activity.state = ShoppingListState()
        }
        SystemClock.sleep(700)
        return problems
    }

    private fun perform(activity: ListActivity, action: Action, topBar: Float, px: Float) {
        lateinit var frame: Frame
        instrumentation.runOnMainSync { frame = activity.frames.last() }
        val width = activity.resources.displayMetrics.widthPixels
        val rows = frame.rows.values.filter { it.top >= topBar && it.bottom <= frame.keyboardTop - 24 * px }.sortedBy { it.top }
        fun row(index: Int) = rows.getOrNull(index % maxOf(rows.size, 1))
        fun tapRow(index: Int, x: Float) = row(index)?.let { tap(activity, x, it.top + 24 * px) }
        when (action) {
            is Action.TapText -> tapRow(action.row, 64 * px)
            is Action.TapCheckbox -> tapRow(action.row, 32 * px)
            is Action.TapRow -> tapRow(action.row, width - 80 * px)
            Action.TapBelowList -> {
                val y = (rows.lastOrNull()?.bottom ?: topBar) + 12 * px
                if (y < frame.keyboardTop - 24 * px) tap(activity, 100 * px, y)
            }
            is Action.Type -> repeat(action.letters) { tapKey(activity, frame, x = 0.14f + it * 0.2f, y = 0.39f) }
            Action.Enter -> tapKey(activity, frame, x = 0.92f, y = 0.74f)
            Action.Back -> press(KeyEvent.KEYCODE_BACK)
            is Action.Scroll -> {
                val height = frame.keyboardTop - topBar
                val distance = action.distance * height
                val from = if (distance > 0) topBar + 60 * px else frame.keyboardTop - 60 * px
                drag(activity, 220 * px, from, distance, action.millis, action.holdMillis, action.andBack, holdFirst = 0)
            }
            is Action.Reorder -> row(action.row)?.let {
                val distance = action.distance * (frame.keyboardTop - topBar)
                drag(activity, width - 32 * px, it.top + 24 * px, distance, 400, 100, 0f, holdFirst = 60)
            }
        }
    }

    /** Key events would count as a hardware keyboard, and hide the one on the screen. So this knows where Gboard has its keys. */
    private fun tapKey(activity: ListActivity, frame: Frame, x: Float, y: Float) {
        keyboardHeight = maxOf(keyboardHeight, frame.windowHeight - frame.keyboardTop)
        if (frame.windowHeight - frame.keyboardTop < keyboardHeight || keyboardHeight == 0f) return
        tap(activity, x * activity.resources.displayMetrics.widthPixels, frame.keyboardTop + y * keyboardHeight)
    }

    private fun press(code: Int) {
        val now = SystemClock.uptimeMillis()
        automation.injectInputEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0), true)
        automation.injectInputEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0), true)
    }

    private fun tap(activity: ListActivity, x: Float, y: Float) =
        drag(activity, x, y, 0f, millis = 0, holdMillis = 0, andBack = 0f, holdFirst = 40)

    private fun drag(
        activity: ListActivity, x: Float, from: Float, distance: Float,
        millis: Int, holdMillis: Int, andBack: Float, holdFirst: Int,
    ) {
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, y: Float) {
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            automation.injectInputEvent(event, false)
            event.recycle()
        }
        fun move(a: Float, b: Float, duration: Int) {
            val began = SystemClock.uptimeMillis()
            do {
                SystemClock.sleep(8)
                val part = ((SystemClock.uptimeMillis() - began).toFloat() / duration).coerceAtMost(1f)
                send(MotionEvent.ACTION_MOVE, a + (b - a) * part)
            } while (part < 1f)
        }
        activity.fingerDown = distance != 0f
        send(MotionEvent.ACTION_DOWN, from)
        SystemClock.sleep(holdFirst.toLong())
        var y = from
        if (millis > 0) { move(from, from + distance, millis); y += distance }
        SystemClock.sleep(holdMillis.toLong())
        if (andBack > 0) { move(y, y - distance * andBack, millis); y -= distance * andBack }
        send(MotionEvent.ACTION_UP, y)
        SystemClock.sleep(16)
        activity.fingerDown = false
    }
}

private const val TAG = "KeyboardFuzz"

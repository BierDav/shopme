package at.quickme.shopme.keyboard

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import at.quickme.shopme.ShopmeTheme
import at.quickme.shopme.ShoppingList
import at.quickme.shopme.ShoppingListState
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.awaitCancellation

private const val HEIGHT = 800f
private const val KEYBOARD = 320f
private const val TOP_BAR = 48f

/**
 * Uses the list like an impatient person and watches every frame, with a simulated keyboard: hundreds of runs in
 * seconds. `KeyboardFuzzDeviceTest` does the same with a real one.
 *
 * `-Dfuzz.runs=5000` changes how often, and `-Dfuzz.seed=7,9` repeats these runs and prints their frames.
 */
@OptIn(ExperimentalTestApi::class)
abstract class KeyboardFuzz(private val part: Int) {
    @Test
    fun keyboardAndListMoveCalmly() {
        val chosen = System.getProperty("fuzz.seed")?.split(",")?.map { it.toInt() }
        val seeds = (chosen ?: (0 until Integer.getInteger("fuzz.runs", 100))).filter { it % 4 == part }
        val failures = seeds.mapNotNull { run ->
            val problems = run(run, verbose = chosen != null)
            if (problems.isEmpty()) null else run to problems
        }
        val counts = failures.flatMap { it.second }.groupingBy { it.kind }.eachCount()
        assertTrue(
            failures.isEmpty(),
            "$counts in ${failures.size} of ${seeds.size} runs\n" +
                failures.take(8).joinToString("\n") { (run, problems) -> "seed $run\n" + problems.joinToString("\n") { "  $it" } },
        )
    }

    private fun run(seed: Int, verbose: Boolean): List<Problem> {
        val random = Random(seed)
        val list = randomList(random)
        val steps = randomSteps(random, 20)
        val frames = ArrayList<Frame>()
        runSkikoComposeUiTest(Size(400f, HEIGHT), Density(1f)) {
            Person(this, list, steps, SimulatedKeyboard(random), frames, newInsets = seed % 8 >= 4).act()
        }
        if (verbose) {
            println("seed $seed: " + list.describe())
            steps.forEachIndexed { index, step -> println("action ${index + 1}: $step") }
            for (f in frames) println("${f.millis} a${f.action} ${if (f.fingerDown) "finger " else ""}kb=${f.keyboardTop.toInt()} focus=${f.focused} ${f.focused?.let(f.rows::get)} | " +
                f.rows.entries.sortedBy { it.value.top }.take(4).joinToString { "${it.key % 1000}:${it.value.top.toInt()}" })
        }
        return findProblems(frames, steps, px = 1f, topBar = TOP_BAR)
    }
}

// Gradle runs classes at the same time.
class KeyboardFuzz1Test : KeyboardFuzz(0)
class KeyboardFuzz2Test : KeyboardFuzz(1)
class KeyboardFuzz3Test : KeyboardFuzz(2)
class KeyboardFuzz4Test : KeyboardFuzz(3)

/** Opens a little after a field asks for it, and closes when none does. Like on a phone, at most one frame late. */
internal class SimulatedKeyboard(private val random: Random) {
    var height by mutableFloatStateOf(0f)
        private set
    /** How many fields want to be typed into: two for a moment, when one hands over to the next. */
    var sessions = 0
    /** The person closed it, until a field asks again. */
    private var closed = false
    private var opening = false
    private var framesUntilTurn = 0
    private var from = 0f
    private var progress = 1f

    fun requested() { closed = false }
    fun close() { closed = true }

    val insets = object : WindowInsets {
        override fun getTop(density: Density) = 0
        override fun getLeft(density: Density, layoutDirection: LayoutDirection) = 0
        override fun getRight(density: Density, layoutDirection: LayoutDirection) = 0
        override fun getBottom(density: Density) = height.roundToInt()
    }

    fun nextFrame() {
        val open = sessions > 0 && !closed
        if (open != opening) {
            if (framesUntilTurn == 0) framesUntilTurn = random.nextInt(1, 20)
            if (--framesUntilTurn == 0) {
                opening = open
                from = height
                progress = 0f
            }
        } else {
            framesUntilTurn = 0
        }
        if (progress < 1f) {
            progress = (progress + 16f / 285f).coerceAtMost(1f)
            val eased = 1 - (1 - progress) * (1 - progress) * (1 - progress)
            height = from + ((if (opening) KEYBOARD else 0f) - from) * eased
        }
    }
}

@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
internal class Person(
    private val test: SkikoComposeUiTest,
    private val list: ShoppingListState,
    private val steps: List<Step>,
    private val keyboard: SimulatedKeyboard,
    private val frames: MutableList<Frame>,
    /** Whether every change of the keyboard comes with new insets as on iOS, or changes them as on Android. */
    private val newInsets: Boolean,
) {
    private var fingerDown = false
    private var action = 0
    /** Handles for selected text come as further roots. */
    private val root get() = test.onAllNodes(isRoot(), useUnmergedTree = true)[0]

    fun act() {
        open()
        for ((index, step) in steps.withIndex()) {
            action = index + 1
            perform(step.action)
            pause(step.pauseMillis)
        }
        pause(4500)
    }

    fun open() {
        test.mainClock.autoAdvance = false
        test.setContent {
            InterceptPlatformTextInput({ _, _ ->
                keyboard.sessions++
                keyboard.requested()
                try { awaitCancellation() } finally { keyboard.sessions-- }
            }) {
                ShopmeTheme(dark = false) {
                    Surface(Modifier.fillMaxSize()) {
                        ShoppingList(list, topBarHeight = TOP_BAR.dp, ime = if (newInsets) WindowInsets(bottom = keyboard.height.roundToInt()) else keyboard.insets, hardwareKeyboard = false)
                    }
                }
            }
        }
        pause(300)
    }

    private fun frame() {
        keyboard.nextFrame()
        test.mainClock.advanceTimeByFrame()
        val (rows, focused) = root.fetchSemanticsNode().rows(list)
        check(rows.isNotEmpty()) { "No row found" }
        frames += Frame(test.mainClock.currentTime, HEIGHT - keyboard.height, HEIGHT, rows, list.rows.size, focused, fingerDown, action)
    }

    fun pause(millis: Int) = repeat(millis / 16) { frame() }

    fun perform(action: Action) {
        val now = frames.last()
        val rows = now.rows.values.filter { it.top >= TOP_BAR && it.bottom <= now.keyboardTop - 24 }.sortedBy { it.top }
        fun row(index: Int) = rows.getOrNull(index % maxOf(rows.size, 1))
        fun tapRow(index: Int, x: Float) = row(index)?.let { tap(x, it.top + 24) }
        when (action) {
            is Action.TapText -> tapRow(action.row, 64f)
            is Action.TapCheckbox -> tapRow(action.row, 32f)
            is Action.TapRow -> tapRow(action.row, 320f)
            Action.TapBelowList -> ((rows.lastOrNull()?.bottom ?: TOP_BAR) + 12).let { if (it < now.keyboardTop - 24) tap(100f, it) }
            is Action.Type -> focusedEntry()?.let { entry ->
                repeat(action.letters) {
                    entry.text.edit { append("x") }
                    pause(48)
                }
            }
            Action.Enter -> focusedEntry()?.let { list.focusNext(it) }
            Action.Back -> keyboard.close()
            is Action.Scroll -> {
                val distance = action.distance * (now.keyboardTop - TOP_BAR)
                val from = if (distance > 0) TOP_BAR + 60 else now.keyboardTop - 60
                drag(220f, from, distance, action.millis, action.holdMillis, action.andBack, holdFirst = 0)
            }
            is Action.Reorder -> row(action.row)?.let {
                drag(368f, it.top + 24, action.distance * (now.keyboardTop - TOP_BAR), 400, 100, 0f, holdFirst = 64)
            }
        }
    }

    /** Faster than [Action.Scroll], which takes a frame for every step. */
    fun flick(distance: Float) {
        root.performTouchInput { swipe(Offset(220f, 420f), Offset(220f, 420f + distance), durationMillis = 40) }
        frame()
    }

    fun turnWheel(pixels: Float) {
        root.performMouseInput {
            moveTo(Offset(220f, 200f))
            scroll(pixels)
        }
        pause(500)
    }

    private fun focusedEntry() = frames.last().focused?.let { id -> list.rows.firstOrNull { it.key == id }?.entry }

    private fun tap(x: Float, y: Float) {
        root.performTouchInput { down(Offset(x, y)) }
        pause(48)
        root.performTouchInput { up() }
        frame()
    }

    private fun drag(x: Float, from: Float, distance: Float, millis: Int, holdMillis: Int, andBack: Float, holdFirst: Int) {
        fun move(a: Float, b: Float) {
            val count = millis / 16
            for (i in 1..count) {
                root.performTouchInput { moveTo(Offset(x, a + (b - a) * i / count)) }
                frame()
            }
        }
        fingerDown = true
        root.performTouchInput { down(Offset(x, from)) }
        pause(holdFirst)
        move(from, from + distance)
        pause(holdMillis)
        if (andBack > 0) move(from + distance, from + distance * (1 - andBack))
        root.performTouchInput { up() }
        fingerDown = false
        frame()
    }
}

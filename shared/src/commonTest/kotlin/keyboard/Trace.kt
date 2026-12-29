package at.quickme.shopme.keyboard

import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import at.quickme.shopme.ShoppingListState
import at.quickme.shopme.rowTag
import kotlin.math.abs

/** A row as it was drawn. */
data class RowBox(val top: Float, val height: Float) {
    val bottom get() = top + height
}

/** What one frame showed. All lengths are in pixels, from the top of the window. */
class Frame(
    val millis: Long,
    val keyboardTop: Float,
    val windowHeight: Float,
    /** Those that are on the screen. */
    val rows: Map<Long, RowBox>,
    /** How many there are in the list. */
    val rowCount: Int,
    val focused: Long?,
    val fingerDown: Boolean,
    /** Counts what the person did so far. */
    val action: Int,
) {
    val keyboardOpen get() = keyboardTop < windowHeight
}

/** Finds the rows of [state] below this node. */
fun SemanticsNode.rows(state: ShoppingListState): Pair<Map<Long, RowBox>, Long?> {
    val ids = state.rows.associate { rowTag(it.key) to it.key }
    val rows = HashMap<Long, RowBox>()
    var focused: Long? = null
    fun visit(node: SemanticsNode, row: Long?) {
        val id = node.config.getOrNull(SemanticsProperties.TestTag)?.let(ids::get) ?: row
        // Rows that are composed ahead of time have no place yet.
        if (id != null && id !in rows && node.layoutInfo.isPlaced) rows[id] = RowBox(node.positionInRoot.y, node.size.height.toFloat())
        // With a mouse, a checkbox gets the focus as well.
        val editing = SemanticsProperties.EditableText in node.config && node.config.getOrNull(SemanticsProperties.Focused) == true
        if (editing && id != null) focused = id
        node.children.forEach { visit(it, id) }
    }
    visit(this, null)
    return rows to focused
}

/** Where a row is going. It may turn around once after everything that the person does, [turnedIn] is the last time. */
private class Motion(var length: Float = 0f, var before: Float = 0f, var lastAt: Long = 0, var turnedIn: Any? = null)

data class Problem(val kind: String, val millis: Long, val action: Int, val detail: String) {
    override fun toString() = "$kind at $millis ms, after action $action: $detail"
}

/**
 * What a person would call flickering or annoying. [steps] is what they did, [px] is the size of one dp, [topBar] the lower edge of what covers
 * the top of the list.
 */
fun findProblems(frames: List<Frame>, steps: List<Step>, px: Float, topBar: Float): List<Problem> = buildList {
    fun report(kind: String, frame: Frame, detail: String) {
        // One report for a run of bad frames.
        if (none { it.kind == kind && it.action == frame.action }) add(Problem(kind, frame.millis, frame.action, detail))
    }

    var fingerUpAt = Long.MIN_VALUE / 2
    var changedAt = 0L
    var actionAt = 0L
    var rowsChangedAt = Long.MIN_VALUE / 2
    var keyboardMovedAt = Long.MIN_VALUE / 2
    var keyboardDirection = 0
    // How often the actions may turn around a keyboard that still moves.
    var turns = 0
    var typedAt = Long.MIN_VALUE / 2
    var focusedAt = 0L
    var scrolledAt = Long.MIN_VALUE / 2
    val motions = HashMap<Long, Motion>()

    for ((before, now) in frames.zipWithNext()) {
        val elapsed = (now.millis - before.millis).coerceAtLeast(1)
        val lastEffectAt = maxOf(actionAt, keyboardMovedAt, fingerUpAt)
        if (before.fingerDown || now.fingerDown) { fingerUpAt = now.millis; scrolledAt = now.millis }
        // Nobody stops editing right after starting.
        if (before.focused != null && now.focused == null && !now.fingerDown && now.action == before.action && focusedAt > actionAt) {
            report("FIELD LOST", now, "row ${before.focused}, ${now.millis - focusedAt} ms after it was tapped")
        }
        if (now.focused != before.focused) focusedAt = now.millis
        if (now.action != before.action) {
            if (now.millis - lastEffectAt < 700) {
                turns++
            } else {
                turns = 0
                keyboardDirection = 0
            }
            actionAt = now.millis
            if (steps.getOrNull(now.action - 1)?.action is Action.Type) typedAt = now.millis
        }
        if (now.rowCount != before.rowCount) rowsChangedAt = now.millis
        val free = !now.fingerDown && !before.fingerDown

        // The keyboard goes one way and stays there.
        val keyboard = before.keyboardTop - now.keyboardTop
        if (abs(keyboard) > px && free) {
            val direction = if (keyboard > 0) 1 else -1
            if (keyboardDirection == -direction && now.millis - keyboardMovedAt < 1000 && turns-- <= 0) {
                report("KEYBOARD BLINKS", now, "it turned around by itself")
            }
            keyboardDirection = direction
            keyboardMovedAt = now.millis
        }

        // Only pulling the list down hides the keyboard, scrolling further down does not.
        val scroll = steps.getOrNull(now.action - 1)?.action as? Action.Scroll
        if (keyboard < -px && now.fingerDown && turns == 0 && scroll != null && scroll.distance < 0 && scroll.andBack == 0f) {
            report("SCROLLING DOWN HIDES KEYBOARD", now, "by ${(-keyboard / px).toInt()} dp")
        }

        // The keyboard pushes the row up in front of it, and never slides over it.
        val old = before.rows[now.focused]
        val edited = now.rows[now.focused]
        if (old != null && edited != null && focusedAt < before.millis && scrolledAt < focusedAt && keyboard > px &&
            edited.bottom > now.keyboardTop + 2 * px && edited.bottom - now.keyboardTop > old.bottom - before.keyboardTop + 2 * px
        ) {
            report("KEYBOARD COVERS ROW", now, "row ${now.focused} by ${((edited.bottom - now.keyboardTop) / px).toInt()} dp while it opens")
        }

        var moved = false
        for ((id, box) in now.rows) {
            val old = before.rows[id] ?: continue
            val distance = box.top - old.top
            if (abs(distance) > 0.5f) moved = true
            // Nobody sees what happens behind the keyboard and the title.
            val seen = minOf(box.top, old.top) < now.keyboardTop && maxOf(box.bottom, old.bottom) > topBar
            if (!free || !seen || abs(distance) < 0.5f) continue
            // Nothing is so fast by itself. If the phone skips frames, the keyboard takes the row along.
            val flinging = now.millis - fingerUpAt < 1500
            val limit = 7 * px * maxOf(elapsed, 16) + abs(keyboard)
            if (!flinging && abs(distance) > limit) {
                report("ROW JUMPS", now, "row $id by ${(distance / px).toInt()} dp in $elapsed ms, keyboard by ${(keyboard / px).toInt()} dp")
            }
            // Back and forth, by more than the eye forgives.
            val motion = motions.getOrPut(id) { Motion() }
            if (motion.length * distance < 0) {
                val shook = abs(motion.length) >= 8 * px && now.millis - motion.lastAt < 300
                // Rows go along with a keyboard that turns around, which is checked above.
                val cause = listOf(now.action, now.millis - fingerUpAt < 400, now.focused, keyboardDirection)
                motion.before = if (shook && motion.turnedIn == cause) motion.length else 0f
                if (shook) motion.turnedIn = cause
                // Rows make room for one that is new or was dropped.
                if (now.millis - rowsChangedAt < 600 || steps.take(now.action).takeLast(3).any { it.action is Action.Reorder }) {
                    motion.before = 0f
                }
                motion.length = 0f
            }
            motion.length += distance
            motion.lastAt = now.millis
            if (motion.before != 0f && abs(motion.length) >= 8 * px) {
                report("ROW SHAKES", now, "row $id moved ${(motion.before / px).toInt()} dp, then ${(motion.length / px).toInt()} dp")
                motion.before = 0f
            }
        }
        if (moved || abs(keyboard) > 0.5f || now.focused != before.focused || now.fingerDown) changedAt = now.millis

        // Everything came to rest.
        if (now.millis - changedAt < 600 || now.millis - actionAt < 600) continue
        val focused = now.focused
        val box = now.rows[focused]
        when {
            focused == null && now.keyboardOpen -> report("KEYBOARD WITHOUT FIELD", now, "nothing to type into")
            focused != null && !now.keyboardOpen && now.millis - maxOf(changedAt, focusedAt) > 3000 -> report("FIELD WITHOUT KEYBOARD", now, "row $focused")
        }
        if (box != null && now.keyboardOpen && now.millis - fingerUpAt > 600) {
            if (box.bottom > now.keyboardTop + 1 && maxOf(focusedAt, typedAt) > scrolledAt) {
                report("ROW COVERED", now, "row $focused is ${((box.bottom - now.keyboardTop) / px).toInt()} dp under the keyboard")
            }
            if (box.top < topBar - 1 && maxOf(focusedAt, typedAt) > scrolledAt) {
                report("ROW COVERED", now, "row $focused is ${((topBar - box.top) / px).toInt()} dp under the title")
            }
        }
    }
}

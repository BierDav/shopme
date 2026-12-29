package at.quickme.shopme.keyboard

import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import at.quickme.shopme.ShopmeTheme
import at.quickme.shopme.ShoppingList
import at.quickme.shopme.ShoppingListState

/** Shows the list without a database, and writes down every frame. */
class ListActivity : ComponentActivity() {
    var state by mutableStateOf(ShoppingListState())
    val frames = ArrayList<Frame>()
    @Volatile var fingerDown = false
    @Volatile var action = 0
    private var ime: WindowInsets? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setTurnScreenOn(true)
            setShowWhenLocked(true)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Back may come right after the keyboard closed: stay.
        onBackPressedDispatcher.addCallback(this) {}
        setContent {
            val insets = WindowInsets.ime
            SideEffect { ime = insets }
            ShopmeTheme {
                Surface(Modifier.fillMaxSize()) { key(state) { ShoppingList(state, topBarHeight = 48.dp) } }
            }
        }
        // After the layout and before drawing: exactly what will be on the screen, together with the keyboard.
        window.decorView.viewTreeObserver.addOnDrawListener { record() }
    }

    private fun record() {
        val root = findRoot(window.decorView as ViewGroup) ?: return
        // Compose finishes its layout only while it draws, which comes next.
        root.measureAndLayoutForTest()
        val (rows, focused) = root.semanticsOwner.unmergedRootSemanticsNode.rows(state)
        val height = window.decorView.height.toFloat()
        val keyboard = ime?.getBottom(Density(this)) ?: 0
        frames += Frame(SystemClock.uptimeMillis(), height - keyboard, height, rows, state.rows.size, focused, fingerDown, action)
    }

    private fun findRoot(group: ViewGroup): RootForTest? {
        if (group is RootForTest) return group
        for (i in 0 until group.childCount) (group.getChildAt(i) as? ViewGroup)?.let(::findRoot)?.let { return it }
        return null
    }
}

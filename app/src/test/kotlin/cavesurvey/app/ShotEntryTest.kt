package cavesurvey.app

import android.text.InputType
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasSetTextAction
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Typing a shot in: the inclination is a signed number whose keyboard offers a minus key.
 * The dialog's pictures are in ScreenPictureTest.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [28])
class ShotEntryTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun numbersAreReadWithEitherMinusOrComma() {
        assertEquals(-12.5, parseNumber("-12.5")!!, 0.0)
        assertEquals(-12.5, parseNumber("−12,5")!!, 0.0)
        assertEquals(8.0, parseNumber(" 8 ")!!, 0.0)
        assertNull(parseNumber("down"))
        assertNull(parseNumber(""))
    }

    @Test
    fun theSignedFlagIsAddedToNumberKeyboardsOnly() {
        val number = EditorInfo().apply { inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL }
        addSignedFlag(number)
        assertTrue((number.inputType and InputType.TYPE_NUMBER_FLAG_SIGNED) != 0)
        assertTrue((number.inputType and InputType.TYPE_NUMBER_FLAG_DECIMAL) != 0)
        val text = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }
        addSignedFlag(text)
        assertEquals(InputType.TYPE_CLASS_TEXT, text.inputType)
    }

    /** What the inclination field tells the keyboard once it has focus: a signed decimal number. */
    @Test
    fun theInclinationKeyboardAsksForAMinusKey() {
        compose.setContent {
            var value by remember { mutableStateOf("") }
            FieldTheme { SignedNumberField("Inclination °", value, { value = it }, Modifier.fillMaxWidth()) }
        }
        compose.onNode(hasSetTextAction()).performClick()
        compose.waitForIdle()
        val content = compose.runOnIdle { compose.activity.findViewById<ViewGroup>(android.R.id.content) }
        val info = EditorInfo()
        val connection = compose.runOnIdle { composeView(content)!!.onCreateInputConnection(info) }
        assertNotNull("the field started no keyboard session", connection)
        assertEquals(InputType.TYPE_CLASS_NUMBER, info.inputType and InputType.TYPE_MASK_CLASS)
        assertTrue("no minus key asked for", (info.inputType and InputType.TYPE_NUMBER_FLAG_SIGNED) != 0)
        assertTrue((info.inputType and InputType.TYPE_NUMBER_FLAG_DECIMAL) != 0)
    }

    private fun composeView(group: ViewGroup): android.view.View? {
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (child.javaClass.name == "androidx.compose.ui.platform.AndroidComposeView") return child
            if (child is ViewGroup) composeView(child)?.let { return it }
        }
        return null
    }
}

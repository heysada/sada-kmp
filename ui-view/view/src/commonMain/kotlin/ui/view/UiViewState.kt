package ui.view

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * What the person did in one view, kept on the device: each field's value, which they touched,
 * what is wrong, "Other…" words, each stepper's page, what was copied, and the answer on its way.
 * A view drawn again with the same id (a new version of its message) keeps it.
 */
@Stable
public class UiViewState(view: ViewNode?) {
    internal val values = mutableStateMapOf<String, Raw>()
    internal val touched = mutableStateListOf<String>()
    internal val errors = mutableStateMapOf<String, String>()
    internal val others = mutableStateMapOf<String, String>()
    internal val otherOpen = mutableStateListOf<String>()
    internal val steps = mutableStateMapOf<String, Int>()
    internal val copied = mutableStateListOf<String>()

    /** A dismiss was pressed: the view hides itself; a host that holds it in a sheet closes it. */
    public var dismissed: Boolean by mutableStateOf(false)
        internal set

    /** The control last pressed to answer: it shows the answer is on its way. */
    internal var sent by mutableStateOf<String?>(null)

    /** An answer went and the host hasn't said it's done (busy on, then off): no second one. */
    internal var held: Boolean = false

    /** The stepper whose first control takes the focus after a move. */
    internal var moved by mutableStateOf<String?>(null)

    init {
        if (view != null) for (f in fieldsIn(view)) values[f.fieldName] = initial(f)
    }

    /** The host says the last answer didn't go (it refused it, or it failed at once): the controls answer again. */
    public fun release() {
        held = false
        sent = null
    }

    /** The values held now, by field name, as they would be sent. */
    public fun value(name: String): Raw? = values[name]

    internal fun set(name: String, value: Raw) {
        values[name] = value
        if (name !in touched) touched += name
        errors.remove(name)
    }

    internal fun closeOther(name: String) {
        otherOpen.remove(name)
    }
}

package app.foyer.tv.home.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import app.foyer.protocol.model.AppInfo
import app.foyer.tv.core.ContentItem
import app.foyer.tv.home.data.HomeRow

/** What the hero shows. */
sealed interface HeroTarget {
    val id: String

    data class App(val app: AppInfo, val rowTitle: String) : HeroTarget {
        override val id get() = "app:" + app.packageName
    }

    data class Content(val item: ContentItem, val rowTitle: String) : HeroTarget {
        override val id get() = "content:" + item.id
    }
}

data class MoveTarget(val rowId: String, val packageName: String)

/** Row move mode: [configRowId] moves with Up/Down; [originalOrder] restores the order on Back. */
data class RowMove(val configRowId: String, val originalOrder: List<String>)

sealed interface MenuTarget {
    data class App(val app: AppInfo, val row: HomeRow) : MenuTarget
    data class Content(val item: ContentItem, val row: HomeRow) : MenuTarget
}

/** Home screen state that must survive recomposition and trips into settings. */
@Stable
class HomeState {
    var hero by mutableStateOf<HeroTarget?>(null)
    var moving by mutableStateOf<MoveTarget?>(null)
    var movingRow by mutableStateOf<RowMove?>(null)
    var menu by mutableStateOf<MenuTarget?>(null)

    /** Row id + item key of the last focused tile. */
    var focusedRowId by mutableStateOf<String?>(null)
    var focusedKey: String? = null

    val verticalScroll = ScrollState(0)
    private val rowStates = HashMap<String, LazyListState>()
    private val rowRequesters = HashMap<String, FocusRequester>()

    fun rowState(rowId: String): LazyListState = rowStates.getOrPut(rowId) { LazyListState() }
    fun rowRequester(rowId: String): FocusRequester = rowRequesters.getOrPut(rowId) { FocusRequester() }

    /** Incremented to ask the screen to go back to the first tile (Back / Home pressed). */
    var resetRequests by mutableStateOf(0)
        private set

    fun requestReset() {
        resetRequests++
    }
}

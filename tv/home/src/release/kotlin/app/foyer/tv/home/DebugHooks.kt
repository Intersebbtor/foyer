package app.foyer.tv.home

import android.content.Context
import app.foyer.tv.core.ContentRowsSource

/** Release build: no debug overrides. */
internal object DebugHooks {
    fun contentOverride(context: Context): ContentRowsSource? = null
}

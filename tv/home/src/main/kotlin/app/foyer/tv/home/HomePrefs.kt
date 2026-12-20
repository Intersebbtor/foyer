package app.foyer.tv.home

import android.content.Context

/**
 * UI-only flags that do not belong into the shared LauncherConfig.
 */
internal class HomePrefs(context: Context) {
    private val prefs = context.getSharedPreferences("foyer_home", Context.MODE_PRIVATE)

    var onboardingDone: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDING, false)
        set(value) = prefs.edit().putBoolean(KEY_ONBOARDING, value).apply()

    /** True once the v2 starter layout (favorites seeded, "Alle Apps" near the top) was applied. */
    var starterLayoutDone: Boolean
        get() = prefs.getBoolean(KEY_STARTER, false)
        set(value) = prefs.edit().putBoolean(KEY_STARTER, value).apply()

    private companion object {
        const val KEY_ONBOARDING = "onboarding_done"
        const val KEY_STARTER = "starter_layout_v2"
    }
}

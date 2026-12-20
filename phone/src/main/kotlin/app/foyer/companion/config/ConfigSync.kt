package app.foyer.companion.config

import app.foyer.protocol.ErrorCode
import app.foyer.protocol.LinkException
import app.foyer.protocol.model.LauncherConfig

/** Result of [commitEdit]: the stored config plus how many conflicts had to be resolved. */
data class CommitResult(val config: LauncherConfig, val conflicts: Int)

/**
 * Applies [edit] on top of [base] and stores it. If the TV reports a conflict (its revision moved),
 * reload the TV's config, apply the same [edit] again and retry. Edits are id based, so reapplying is safe.
 */
suspend fun commitEdit(
    base: LauncherConfig,
    edit: (LauncherConfig) -> LauncherConfig,
    load: suspend () -> LauncherConfig,
    store: suspend (LauncherConfig) -> LauncherConfig,
    maxConflicts: Int = 3,
): CommitResult {
    var current = base
    var conflicts = 0
    while (true) {
        try {
            return CommitResult(store(edit(current)), conflicts)
        } catch (e: LinkException) {
            if (e.code != ErrorCode.conflict || conflicts >= maxConflicts) throw e
            conflicts++
            current = load()
        }
    }
}

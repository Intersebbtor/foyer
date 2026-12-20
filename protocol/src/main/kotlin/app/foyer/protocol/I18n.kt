package app.foyer.protocol

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import java.util.Locale

/** UI language. SYSTEM follows the device: German if the device is German, else English. */
@Serializable
enum class AppLanguage { SYSTEM, DE, EN }

object I18n {
    private val _german = MutableStateFlow(systemGerman())
    /** Compose roots key on this, so a change redraws the whole UI at once. */
    val german: StateFlow<Boolean> = _german

    fun apply(language: AppLanguage) {
        _german.value = when (language) {
            AppLanguage.SYSTEM -> systemGerman()
            AppLanguage.DE -> true
            AppLanguage.EN -> false
        }
    }

    val locale: Locale get() = if (_german.value) Locale.GERMAN else Locale.ENGLISH

    private fun systemGerman() = Locale.getDefault().language == "de"
}

/** The text in the current UI language. Every user-facing text goes through here. */
fun tr(de: String, en: String): String = if (I18n.german.value) de else en

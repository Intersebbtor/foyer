package app.foyer.companion.config

import app.foyer.protocol.model.WallpaperThemes

/** Suggested search themes for the Wikimedia photo wallpaper (German terms work on Commons). */
object ThemeSuggestions {
    val ALL: List<String> = listOf(
        "Landschaft", "Berge", "Meer", "Strand", "Wald", "Herbst", "Winter", "Schnee", "Wüste", "Nordlicht",
        "Sternenhimmel", "Milchstraße", "Sonnenuntergang", "Sonnenaufgang", "Wolken", "Gewitter", "Nebel", "Seen",
        "Wasserfall", "Fjord", "Gletscher", "Vulkan", "Canyon", "Insel", "Tropen", "Alpen", "Dolomiten", "Island",
        "Norwegen", "Schottland", "Toskana", "Japan", "Städte bei Nacht", "Skyline", "Architektur", "Brücken",
        "Leuchttürme", "Burgen", "Kirchen", "Bibliotheken", "Tiere", "Vögel", "Pferde", "Wildtiere", "Unterwasser",
        "Korallenriff", "Blumen", "Lavendel", "Kirschblüte", "Makro", "Weltraum", "Mond", "Abstrakt",
        "Minimalistisch", "Schwarzweiß", "Luftbild", "Felder", "Weinberge", "Seen in den Alpen", "Herbstwald",
        "Frühling", "Sommer", "Sonnenblumen", "Mohnfeld", "Moor", "Küste", "Klippen", "Dünen", "Savanne",
        "Regenwald", "Bergsee", "Gipfel", "Hochgebirge", "Schlucht", "Höhle", "Fluss", "Bach", "Teich", "Wiese",
        "Regenbogen", "Morgenrot", "Dämmerung", "Mondlicht", "Eis", "Raureif", "Bergdorf", "Altstadt", "Hafen",
        "Windmühlen", "Schlösser", "Ruinen", "Eisenbahn", "Tunnel", "Sterne", "Polarlicht", "Eisberge",
        "Patagonien", "Neuseeland", "Kanada", "Bayern", "Schwarzwald", "Ostsee", "Nordsee", "Kroatien", "Griechenland",
    ).distinct()

    /** Suggestions containing [query] (case-insensitive), minus [exclude]. Blank query returns all. */
    fun filter(query: String, exclude: List<String> = emptyList()): List<String> {
        val q = query.trim()
        return ALL.filter { s ->
            WallpaperThemes.isValid(s) && s.contains(q, ignoreCase = true) && exclude.none { it.equals(s, ignoreCase = true) }
        }
    }
}

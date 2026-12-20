package app.foyer.companion.config

import app.foyer.protocol.tr

import app.foyer.protocol.model.WallpaperThemes

/** Suggested search themes for the Wikimedia photo wallpaper (German terms work on Commons). */
object ThemeSuggestions {
    val ALL: List<String> = listOf(
        tr("Landschaft", "Landscape"), tr("Berge", "Mountains"), tr("Meer", "Sea"), tr("Strand", "Beach"), tr("Wald", "Forest"), tr("Herbst", "Autumn"), "Winter", tr("Schnee", "Snow"), tr("Wüste", "Desert"), tr("Nordlicht", "Northern lights"),
        tr("Sternenhimmel", "Starry sky"), tr("Milchstraße", "Milky Way"), tr("Sonnenuntergang", "Sunset"), tr("Sonnenaufgang", "Sunrise"), tr("Wolken", "Clouds"), tr("Gewitter", "Thunderstorm"), tr("Nebel", "Fog"), tr("Seen", "Lakes"),
        tr("Wasserfall", "Waterfall"), "Fjord", tr("Gletscher", "Glacier"), tr("Vulkan", "Volcano"), "Canyon", tr("Insel", "Island"), tr("Tropen", "Tropics"), tr("Alpen", "Alps"), tr("Dolomiten", "Dolomites"), tr("Island", "Iceland"),
        tr("Norwegen", "Norway"), tr("Schottland", "Scotland"), tr("Toskana", "Tuscany"), "Japan", tr("Städte bei Nacht", "Cities at night"), "Skyline", tr("Architektur", "Architecture"), tr("Brücken", "Bridges"),
        tr("Leuchttürme", "Lighthouses"), tr("Burgen", "Castles"), tr("Kirchen", "Churches"), tr("Bibliotheken", "Libraries"), tr("Tiere", "Animals"), tr("Vögel", "Birds"), tr("Pferde", "Horses"), tr("Wildtiere", "Wildlife"), tr("Unterwasser", "Underwater"),
        tr("Korallenriff", "Coral reef"), tr("Blumen", "Flowers"), tr("Lavendel", "Lavender"), tr("Kirschblüte", "Cherry blossom"), tr("Makro", "Macro"), tr("Weltraum", "Space"), tr("Mond", "Moon"), tr("Abstrakt", "Abstract"),
        tr("Minimalistisch", "Minimalist"), tr("Schwarzweiß", "Black and white"), tr("Luftbild", "Aerial"), tr("Felder", "Fields"), tr("Weinberge", "Vineyards"), tr("Seen in den Alpen", "Alpine lakes"), tr("Herbstwald", "Autumn forest"),
        tr("Frühling", "Spring"), tr("Sommer", "Summer"), tr("Sonnenblumen", "Sunflowers"), tr("Mohnfeld", "Poppy field"), "Moor", tr("Küste", "Coast"), tr("Klippen", "Cliffs"), tr("Dünen", "Dunes"), tr("Savanne", "Savanna"),
        tr("Regenwald", "Rainforest"), tr("Bergsee", "Mountain lake"), tr("Gipfel", "Summit"), tr("Hochgebirge", "High mountains"), tr("Schlucht", "Gorge"), tr("Höhle", "Cave"), tr("Fluss", "River"), tr("Bach", "Stream"), tr("Teich", "Pond"), tr("Wiese", "Meadow"),
        tr("Regenbogen", "Rainbow"), tr("Morgenrot", "Dawn"), tr("Dämmerung", "Twilight"), tr("Mondlicht", "Moonlight"), tr("Eis", "Ice"), tr("Raureif", "Hoarfrost"), tr("Bergdorf", "Mountain village"), tr("Altstadt", "Old town"), tr("Hafen", "Harbor"),
        tr("Windmühlen", "Windmills"), tr("Schlösser", "Palaces"), tr("Ruinen", "Ruins"), tr("Eisenbahn", "Railway"), "Tunnel", tr("Sterne", "Stars"), tr("Polarlicht", "Aurora"), tr("Eisberge", "Icebergs"),
        tr("Patagonien", "Patagonia"), tr("Neuseeland", "New Zealand"), tr("Kanada", "Canada"), tr("Bayern", "Bavaria"), tr("Schwarzwald", "Black Forest"), tr("Ostsee", "Baltic Sea"), tr("Nordsee", "North Sea"), tr("Kroatien", "Croatia"), tr("Griechenland", "Greece"),
    ).distinct()

    /** Suggestions containing [query] (case-insensitive), minus [exclude]. Blank query returns all. */
    fun filter(query: String, exclude: List<String> = emptyList()): List<String> {
        val q = query.trim()
        return ALL.filter { s ->
            WallpaperThemes.isValid(s) && s.contains(q, ignoreCase = true) && exclude.none { it.equals(s, ignoreCase = true) }
        }
    }
}

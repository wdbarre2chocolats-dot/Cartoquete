package fr.cartoquete

/** Univers graphiques originaux, appliqués aux tuiles OpenStreetMap (OpenFreeMap). */
data class World(
    val name: String, val land: String, val water: String, val green: String,
    val building: String, val road: String, val casing: String, val route: String,
    val text: String, val departure: String, val arrival: String,
    val blocks: Boolean = false
) {
    fun styleJson(): String {
        fun fill(id: String, layer: String, color: String) =
            """{"id":"$id","type":"fill","source":"osm","source-layer":"$layer","paint":{"fill-color":"$color"}}"""
        fun line(id: String, color: String, w: Int) =
            """{"id":"$id","type":"line","source":"osm","source-layer":"transportation",
               "layout":{"line-cap":"${if (blocks) "square" else "round"}","line-join":"${if (blocks) "miter" else "round"}"},
               "paint":{"line-color":"$color","line-width":["interpolate",["exponential",1.5],["zoom"],10,${w / 6.0},18,${w * 2}]}}"""
        val layers = listOf(
            """{"id":"bg","type":"background","paint":{"background-color":"$land"}}""",
            fill("green", "landcover", green),
            fill("park", "park", green),
            fill("water", "water", water),
            line("casing", casing, 10),
            line("road", road, 7),
            if (blocks) """{"id":"building","type":"fill-extrusion","source":"osm","source-layer":"building",
               "paint":{"fill-extrusion-color":"$building","fill-extrusion-opacity":0.95,
               "fill-extrusion-height":["coalesce",["get","render_height"],6]}}"""
            else fill("building", "building", building),
            """{"id":"names","type":"symbol","source":"osm","source-layer":"transportation_name",
               "layout":{"symbol-placement":"line","text-field":["get","name"],"text-font":["Noto Sans Regular"],"text-size":13},
               "paint":{"text-color":"$text","text-halo-color":"$land","text-halo-width":2}}"""
        ).joinToString(",")
        return """{"version":8,
            "glyphs":"https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf",
            "sources":{"osm":{"type":"vector","url":"https://tiles.openfreemap.org/planet","attribution":"© OpenStreetMap, OpenMapTiles, OpenFreeMap"}},
            "layers":[$layers]}"""
    }
}

val WORLDS = listOf(
    World("Monde des blocs", "#6aa84f", "#3d6fd6", "#3f7d32", "#9a9a9a", "#b98a5a", "#5c3f26", "#ffd21f", "#1c1c1c",
        "Bloc après bloc, en route !", "Destination atteinte. Vous pouvez poser votre camp.", blocks = true),
    World("Royaume 8-bits", "#7ec850", "#3c7cfc", "#3fa03f", "#c84c0c", "#fcd8a8", "#503000", "#e40058", "#101010",
        "En avant, héros ! La quête commence.", "Victoire ! Destination atteinte."),
    World("Ville néon", "#0b0620", "#06304f", "#10302a", "#2a1458", "#3b2a78", "#ff2bd6", "#00f0ff", "#ffffff",
        "Système en ligne. On file dans la nuit.", "Trajet terminé. Belle course."),
    World("Frontière de l'Ouest", "#e3bd82", "#5f9ea0", "#a8a257", "#8b5a2b", "#f6e3bd", "#6b3e1d", "#b22222", "#3b1f0b",
        "En selle, partenaire !", "Nous voilà arrivés, partenaire.")
)

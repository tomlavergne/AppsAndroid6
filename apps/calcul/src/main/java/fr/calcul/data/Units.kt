package fr.calcul.data

import kotlin.math.PI

/** Unité : valeur en unité de base = valeur × [factor] + [offset]. */
data class Measure(val name: String, val symbol: String, val factor: Double, val offset: Double = 0.0) {
    fun toBase(v: Double) = v * factor + offset
    fun fromBase(b: Double) = (b - offset) / factor
}

data class Category(val name: String, val units: List<Measure>, val default: Int)

/** Unités du convertisseur, hors-ligne. Kotlin pur, testé sur JVM. */
object Units {
    fun convert(v: Double, from: Measure, to: Measure) = to.fromBase(from.toBase(v))

    val categories = listOf(
        Category("Longueur", listOf(
            Measure("Millimètre", "mm", 0.001), Measure("Centimètre", "cm", 0.01), Measure("Mètre", "m", 1.0),
            Measure("Kilomètre", "km", 1000.0), Measure("Pouce", "in", 0.0254), Measure("Pied", "ft", 0.3048),
            Measure("Yard", "yd", 0.9144), Measure("Mile", "mi", 1609.344), Measure("Mille marin", "M", 1852.0),
        ), 2),
        Category("Masse", listOf(
            Measure("Milligramme", "mg", 1e-6), Measure("Gramme", "g", 1e-3), Measure("Kilogramme", "kg", 1.0),
            Measure("Tonne", "t", 1000.0), Measure("Once", "oz", 0.028349523125), Measure("Livre", "lb", 0.45359237),
            Measure("Stone", "st", 6.35029318),
        ), 2),
        Category("Température", listOf(
            Measure("Celsius", "°C", 1.0, 273.15), Measure("Fahrenheit", "°F", 5.0 / 9, 273.15 - 32 * 5.0 / 9),
            Measure("Kelvin", "K", 1.0),
        ), 0),
        Category("Volume", listOf(
            Measure("Millilitre", "mL", 0.001), Measure("Centilitre", "cL", 0.01), Measure("Litre", "L", 1.0),
            Measure("Mètre cube", "m³", 1000.0), Measure("Cuillère à café", "c. à c.", 0.005),
            Measure("Cuillère à soupe", "c. à s.", 0.015), Measure("Tasse (US)", "cup", 0.2365882365),
            Measure("Once liquide (US)", "fl oz", 0.0295735295625), Measure("Gallon (US)", "gal", 3.785411784),
            Measure("Gallon (UK)", "gal UK", 4.54609),
        ), 2),
        Category("Surface", listOf(
            Measure("Centimètre carré", "cm²", 1e-4), Measure("Mètre carré", "m²", 1.0), Measure("Are", "a", 100.0),
            Measure("Hectare", "ha", 1e4), Measure("Kilomètre carré", "km²", 1e6), Measure("Pied carré", "ft²", 0.09290304),
            Measure("Acre", "ac", 4046.8564224),
        ), 1),
        Category("Vitesse", listOf(
            Measure("Mètre par seconde", "m/s", 1.0), Measure("Kilomètre par heure", "km/h", 1 / 3.6),
            Measure("Mile par heure", "mph", 0.44704), Measure("Nœud", "nd", 1852.0 / 3600), Measure("Pied par seconde", "ft/s", 0.3048),
        ), 1),
        Category("Temps", listOf(
            Measure("Milliseconde", "ms", 0.001), Measure("Seconde", "s", 1.0), Measure("Minute", "min", 60.0),
            Measure("Heure", "h", 3600.0), Measure("Jour", "j", 86400.0), Measure("Semaine", "sem.", 604800.0),
            Measure("Année (365,25 j)", "an", 31557600.0),
        ), 3),
        Category("Données", listOf(
            Measure("Bit", "bit", 0.125), Measure("Octet", "o", 1.0), Measure("Kilooctet", "ko", 1e3), Measure("Mégaoctet", "Mo", 1e6),
            Measure("Gigaoctet", "Go", 1e9), Measure("Téraoctet", "To", 1e12), Measure("Kibioctet", "Kio", 1024.0),
            Measure("Mébioctet", "Mio", 1048576.0), Measure("Gibioctet", "Gio", 1073741824.0),
        ), 3),
        Category("Pression", listOf(
            Measure("Pascal", "Pa", 1.0), Measure("Hectopascal", "hPa", 100.0), Measure("Bar", "bar", 1e5),
            Measure("Atmosphère", "atm", 101325.0), Measure("Livre par pouce carré", "psi", 6894.757293168),
            Measure("Millimètre de mercure", "mmHg", 133.322387415),
        ), 2),
        Category("Énergie", listOf(
            Measure("Joule", "J", 1.0), Measure("Kilojoule", "kJ", 1000.0), Measure("Calorie", "cal", 4.184),
            Measure("Kilocalorie", "kcal", 4184.0), Measure("Wattheure", "Wh", 3600.0), Measure("Kilowattheure", "kWh", 3.6e6),
        ), 3),
        Category("Angle", listOf(
            Measure("Degré", "°", PI / 180), Measure("Radian", "rad", 1.0), Measure("Grade", "gon", PI / 200), Measure("Tour", "tr", 2 * PI),
        ), 0),
    )
}

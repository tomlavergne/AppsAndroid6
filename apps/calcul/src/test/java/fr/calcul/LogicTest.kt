package fr.calcul

import fr.calcul.data.CalcException
import fr.calcul.data.Engine
import fr.calcul.data.Entry
import fr.calcul.data.Format
import fr.calcul.data.History
import fr.calcul.data.Input
import fr.calcul.data.Units
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

class LogicTest {
    private fun calc(e: String, deg: Boolean = true) = Format.number(Engine.eval(e, deg))

    private fun error(e: String, deg: Boolean = true): String = try {
        Engine.eval(e, deg); fail("pas d'erreur pour $e"); ""
    } catch (x: CalcException) {
        x.message!!
    }

    @Test
    fun arithmetic() {
        assertEquals("14", calc("2+3×4"))
        assertEquals("20", calc("(2+3)×4"))
        assertEquals("0,3", calc("0,1+0,2"))
        assertEquals("2,5", calc("5÷2"))
        assertEquals("−4", calc("−2^2"))
        assertEquals("512", calc("2^3^2")) // puissance associative à droite
        assertEquals("0,5", calc("2^−1"))
        assertEquals("−6", calc("2×−3"))
        assertEquals("9", calc("(1+2)²"))
        assertEquals("3", calc("(1+2")) // parenthèse fermée d'office
        assertEquals("Division par zéro", error("1÷0"))
        assertEquals("Division par zéro", error("1÷(2−2)"))
    }

    @Test
    fun implicitAndConstants() {
        assertEquals("6,28318530718", calc("2π"))
        assertEquals("8", calc("2(1+3)"))
        assertEquals("12", calc("(1+2)(2+2)"))
        assertEquals("2,71828182846", calc("e"))
        assertEquals("3", calc("√9"))
        assertEquals("7", calc("√9+4"))
        assertEquals("6", calc("2√9"))
        assertEquals("Racine d'un nombre négatif", error("√(0−4)"))
    }

    @Test
    fun percentLikeAPocketCalculator() {
        assertEquals("120", calc("100+20%"))
        assertEquals("80", calc("100−20%"))
        assertEquals("20", calc("100×20%"))
        assertEquals("0,5", calc("50%"))
        assertEquals("110", calc("(50+50)+10%"))
    }

    @Test
    fun scientific() {
        assertEquals("0,5", calc("sin(30)"))
        assertEquals("0", calc("sin(180)"))
        assertEquals("0", calc("cos(90)"))
        assertEquals("−1", calc("cos(180)"))
        assertEquals("Tangente infinie", error("tan(90)"))
        assertEquals("1", calc("sin(π÷2)", deg = false))
        assertEquals("30", calc("asin(0,5)"))
        assertEquals("Hors de [−1 ; 1]", error("asin(2)"))
        assertEquals("2", calc("log(100)"))
        assertEquals("1", calc("ln(e)"))
        assertEquals("120", calc("5!"))
        assertEquals("25", calc("5²"))
        assertEquals("Factorielle d'un entier positif seulement", error("2,5!"))
        assertEquals("1", calc("sin(90"))
    }

    @Test
    fun bigAndSmall() {
        assertEquals("1E20", calc("10^20"))
        assertEquals("1,23456789012E15", calc("1234567890123456"))
        assertEquals("1E−10", calc("10^−10"))
        assertEquals("1 000 000", calc("1000×1000").replace(Format.SEP, ' '))
        assertEquals("Nombre trop grand", error("10^400"))
        assertEquals("3", calc("1E−3×3000")) // un résultat repris en notation scientifique
    }

    @Test
    fun previewIgnoresTheIncompleteEnd() {
        assertEquals(5.0, Engine.preview("2+3+", true)!!, 0.0)
        assertEquals(5.0, Engine.preview("2+3×(", true)!!, 0.0)
        assertEquals(6.0, Engine.preview("2×(1+2", true)!!, 0.0)
        assertEquals(5.0, Engine.preview("2+3×sin(", true)!!, 0.0)
        assertNull(Engine.preview("42", true)) // un nombre seul : rien à montrer
        assertNull(Engine.preview("1÷0", true))
        assertNull(Engine.preview("", true))
    }

    @Test
    fun typing() {
        var e = ""
        e = Input.digit(e, '0'); e = Input.digit(e, '5')
        assertEquals("5", e)
        e = Input.operator(e, '+'); e = Input.operator(e, '×')
        assertEquals("5×", e) // un opérateur remplace le précédent
        e = Input.operator(e, '−')
        assertEquals("5×−", e) // sauf un moins après ×
        e = Input.operator(e, '+')
        assertEquals("5+", e)
        e = Input.comma(e)
        assertEquals("5+0,", e)
        assertEquals("5+0,", Input.comma(e))
        assertEquals("−", Input.operator("", '−'))
        assertEquals("", Input.operator("", '×'))
        assertEquals("", Input.postfix("", '%'))
        assertEquals("5%", Input.postfix("5", '%'))
        assertEquals("(", Input.paren(""))
        assertEquals("(2)", Input.paren("(2"))
        assertEquals("(2+(", Input.paren("(2+"))
        assertEquals("2×", Input.back("2×sin("))
        assertEquals("2", Input.back("2×"))
        assertEquals("2×3", Input.insertNumber("2", "3"))
        assertEquals("2+(−3)", Input.insertNumber("2+", "−3"))
        assertEquals("2×−3", Input.insertNumber("2×", "−3"))
        assertEquals("−3", Input.insertNumber("", "−3"))
        assertEquals(3, Input.openParens("((1+sin(2"))
    }

    @Test
    fun formatting() {
        assertEquals("1234", Format.number(1234.0))
        assertEquals("12 345,5", Format.number(12345.5).replace(Format.SEP, ' '))
        assertEquals("−0,25", Format.number(-0.25))
        assertEquals("12345,5", Format.plain(12345.5))
        assertEquals("12 345+0,123456×2E−5", Format.expression("12345+0,123456×2E−5").replace(Format.SEP, ' '))
        assertEquals(1234.5, Format.parse("1 234,5")!!, 0.0)
        assertEquals(-3.0, Format.parse("−3")!!, 0.0)
        assertNull(Format.parse("abc"))
    }

    @Test
    fun units() {
        val temp = Units.categories.first { it.name == "Température" }.units
        assertEquals(212.0, Units.convert(100.0, temp[0], temp[1]), 1e-9)
        assertEquals(-40.0, Units.convert(-40.0, temp[1], temp[0]), 1e-9)
        assertEquals(273.15, Units.convert(0.0, temp[0], temp[2]), 1e-9)
        val length = Units.categories.first { it.name == "Longueur" }.units
        assertEquals(1.609344, Units.convert(1.0, length.first { it.symbol == "mi" }, length.first { it.symbol == "km" }), 1e-12)
        val speed = Units.categories.first { it.name == "Vitesse" }.units
        assertEquals(1.852, Units.convert(1.0, speed.first { it.symbol == "nd" }, speed.first { it.symbol == "km/h" }), 1e-12)
        Units.categories.forEach { c -> assert(c.default in c.units.indices) { c.name } }
    }

    @Test
    fun history() {
        var h = emptyList<Entry>()
        h = History.add(h, Entry("1+1", "2", 1))
        h = History.add(h, Entry("1+1", "2", 2))
        assertEquals(1, h.size)
        h = History.add(h, Entry("2×3", "6", 3))
        assertEquals(listOf("2×3", "1+1"), History.read(History.write(h)).map { it.expr })
        repeat(150) { h = History.add(h, Entry("$it", "$it", it.toLong())) }
        assertEquals(History.MAX, h.size)
        assertEquals(emptyList<Entry>(), History.read("{"))
    }
}

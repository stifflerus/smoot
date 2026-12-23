package us.stiffler.furlong.core

/**
 * A unit value: a numeric factor times a product of unit names over a product of unit names.
 *
 * This is a faithful port of GNU units' `struct unittype`, mutated in place like the C code,
 * so that factors are multiplied in exactly the same order and results agree with GNU units
 * to the last printed digit. Names may be unreduced ("furlong") until [Database.completeReduce]
 * replaces them with primitive units. The empty string is C's NULLUNIT: a gap left by a
 * cancelled or replaced name, which later names fill first.
 */
class Quantity(
    var factor: Double = 1.0,
    val numerator: MutableList<String> = ArrayList(4),
    val denominator: MutableList<String> = ArrayList(4),
) {
    /** unitcopy(): copies names, gaps included. */
    fun copy() = Quantity(factor, ArrayList(numerator), ArrayList(denominator))

    /** True if no names remain (gaps aside): the value is a plain number. */
    val isNumber: Boolean get() = numerator.all { it == NULLUNIT } && denominator.all { it == NULLUNIT }

    /** freeunit(): drops all names, keeping the factor. */
    fun clearNames() { numerator.clear(); denominator.clear() }

    /** multunit(): this *= right. Names are moved out of [right]. */
    fun multiply(right: Quantity) {
        factor *= right.factor
        moveProduct(numerator, right.numerator)
        moveProduct(denominator, right.denominator)
    }

    /** divunit(): this /= right. Names are moved out of [right]. */
    fun divide(right: Quantity) {
        factor /= right.factor
        moveProduct(numerator, right.denominator)
        moveProduct(denominator, right.numerator)
    }

    /** invertunit(). */
    fun invert() {
        factor = 1.0 / factor
        val n = ArrayList(numerator)
        numerator.clear(); numerator.addAll(denominator)
        denominator.clear(); denominator.addAll(n)
    }

    /** expunit(): raises to a non-negative integer power by repeating names. */
    fun expUnit(power: Int) {
        if (power == 0) {
            factor = 1.0
            clearNames()
            return
        }
        val numLen = numerator.size
        val denLen = denominator.size
        val theFactor = factor
        for (i in 1 until power) {
            factor *= theFactor
            for (u in 0 until numLen) {
                if (numerator[u] != NULLUNIT) {
                    if (numerator.size >= MAXSUBUNITS - 1) throw UnitsException(UnitsError.PRODOVERFLOW)
                    numerator.add(numerator[u])
                }
            }
            for (u in 0 until denLen) {
                if (denominator[u] != NULLUNIT) {
                    denominator.add(denominator[u])
                    if (denominator.size >= MAXSUBUNITS - 1) throw UnitsException(UnitsError.PRODOVERFLOW)
                }
            }
        }
    }

    /** sortunit() + cancelunit(): sorts both lists (strcmp order) and cancels common names. */
    fun sortAndCancel() {
        numerator.sortWith(STRCMP)
        denominator.sortWith(STRCMP)
        var d = 0
        var n = 0
        while (n < numerator.size && d < denominator.size) {
            val c = STRCMP.compare(denominator[d], numerator[n])
            when {
                c == 0 -> { denominator[d++] = NULLUNIT; numerator[n++] = NULLUNIT }
                c < 0 -> d++
                else -> n++
            }
        }
    }

    override fun toString() = "Quantity($factor, $numerator / $denominator)"

    companion object {
        const val NULLUNIT = ""
        const val MAXSUBUNITS = 100

        fun number(v: Double) = Quantity(v)

        /** A unit name, repeated [count] times (as the lexer does for "m3"). */
        fun named(name: String, count: Int = 1) = Quantity(1.0, MutableList(count) { name })

        /** moveproduct(): puts each name of [toMove] into the next gap or the end of [product]. */
        fun moveProduct(product: MutableList<String>, toMove: MutableList<String>) {
            var dest = 0
            for (i in toMove.indices) {
                val s = toMove[i]
                if (s == NULLUNIT) continue
                while (dest < product.size && product[dest] != NULLUNIT) dest++
                if (dest >= MAXSUBUNITS - 1) throw UnitsException(UnitsError.PRODOVERFLOW)
                if (dest == product.size) product.add(s) else product[dest] = s
                toMove[i] = NULLUNIT
            }
        }

        /** strcmp() order: compares UTF-8 bytes, which matches code point order. */
        val STRCMP = Comparator<String> { a, b ->
            var i = 0
            var j = 0
            while (i < a.length && j < b.length) {
                val ca = a.codePointAt(i)
                val cb = b.codePointAt(j)
                if (ca != cb) return@Comparator ca.compareTo(cb)
                i += Character.charCount(ca); j += Character.charCount(cb)
            }
            (a.length - i).compareTo(b.length - j)
        }
    }
}

package us.stiffler.smoot.core

/**
 * Error codes and messages, numbered and worded as in GNU units (units.h / errormsg[]).
 */
enum class UnitsError(val message: String) {
    NORMAL("Successful completion"),
    PARSE("Parse error"),
    PRODOVERFLOW("Product overflow"),
    REDUCE("Unit reduction error (bad unit definition)"),
    CIRCULARDEF("Circular unit definition"),
    BADSUM("Invalid sum or difference of non-conformable units"),
    NOTANUMBER("Unit not dimensionless"),
    NOTROOT("Unit not a root"),
    UNKNOWNUNIT("Unknown unit"),
    FUNC("Bad argument"),
    BADFUNCTYPE("Weird nonlinear unit type (bug in program)"),
    BADFUNCARG("Function argument has wrong dimension"),
    NOTINDOMAIN("Argument of function outside domain"),
    BADFUNCDIMEN("Nonlinear unit definition has unit error"),
    NOINVERSE("No inverse defined"),
    PARSEMEM("Parser memory overflow (recursive function definition?)"),
    FUNARGDEF("Argument wrong dimension or bad nonlinear unit definition"),
    FILE("Cannot open units file"),
    BADFILE("Units file contains errors"),
    MEMORY("Memory allocation error"),
    BADNUM("Malformed number"),
    UNITEND("Unit name ends with a digit other than 0 or 1 without preceding '_'"),
    LASTUNSET("No previous result; '_' not set"),
    IRRATIONAL_EXPONENT("Base unit not dimensionless; rational exponent required"),
    BASE_NOTROOT("Base unit not a root"),
    DIMEXPONENT("Exponent not dimensionless"),
    NOTAFUNC("Unknown function name"),
    OVERFLOW("Overflow: number too large"),
    UNDERFLOW("Underflow: number too small"),
    TOOMANYARGS("Too many arguments to function"),
    TOOFEWARGS("Not enough arguments to function"),
    ARGSNOFUNC("Multiple arguments without valid function"),
}

/**
 * Thrown by the evaluator. [unitName] is set for [UnitsError.UNKNOWNUNIT]; [detail]
 * replaces the standard message for math library errors (C's strerror(errno)).
 */
class UnitsException(
    val code: UnitsError,
    val unitName: String? = null,
    val detail: String? = null,
) : Exception() {
    /** Character offset in the input where the parser stopped, or -1. */
    var position: Int = -1

    /** True if raised while parsing (C reports these as "Error in '...': ..."). */
    var duringParse: Boolean = false

    override val message: String
        get() = describe()

    fun describe(): String {
        val base = detail ?: code.message
        return if (code == UnitsError.UNKNOWNUNIT && unitName != null) "$base '$unitName'" else base
    }

    companion object {
        const val EDOM = "Numerical argument out of domain"
        const val ERANGE = "Numerical result out of range"
    }
}

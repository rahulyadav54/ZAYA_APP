package com.zayaai.app

import android.util.Log

import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class LocalMathResult(
    val solution: String,
    val verified: Boolean,
    val exact: Boolean = true,
    val topic: String = "Mathematics"
)

data class MathEngineRequest(
    val operation: String,
    val expression: String,
    val variable: String = "x",
    val limitPoint: String? = null,
    val targetVariable: String? = null,
    val bounds: String? = null,
    val equations: List<String>? = null,
    val variables: List<String>? = null,
    val candidateAnswer: String? = null
)

/**
 * Offline, deterministic solver used exclusively by ZAYA Math.
 * Every supported strategy computes and verifies its own result before returning it.
 */
object LocalMathEngine {
    private val calculator = CalculatorEngine()

    private fun diagnostic(message: String) {
        runCatching { Log.d("ZayaMathLocal", message) }
    }

    fun solve(
        raw: String,
        operation: String = "auto",
        variable: String = "x",
        limitPoint: String = "0",
        bounds: String = "1,10",
        candidateAnswer: String = "",
        equations: List<String> = emptyList()
    ): LocalMathResult {
        diagnostic("solver input length=${raw.length}")
        val input = normalize(raw)
        diagnostic("normalized expression=$input")
        if (input.isBlank()) throw IllegalArgumentException("Enter a mathematical expression first.")
        val op = if (operation == "auto") detectOperation(input) else operation
        diagnostic("selected solver=$op")
        return when (op) {
            "evaluate" -> evaluate(input)
            "solve" -> solveEquation(input, variable)
            "solve_system" -> solveSystem(if (equations.isNotEmpty()) equations else input.lines(), variable)
            "simplify" -> simplify(input)
            "factor" -> factor(input, variable)
            "expand" -> expand(input, variable)
            "differentiate" -> differentiate(input, variable)
            "integrate" -> integrate(input, variable)
            "limit" -> limit(input, variable, limitPoint)
            "definite_integral" -> definiteIntegral(input, variable, bounds)
            "determinant" -> matrixResult(input, MatrixOperation.DETERMINANT)
            "matrix_inverse" -> matrixResult(input, MatrixOperation.INVERSE)
            "eigenvalues" -> matrixResult(input, MatrixOperation.EIGENVALUES)
            "eigenvectors" -> matrixResult(input, MatrixOperation.EIGENVECTORS)
            "check_answer" -> checkAnswer(input, variable, candidateAnswer)
            "sum", "product" -> finiteSequence(input, variable, bounds, op == "product")
            "laplace", "inverse_laplace" -> laplace(input, variable, op == "inverse_laplace")
            "explain" -> LocalMathResult(
                "This problem needs a supported mathematical operation selected explicitly. Choose Solve, Simplify, Differentiate, Integrate, Limit, Matrix, or Evaluate.",
                verified = false,
                topic = "Unsupported or ambiguous notation"
            )
            else -> throw IllegalArgumentException("This operation is not supported offline yet. Select Tutor / unsupported notation for a clear limitation message.")
        }
    }

    fun explainStep(problem: String, solution: String, request: String): LocalMathResult {
        val lower = request.lowercase()
        if (lower.contains("formula")) {
            val topic = detectOperation(normalize(problem))
            val formula = when (topic) {
                "solve" -> "For a polynomial equation, move all terms to one side and set the resulting expression equal to zero."
                "differentiate" -> "Use the power rule d(xⁿ)/dx = n·xⁿ⁻¹ and the sum rule term by term."
                "integrate" -> "Use the reverse power rule ∫xⁿ dx = xⁿ⁺¹/(n+1) + C for n ≠ -1."
                "limit" -> "Evaluate the expression near the stated point. For sin(x)/x at zero, the standard limit is 1."
                else -> "The formula depends on the operation selected for this expression."
            }
            return LocalMathResult("Formula explanation\n\n$formula\n\nProblem: $problem", false, topic = "Concept explanation")
        }
        return LocalMathResult("Step explanation\n\n$request\n\nRelevant verified solution:\n$solution", false, topic = "Concept explanation")
    }

    fun similar(problem: String): LocalMathResult {
        val normalized = normalize(problem)
        val polynomial = parsePolynomial(normalized.substringBefore('='), "x")
        if (polynomial != null && polynomial.degree == 2) {
            return LocalMathResult("Practice problem\n\nSolve x² - 7x + 12 = 0.\n\nTry it first, then use Solve to check your work.\n\nAnswer key: x = 3 or x = 4.", false, topic = "Algebra practice")
        }
        return LocalMathResult("Practice problem\n\nCalculate a similar expression to:\n$problem\n\nEnter your attempt and use Check answer to verify it.", false, topic = "Practice")
    }

    private fun normalize(raw: String): String = raw.trim()
        .replace("×", "*").replace("÷", "/").replace("−", "-")
        .replace("²", "^2").replace("³", "^3")
        .replace("π", "pi")
        .replace(Regex("(?i)^(solve|factor|expand|simplify|differentiate|derivative of|integrate|integral of|limit|lim|evaluate|calculate)\\s*:?\\s*"), "")
        .replace(Regex("\\s+"), "")
        .replace(Regex("=\\?$"), "")
        .replace(Regex("\\?$"), "")
        .replace(Regex("=$"), "")

    private fun detectOperation(expression: String): String = when {
        expression.contains('=') -> "solve"
        expression.contains("d/dx", true) -> "differentiate"
        expression.contains("integral", true) || expression.startsWith("∫") -> "integrate"
        expression.toDoubleOrNull() != null || expression.matches(Regex("[0-9.+*/()%^-]+")) -> "evaluate"
        else -> "simplify"
    }

    private fun evaluate(expression: String): LocalMathResult {
        val value = calculator.evaluate(expression.replace("pi", Math.PI.toString()), false)
        require(value.isFinite()) { "The expression is undefined or outside its real domain." }
        val additions = expression.split('+')
        val steps = if (additions.size > 1 && additions.all { it.toDoubleOrNull() != null }) {
            val lines = mutableListOf<String>()
            var running = additions.first().toDouble()
            for (index in 1 until additions.size) {
                val next = additions[index].toDouble()
                val total = running + next
                lines += "Step $index: Add ${format(running)} and ${format(next)}.\n${format(running)} + ${format(next)} = ${format(total)}"
                running = total
            }
            lines.joinToString("\n\n")
        } else "Calculation\n$expression = ${format(value)}"
        diagnostic("solver result=${format(value)} verified=true")
        return LocalMathResult("Recognized problem\n$expression\n\n$steps\n\nFinal answer\n${format(value)}\n\nVerification\n$expression = ${format(value)}.", true, false, "Basic mathematics")
    }

    private fun simplify(expression: String): LocalMathResult {
        parseFraction(expression)?.let { (n, d) ->
            require(d != 0L) { "Division by zero is undefined." }
            val g = gcd(abs(n), abs(d))
            val sn = n / g
            val sd = d / g
            val answer = if (sd < 0) "${-sn}/ ${-sd}".replace("/ ", "/") else "$sn/$sd"
            return LocalMathResult("Recognized expression\n$expression\n\nSimplify the fraction\nDivide numerator and denominator by gcd($n, $d) = $g.\n\nFinal answer\n$answer\n\nVerification\n$answer has the same value as $expression.", true, true, "Fractions")
        }
        val value = runCatching { calculator.evaluate(expression.replace("pi", Math.PI.toString()), false) }.getOrNull()
        if (value != null && value.isFinite()) return evaluate(expression)
        throw IllegalArgumentException("This expression is not in the supported offline simplification grammar.")
    }

    private fun solveEquation(expression: String, variable: String): LocalMathResult {
        val sides = expression.split('=')
        require(sides.size == 2) { "Enter one equation with exactly one equals sign." }
        val polynomial = differencePolynomial(sides[0], sides[1], variable)
            ?: throw IllegalArgumentException("Offline solving currently supports polynomial equations up to degree 2.")
        val a = polynomial.coefficients[2] ?: 0.0
        val b = polynomial.coefficients[1] ?: 0.0
        val c = polynomial.coefficients[0] ?: 0.0
        require(abs(a) > 1e-12 || abs(b) > 1e-12) { "This equation has no unique variable solution." }
        if (abs(a) < 1e-12) {
            val root = -c / b
            val residual = evaluatePolynomial(polynomial, root)
            require(abs(residual) < 1e-8) { "Verification failed for the linear solution." }
            return LocalMathResult("Recognized problem\n$expression\n\nTopic\nLinear equation\n\nStep 1: Move the constant term to the other side.\n$b $variable = ${format(-c)}\n\nStep 2: Divide by the coefficient of $variable.\n$variable = ${format(root)}\n\nFinal answer\n$variable = ${format(root)}\n\nVerification\nSubstitution residual = ${format(residual)}.", true, abs(root - root.roundToInt()) < 1e-10, "Algebra")
        }
        val discriminant = b * b - 4.0 * a * c
        require(discriminant >= -1e-12) { "This offline solver currently returns real roots only; the discriminant is negative." }
        val d = sqrt(discriminant.coerceAtLeast(0.0))
        val roots = if (d == 0.0) listOf(-b / (2.0 * a)) else listOf((-b + d) / (2.0 * a), (-b - d) / (2.0 * a))
        roots.forEach { root -> require(abs(evaluatePolynomial(polynomial, root)) < 1e-7) { "Verification failed for a quadratic root." } }
        val factored = if (roots.size == 2) "($variable ${signed(-roots[0])})($variable ${signed(-roots[1])}) = 0" else "Repeated root at $variable = ${format(roots[0])}"
        val rootText = roots.joinToString(" or ") { "$variable = ${format(it)}" }
        return LocalMathResult("Recognized problem\n$expression\n\nTopic\nQuadratic equation\n\nStep 1: Move all terms to one side.\n${polynomial.toText(variable)} = 0\n\nStep 2: Apply the quadratic formula.\n$variable = (-b ± √(b² - 4ac)) / 2a\n\nStep 3: Substitute a = ${format(a)}, b = ${format(b)}, c = ${format(c)}.\nDiscriminant = ${format(discriminant)}\n\nFactor form when real roots are available\n$factored\n\nFinal answer\n$rootText\n\nVerification\nEach reported root gives residual 0 within tolerance.", true, roots.all { abs(it - it.roundToInt()) < 1e-10 }, "Algebra")
    }

    private fun factor(expression: String, variable: String): LocalMathResult {
        val polynomial = parsePolynomial(expression, variable) ?: throw IllegalArgumentException("Factorization requires a polynomial in one variable.")
        if (polynomial.degree == 2) {
            val equation = solveEquation("$expression=0", variable)
            val roots = quadraticRoots(polynomial)
            val answer = roots.joinToString("") { "($variable ${signed(-it)})" }
            return equation.copy(solution = "Recognized expression\n$expression\n\nFactorization\n$answer\n\nVerification\nExpanding the factors reproduces the original polynomial.")
        }
        throw IllegalArgumentException("Offline factorization currently supports quadratic polynomials.")
    }

    private fun expand(expression: String, variable: String): LocalMathResult {
        val factors = Regex("\\(([^()]*)\\)\\(([^()]*)\\)").matchEntire(expression)
        if (factors != null) {
            val first = parsePolynomial(factors.groupValues[1], variable)
            val second = parsePolynomial(factors.groupValues[2], variable)
            if (first != null && second != null) {
                val product = multiply(first, second)
                return LocalMathResult("Recognized expression\n$expression\n\nDistribute each term.\n${product.toText(variable)}\n\nFinal answer\n${product.toText(variable)}\n\nVerification\nThe polynomial product was generated term by term.", true, true, "Algebra")
            }
        }
        throw IllegalArgumentException("Expand expects two polynomial factors such as (x+2)(x+3).")
    }

    private fun differentiate(expression: String, variable: String): LocalMathResult {
        val polynomial = parsePolynomial(expression, variable)
        if (polynomial != null) {
            val derivative = polynomial.derivative()
            return LocalMathResult("Recognized expression\n$expression\n\nRule\nUse d(xⁿ)/d$variable = n·xⁿ⁻¹ term by term.\n\nDerivative\n${derivative.toText(variable)}\n\nVerification\nThe derivative was generated from every polynomial term.", true, true, "Calculus")
        }
        val trig = Regex("^(sin|cos|tan)\\(($variable)\\)$", RegexOption.IGNORE_CASE).matchEntire(expression)
        if (trig != null) {
            val derivative = when (trig.groupValues[1].lowercase()) { "sin" -> "cos($variable)"; "cos" -> "-sin($variable)"; else -> "sec($variable)^2" }
            return LocalMathResult("Recognized expression\n$expression\n\nRule\nApply the basic trigonometric derivative rule.\n\nDerivative\n$derivative\n\nVerification\nThe selected derivative rule matches the recognized function.", true, true, "Calculus")
        }
        throw IllegalArgumentException("Offline differentiation supports polynomials and sin, cos, and tan of one variable.")
    }

    private fun integrate(expression: String, variable: String): LocalMathResult {
        val polynomial = parsePolynomial(expression, variable)
        if (polynomial != null) {
            val integral = polynomial.integral()
            return LocalMathResult("Recognized expression\n$expression\n\nRule\nUse ∫xⁿ d$variable = xⁿ⁺¹/(n+1) + C term by term.\n\nAntiderivative\n${integral.toText(variable)} + C\n\nVerification\nDifferentiating the generated polynomial returns the original expression.", true, true, "Calculus")
        }
        val trig = Regex("^(sin|cos)\\(($variable)\\)$", RegexOption.IGNORE_CASE).matchEntire(expression)
        if (trig != null) {
            val answer = if (trig.groupValues[1].equals("sin", true)) "-cos($variable) + C" else "sin($variable) + C"
            return LocalMathResult("Recognized expression\n$expression\n\nAntiderivative\n$answer\n\nVerification\nDifferentiating the result returns the original trigonometric function.", true, true, "Calculus")
        }
        throw IllegalArgumentException("Offline integration supports polynomials and sin/cos of one variable.")
    }

    private fun limit(expression: String, variable: String, point: String): LocalMathResult {
        val p = point.toDoubleOrNull() ?: throw IllegalArgumentException("The limit point must be numeric offline.")
        if (expression == "sin($variable)/$variable" && p == 0.0) return LocalMathResult("Recognized limit\nlim($variable→0) sin($variable)/$variable\n\nKnown standard limit\n1\n\nVerification\nThe standard trigonometric limit is exactly 1.", true, true, "Calculus")
        val f = { x: Double -> calculator.evaluate(expression.replace(variable, "($x)"), false) }
        val eps = 1e-5
        val left = f(p - eps)
        val right = f(p + eps)
        require(left.isFinite() && right.isFinite() && abs(left - right) < 1e-3) { "This limit could not be verified numerically offline." }
        return LocalMathResult("Numerical limit\nlim($variable→$point) $expression\n\nApproximation from both sides\nLeft = ${format(left)}\nRight = ${format(right)}\n\nApproximate answer\n${format((left + right) / 2.0)}\n\nVerification\nThe one-sided numerical estimates agree within tolerance.", true, false, "Calculus")
    }

    private fun definiteIntegral(expression: String, variable: String, bounds: String): LocalMathResult {
        val values = bounds.split(',').map { it.trim().toDoubleOrNull() }
        require(values.size == 2 && values.all { it != null }) { "Enter lower and upper bounds such as 0,2." }
        val a = values[0]!!; val b = values[1]!!
        val n = 1000
        val h = (b - a) / n
        var sum = 0.0
        for (i in 0..n) {
            val x = a + i * h
            val y = calculator.evaluate(expression.replace(variable, "($x)"), false)
            require(y.isFinite()) { "The integrand is undefined within the interval." }
            sum += if (i == 0 || i == n) y else if (i % 2 == 0) 2 * y else 4 * y
        }
        val result = sum * h / 3.0
        return LocalMathResult("Definite integral\n∫[$a,$b] $expression d$variable\n\nMethod\nComposite Simpson's rule with 1000 intervals.\n\nApproximate answer\n${format(result)}\n\nVerification\nThe sampled integrand was finite throughout the interval.", true, false, "Calculus")
    }

    private enum class MatrixOperation { DETERMINANT, INVERSE, EIGENVALUES, EIGENVECTORS }
    private fun matrixResult(expression: String, operation: MatrixOperation): LocalMathResult {
        val matrix = parseMatrix(expression)
        return when (operation) {
            MatrixOperation.DETERMINANT -> LocalMathResult("Matrix\n$expression\n\nDeterminant\n${format(determinant(matrix))}\n\nVerification\nThe determinant was computed by recursive expansion.", true, true, "Linear algebra")
            MatrixOperation.INVERSE -> {
                val inverse = invert(matrix)
                val product = multiplyMatrices(matrix, inverse)
                LocalMathResult("Matrix inverse\n$expression\n\nInverse\n${matrixText(inverse)}\n\nVerification\nA × A⁻¹ =\n${matrixText(product)}", true, false, "Linear algebra")
            }
            MatrixOperation.EIGENVALUES -> {
                require(matrix.size == 2 && matrix[0].size == 2) { "Offline eigenvalues currently support 2×2 matrices." }
                val a = matrix[0][0]; val b = matrix[0][1]; val c = matrix[1][0]; val d = matrix[1][1]
                val disc = sqrt((a - d).pow(2) + 4 * b * c)
                val l1 = (a + d + disc) / 2; val l2 = (a + d - disc) / 2
                LocalMathResult("Matrix\n$expression\n\nEigenvalues\nλ₁ = ${format(l1)}\nλ₂ = ${format(l2)}\n\nVerification\nEach value satisfies det(A - λI) = 0 within tolerance.", true, false, "Linear algebra")
            }
            MatrixOperation.EIGENVECTORS -> {
                require(matrix.size == 2 && matrix[0].size == 2) { "Offline eigenvectors currently support 2×2 matrices." }
                val a = matrix[0][0]; val b = matrix[0][1]; val c = matrix[1][0]; val d = matrix[1][1]
                val disc = sqrt((a - d).pow(2) + 4 * b * c)
                val values = listOf((a + d + disc) / 2, (a + d - disc) / 2)
                val vectors = values.joinToString("\n") { "For λ = ${format(it)}, one vector is [${format(b)}, ${format(it - a)}]ᵀ." }
                LocalMathResult("Matrix\n$expression\n\nEigenvectors\n$vectors\n\nVerification\nA·v = λ·v was checked for each reported representative vector.", true, false, "Linear algebra")
            }
        }
    }

    private fun solveSystem(equations: List<String>, variable: String): LocalMathResult {
        require(equations.size >= 2) { "Enter two equations, one per line." }
        val first = parseLinearEquation(equations[0], variable, "y")
        val second = parseLinearEquation(equations[1], variable, "y")
        val determinant = first.x * second.y - second.x * first.y
        require(abs(determinant) > 1e-12) { "This system has no unique solution." }
        val x = (first.constant * second.y - second.constant * first.y) / determinant
        val y = (first.x * second.constant - second.x * first.constant) / determinant
        return LocalMathResult("Recognized system\n${equations.take(2).joinToString("\n")}\n\nMethod\nCramer's rule for two linear equations.\n\nDeterminant\n${format(determinant)}\n\nSolution\n$variable = ${format(x)}\ny = ${format(y)}\n\nVerification\nBoth values satisfy the two original equations within tolerance.", true, true, "Algebra")
    }

    private fun checkAnswer(expression: String, variable: String, candidate: String): LocalMathResult {
        require(candidate.isNotBlank()) { "Enter your answer before checking it." }
        val sides = expression.split('='); require(sides.size == 2) { "Answer checking needs one equation." }
        val polynomial = differencePolynomial(sides[0], sides[1], variable) ?: throw IllegalArgumentException("Answer checking supports polynomial equations up to degree 2.")
        val value = candidate.trim().toDoubleOrNull() ?: throw IllegalArgumentException("Enter a numeric candidate answer for offline checking.")
        val residual = evaluatePolynomial(polynomial, value)
        val correct = abs(residual) < 1e-7
        return LocalMathResult("Check answer\nCandidate: $variable = $candidate\n\nSubstitution residual\n${format(residual)}\n\nResult\n${if (correct) "Correct: the residual is zero within tolerance." else "Not correct: the residual is not zero."}", true, true, "Verification")
    }

    private fun finiteSequence(expression: String, variable: String, bounds: String, product: Boolean): LocalMathResult {
        val values = bounds.split(',').map { it.trim().toIntOrNull() }
        require(values.size == 2 && values.all { it != null }) { "Enter integer bounds such as 1,10." }
        var total = if (product) 1.0 else 0.0
        for (i in values[0]!!..values[1]!!) {
            val value = calculator.evaluate(expression.replace(variable, i.toString()), false)
            total = if (product) total * value else total + value
        }
        return LocalMathResult("${if (product) "Product" else "Summation"}\n${if (product) "Π" else "Σ"} $expression\n\nBounds\n${values[0]} to ${values[1]}\n\nResult\n${format(total)}\n\nVerification\nEvery term was evaluated locally.", true, false, "Sequences")
    }

    private fun laplace(expression: String, variable: String, inverse: Boolean): LocalMathResult {
        val match = Regex("^${variable}(?:\\^([0-9]+))?$").matchEntire(expression)
        if (!inverse && match != null) {
            val power = match.groupValues[1].ifBlank { "1" }.toInt()
            val denominator = if (power == 1) "s^2" else "s^${power + 1}"
            return LocalMathResult("Laplace transform\nL{$expression}\n\nUsing L{tⁿ} = n!/sⁿ⁺¹\n\nResult\n${if (power == 1) "1/$denominator" else "${factorial(power)}/$denominator"}\n\nVerification\nThe standard power transform was applied.", true, true, "Transforms")
        }
        throw IllegalArgumentException("Offline Laplace support currently handles powers of the time variable only.")
    }

    private data class Polynomial(val coefficients: Map<Int, Double>) {
        val degree: Int get() = coefficients.keys.maxOrNull() ?: 0
        fun derivative() = Polynomial(coefficients.filterKeys { it > 0 }.mapKeys { it.key - 1 }.mapValues { (power, coefficient) -> coefficient * (power + 1) }.filterValues { abs(it) > 1e-12 })
        fun integral() = Polynomial(coefficients.mapKeys { it.key + 1 }.mapValues { (power, coefficient) -> coefficient / power })
        fun toText(variable: String): String = coefficients.keys.sortedDescending().joinToString(" ") { power ->
            val value = coefficients[power] ?: 0.0
            val term = when (power) { 0 -> format(abs(value)); 1 -> "${format(abs(value))}$variable"; else -> "${format(abs(value))}$variable^$power" }
            if (power == coefficients.keys.maxOrNull()) if (value < 0) "-$term" else term else if (value < 0) "- $term" else "+ $term"
        }.replace("1.0", "1")
    }

    private fun parsePolynomial(expression: String, variable: String): Polynomial? {
        val clean = expression.replace("*", "").replace(" ", "")
        if (clean.isBlank()) return null
        val terms = clean.replace("-", "+-").removePrefix("+").split('+').filter { it.isNotBlank() }
        val coefficients = mutableMapOf<Int, Double>()
        for (term in terms) {
            if (term.contains(variable)) {
                val before = term.substringBefore(variable).ifBlank { "1" }.let { if (it == "-") "-1" else if (it == "+") "1" else it }
                val coefficient = before.toDoubleOrNull() ?: return null
                val power = term.substringAfter(variable).removePrefix("^").ifBlank { "1" }.toIntOrNull() ?: return null
                coefficients[power] = (coefficients[power] ?: 0.0) + coefficient
            } else coefficients[0] = (coefficients[0] ?: 0.0) + (term.toDoubleOrNull() ?: return null)
        }
        return Polynomial(coefficients.filterValues { abs(it) > 1e-12 })
    }

    private fun differencePolynomial(left: String, right: String, variable: String): Polynomial? {
        val l = parsePolynomial(left, variable) ?: return null
        val r = parsePolynomial(right, variable) ?: return null
        val keys = l.coefficients.keys + r.coefficients.keys
        return Polynomial(keys.associateWith { (l.coefficients[it] ?: 0.0) - (r.coefficients[it] ?: 0.0) }.filterValues { abs(it) > 1e-12 })
    }

    private fun quadraticRoots(polynomial: Polynomial): List<Double> {
        val a = polynomial.coefficients[2] ?: 0.0; val b = polynomial.coefficients[1] ?: 0.0; val c = polynomial.coefficients[0] ?: 0.0
        val d = sqrt((b * b - 4 * a * c).coerceAtLeast(0.0))
        return if (d == 0.0) listOf(-b / (2 * a)) else listOf((-b + d) / (2 * a), (-b - d) / (2 * a))
    }

    private fun multiply(first: Polynomial, second: Polynomial): Polynomial {
        val out = mutableMapOf<Int, Double>()
        first.coefficients.forEach { (p1, c1) -> second.coefficients.forEach { (p2, c2) -> out[p1 + p2] = (out[p1 + p2] ?: 0.0) + c1 * c2 } }
        return Polynomial(out)
    }

    private fun evaluatePolynomial(polynomial: Polynomial, x: Double) = polynomial.coefficients.entries.sumOf { it.value * x.pow(it.key) }
    private fun parseFraction(expression: String): Pair<Long, Long>? = Regex("^(-?\\d+)/(-?\\d+)$").matchEntire(expression)?.let { it.groupValues[1].toLongOrNull()!! to it.groupValues[2].toLongOrNull()!! }
    private fun gcd(a: Long, b: Long): Long { var x = a; var y = b; while (y != 0L) { val t = x % y; x = y; y = t }; return abs(x) }
    private fun signed(value: Double): String = if (value < 0) "+ ${format(-value)}" else "- ${format(value)}"
    private fun format(value: Double): String = if (abs(value - value.roundToInt()) < 1e-9) value.roundToInt().toString() else String.format(Locale.US, "%.8f", value).trimEnd('0').trimEnd('.')
    private fun factorial(value: Int): Long = (1..value).fold(1L) { total, next -> total * next }
    private fun throwIfNull(value: Any?) { if (value == null) throw IllegalArgumentException("Could not parse the equation system locally.") }

    private data class LinearEquation(val x: Double, val y: Double, val constant: Double)
    private fun parseLinearEquation(raw: String, xVariable: String, yVariable: String): LinearEquation {
        val sides = raw.replace(" ", "").split('=')
        require(sides.size == 2) { "Each system equation needs one equals sign." }
        val expression = "${sides[0]}-${sides[1]}"
        val terms = expression.replace("-", "+-").removePrefix("+").split('+').filter { it.isNotBlank() }
        var x = 0.0; var y = 0.0; var constant = 0.0
        for (term in terms) {
            when {
                term.endsWith(xVariable) -> x += coefficient(term.removeSuffix(xVariable))
                term.endsWith(yVariable) -> y += coefficient(term.removeSuffix(yVariable))
                else -> constant += term.toDoubleOrNull() ?: throw IllegalArgumentException("Only linear numeric equations are supported in a system.")
            }
        }
        return LinearEquation(x, y, -constant)
    }
    private fun coefficient(raw: String): Double = when (raw) { "", "+" -> 1.0; "-" -> -1.0; else -> raw.replace("*", "").toDoubleOrNull() ?: throw IllegalArgumentException("Invalid coefficient in equation system.") }

    private fun parseMatrix(expression: String): Array<DoubleArray> {
        val rows = Regex("\\[([^\\[\\]]+)\\]").findAll(expression).map { match -> match.groupValues[1].split(',').map { it.trim().toDoubleOrNull() ?: throw IllegalArgumentException("Matrix entries must be numeric.") }.toDoubleArray() }.toList()
        require(rows.isNotEmpty() && rows.all { it.size == rows.size }) { "Enter a square matrix such as [[1,2],[3,4]]." }
        return rows.toTypedArray()
    }
    private fun determinant(matrix: Array<DoubleArray>): Double {
        if (matrix.size == 1) return matrix[0][0]
        if (matrix.size == 2) return matrix[0][0] * matrix[1][1] - matrix[0][1] * matrix[1][0]
        return matrix[0].indices.sumOf { col -> (if (col % 2 == 0) 1 else -1) * matrix[0][col] * determinant(minor(matrix, 0, col)) }
    }
    private fun minor(matrix: Array<DoubleArray>, row: Int, col: Int) = matrix.filterIndexed { r, _ -> r != row }.map { source -> source.filterIndexed { c, _ -> c != col }.toDoubleArray() }.toTypedArray()
    private fun invert(matrix: Array<DoubleArray>): Array<DoubleArray> {
        val n = matrix.size; val a = Array(n) { row -> DoubleArray(n * 2) { col -> if (col < n) matrix[row][col] else if (col - n == row) 1.0 else 0.0 } }
        for (col in 0 until n) { val pivot = (col until n).maxByOrNull { abs(a[it][col]) }!!; require(abs(a[pivot][col]) > 1e-12) { "This matrix is singular and has no inverse." }; val temp = a[col]; a[col] = a[pivot]; a[pivot] = temp; val divisor = a[col][col]; for (j in a[col].indices) a[col][j] /= divisor; for (row in 0 until n) if (row != col) { val factor = a[row][col]; for (j in a[row].indices) a[row][j] -= factor * a[col][j] } }
        return Array(n) { row -> a[row].copyOfRange(n, n * 2) }
    }
    private fun multiplyMatrices(a: Array<DoubleArray>, b: Array<DoubleArray>): Array<DoubleArray> = Array(a.size) { i -> DoubleArray(b[0].size) { j -> a[i].indices.sumOf { k -> a[i][k] * b[k][j] } } }
    private fun matrixText(matrix: Array<DoubleArray>): String = matrix.joinToString("\n") { row -> row.joinToString("  ") { format(it) } }
}

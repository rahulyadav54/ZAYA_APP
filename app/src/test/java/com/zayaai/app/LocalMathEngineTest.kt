package com.zayaai.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalMathEngineTest {
    @Test fun evaluatesBasicArithmeticOffline() {
        assertTrue(LocalMathEngine.solve("25+35").solution.contains("60"))
        assertTrue(LocalMathEngine.solve("125/5").solution.contains("25"))
        assertTrue(LocalMathEngine.solve("2 + 3 + 4 = ?").solution.contains("Final answer\n9"))
        assertTrue(LocalMathEngine.solve("2+3+4=").solution.contains("Final answer\n9"))
        assertTrue(LocalMathEngine.solve("2+3+4?").solution.contains("Final answer\n9"))
        assertTrue(LocalMathEngine.solve("100÷4").solution.contains("25"))
        assertTrue(LocalMathEngine.solve("2²+3²").solution.contains("13"))
    }

    @Test fun simplifiesAndSolvesQuadraticOffline() {
        assertTrue(LocalMathEngine.solve("12/18", "simplify").solution.contains("2/3"))
        val result = LocalMathEngine.solve("x^2-5x+6=0", "solve")
        assertTrue(result.verified)
        assertTrue(result.solution.contains("x = 3"))
        assertTrue(result.solution.contains("x = 2"))
    }

    @Test fun differentiatesAndIntegratesPolynomialOffline() {
        assertTrue(LocalMathEngine.solve("x^3+2x^2", "differentiate").solution.contains("3x^2"))
        assertTrue(LocalMathEngine.solve("3x^2", "integrate").solution.contains("x^3"))
    }

    @Test fun solvesTwoByTwoSystemAndChecksAnswer() {
        val system = LocalMathEngine.solve("x+y=3\nx-y=1", "solve_system", equations = listOf("x+y=3", "x-y=1"))
        assertTrue(system.verified)
        assertTrue(system.solution.contains("x = 2"))
        assertTrue(system.solution.contains("y = 1"))
        assertTrue(LocalMathEngine.solve("x^2-5x+6=0", "check_answer", candidateAnswer = "2").solution.contains("Correct"))
        assertTrue(LocalMathEngine.solve("2x+5=15", "solve").solution.contains("x = 5"))
    }

    @Test fun calculatesDeterminantOffline() {
        assertEquals(true, LocalMathEngine.solve("[[1,2],[3,4]]", "determinant").verified)
        assertTrue(LocalMathEngine.solve("[[1,2],[3,4]]", "determinant").solution.contains("-2"))
    }
}

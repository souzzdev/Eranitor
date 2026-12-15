package com.eranitor.tcc.domain.ciclo;

import java.math.BigInteger;
import java.math.BigDecimal;
import java.math.RoundingMode;

/** Exact arithmetic; decimal conversion belongs exclusively to persistence. */
public record Racional(BigInteger numerador, BigInteger denominador) implements Comparable<Racional> {
    public static final Racional ZERO = new Racional(BigInteger.ZERO, BigInteger.ONE);
    public Racional {
        if (denominador.signum() == 0) throw new IllegalArgumentException("Zero denominator");
        if (denominador.signum() < 0) { numerador = numerador.negate(); denominador = denominador.negate(); }
        var gcd = numerador.gcd(denominador);
        numerador = numerador.divide(gcd); denominador = denominador.divide(gcd);
    }
    public Racional somar(Racional other) {
        return new Racional(numerador.multiply(other.denominador).add(other.numerador.multiply(denominador)), denominador.multiply(other.denominador));
    }
    @Override public int compareTo(Racional other) { return numerador.multiply(other.denominador).compareTo(other.numerador.multiply(denominador)); }
    public BigDecimal paraPersistencia() { return new BigDecimal(numerador).divide(new BigDecimal(denominador), 6, RoundingMode.HALF_UP); }
}

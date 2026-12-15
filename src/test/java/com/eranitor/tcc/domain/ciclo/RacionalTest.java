package com.eranitor.tcc.domain.ciclo;
import java.math.BigInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class RacionalTest {
    @Test void normalizationAdditionAndComparisonNeverUsePrimitiveProducts() {
        var huge=BigInteger.TEN.pow(200);
        var third=new Racional(huge,huge.multiply(BigInteger.valueOf(3)));
        assertEquals(new Racional(BigInteger.ONE,BigInteger.valueOf(3)),third);
        assertEquals(new Racional(BigInteger.ONE,BigInteger.ONE),third.somar(third).somar(third));
        assertTrue(new Racional(huge.add(BigInteger.ONE),huge).compareTo(new Racional(BigInteger.ONE,BigInteger.ONE))>0);
        assertEquals(third,new Racional(BigInteger.ONE.negate(),BigInteger.valueOf(-3)));
        assertThrows(IllegalArgumentException.class,()->new Racional(BigInteger.ONE,BigInteger.ZERO));
    }
    @Test void persistenceIsHalfUpAtExactlySixPlaces() {
        assertEquals("0.007813",new Racional(BigInteger.ONE,BigInteger.valueOf(128)).paraPersistencia().toString());
    }
}

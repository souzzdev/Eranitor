package com.eranitor.tcc.domain.ciclo;
import org.junit.jupiter.api.Test;
import java.math.BigInteger;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class AlocadorCicloTest {
    final AlocadorCiclo engine=new AlocadorCiclo();
    List<AlocadorCiclo.Materia> materias(int... pesos) {
        var out=new ArrayList<AlocadorCiclo.Materia>();
        for(int i=0;i<pesos.length;i++) out.add(new AlocadorCiclo.Materia(i+1,i,pesos[i],BigInteger.ZERO)); return out;
    }
    @Test void periodicTargetsAndNominalDeficitsAreExact() {
        var first=engine.alocar(1,BigInteger.ONE,materias(1,1,1));
        assertEquals(List.of(1L),first.ordemSessoes());
        assertEquals(new Racional(BigInteger.ONE,BigInteger.valueOf(3)),first.parcelas().getFirst().meta());
        assertEquals("0.333333",first.parcelas().getFirst().meta().paraPersistencia().toString());
        var next=engine.alocar(1,BigInteger.TWO,List.of(new AlocadorCiclo.Materia(1,0,1,BigInteger.ONE),new AlocadorCiclo.Materia(2,1,1,BigInteger.ZERO),new AlocadorCiclo.Materia(3,2,1,BigInteger.ZERO)));
        assertEquals(List.of(2L),next.ordemSessoes());
    }
    @Test void saturationAndHamiltonSurplus() {
        var r=engine.alocar(2,BigInteger.ONE,materias(4,1,1));
        assertEquals(List.of("1.000000","0.500000","0.500000"),r.parcelas().stream().map(p->p.meta().paraPersistencia().toString()).toList());
        assertEquals(List.of(1L,2L),r.ordemSessoes());
        assertEquals(List.of(1L,2L,3L,2L,2L),engine.alocar(5,BigInteger.ONE,materias(1,25,1)).ordemSessoes());
    }
    @Test void exhaustiveBoundsAndDeterminism() {
        for(int m=1;m<=40;m++) for(int n=1;n<=40;n++) {
            int[] pesos=new int[m]; for(int i=0;i<m;i++) pesos[i]=1+(i*7)%25;
            var input=materias(pesos); var r=engine.alocar(n,BigInteger.TEN.pow(50),input);
            assertEquals(n,r.ordemSessoes().size()); assertEquals(r,engine.alocar(n,BigInteger.TEN.pow(50),input));
            assertEquals(new Racional(BigInteger.valueOf(n),BigInteger.ONE),r.parcelas().stream().map(AlocadorCiclo.Parcela::meta).reduce(Racional.ZERO,Racional::somar));
            for(var p:r.parcelas()) { if(n<m) assertTrue(p.sessoes()<=1); else assertTrue(p.sessoes()>=1); }
        }
    }
    @Test void largeHistoryCannotOverflow() {
        var huge=BigInteger.TEN.pow(100);
        var r=engine.alocar(1,huge,List.of(new AlocadorCiclo.Materia(1,0,1,huge),new AlocadorCiclo.Materia(2,1,1,BigInteger.ZERO)));
        assertEquals(List.of(2L),r.ordemSessoes());
    }
}

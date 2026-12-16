package com.eranitor.tcc.domain.ciclo;
import java.math.BigInteger;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Seeded properties and independent equations, without new product guarantees. */
class AlocadorReviewPropertiesTest {
    final AlocadorCiclo engine=new AlocadorCiclo();
    static final BigInteger ONE=BigInteger.ONE;
    static final Racional UNIT=new Racional(ONE,ONE);
    List<AlocadorCiclo.Materia> input(int[] weights,BigInteger[] history) {
        var list=new ArrayList<AlocadorCiclo.Materia>();
        for(int i=0;i<weights.length;i++) list.add(new AlocadorCiclo.Materia(100-i,i,weights[i],history[i]));return list;
    }
    @Test void uniformWeightsAreFairOverConsecutiveExecutionsInCappedRegime() {
        for(int m=2;m<=40;m++) for(int n:new int[]{1,m/2,m-1}) {
            int[] weights=new int[m];Arrays.fill(weights,1);BigInteger[] history=new BigInteger[m];Arrays.fill(history,BigInteger.ZERO);
            for(int t=1;t<=m*3;t++) {
                var r=engine.alocar(n,BigInteger.valueOf(t),input(weights,history));
                for(int i=0;i<m;i++) history[i]=history[i].add(BigInteger.valueOf(r.parcelas().get(i).sessoes()));
                var stats=Arrays.stream(history).mapToInt(BigInteger::intValueExact).summaryStatistics();
                assertTrue(stats.getMax()-stats.getMin()<=1);
            }
            for(var s:history) assertEquals(BigInteger.valueOf(3L*n),s);
        }
    }
    @Test void multipleSaturationAndExtremeWeightsDoNotImplyNominalConvergence() {
        int[] weights={25,25,1,1,1};BigInteger[] history={BigInteger.ZERO,BigInteger.ZERO,BigInteger.ZERO,BigInteger.ZERO,BigInteger.ZERO};
        for(int t=1;t<=300;t++) {
            var r=engine.alocar(3,BigInteger.valueOf(t),input(weights,history));
            assertEquals(List.of("1.000000","1.000000","0.333333","0.333333","0.333333"),r.parcelas().stream().map(p->p.meta().paraPersistencia().toString()).toList());
            for(int i=0;i<5;i++) history[i]=history[i].add(BigInteger.valueOf(r.parcelas().get(i).sessoes()));
        }
        assertArrayEquals(new BigInteger[]{BigInteger.valueOf(300),BigInteger.valueOf(300),BigInteger.valueOf(100),BigInteger.valueOf(100),BigInteger.valueOf(100)},history);
    }
    @Test void hamiltonTieBiasAcrossExecutionsIsRatifiedRatherThanAnAccumulatedFairnessGuarantee() {
        int[] weights={1,1,1};BigInteger[] history={BigInteger.ZERO,BigInteger.ZERO,BigInteger.ZERO};
        for(int t=1;t<=100;t++) {
            var r=engine.alocar(4,BigInteger.valueOf(t),input(weights,history));
            assertEquals(List.of(2,1,1),r.parcelas().stream().map(AlocadorCiclo.Parcela::sessoes).toList());
            for(int i=0;i<3;i++) history[i]=history[i].add(BigInteger.valueOf(r.parcelas().get(i).sessoes()));
        }
        assertArrayEquals(new BigInteger[]{BigInteger.valueOf(200),BigInteger.valueOf(100),BigInteger.valueOf(100)},history);
    }
    @Test void attainableNonUniformNominalQuotasMatchFiniteWholePeriods() {
        for(int[] weights:List.of(new int[]{1,2,3},new int[]{1,25,25},new int[]{25,1,25,1})) {
            int m=weights.length;int n=1;int total=Arrays.stream(weights).sum();
            BigInteger[] history=new BigInteger[m];Arrays.fill(history,BigInteger.ZERO);
            for(int t=1;t<=total*10;t++) {
                var result=engine.alocar(n,BigInteger.valueOf(t),input(weights,history));
                for(int i=0;i<m;i++)history[i]=history[i].add(BigInteger.valueOf(result.parcelas().get(i).sessoes()));
            }
            for(int i=0;i<m;i++)assertEquals(BigInteger.valueOf(weights[i]*10L),history[i]);
        }
    }
    @Test void seededAsymmetricHistoriesSatisfyIndependentEquationsAndOptimalSubsetScore() {
        var random=new Random(5520);
        for(int test=0;test<3000;test++) {
            int m=2+random.nextInt(7),n=1+random.nextInt(12);int[] weights=new int[m];BigInteger[] history=new BigInteger[m];
            var ordinal=BigInteger.TEN.pow(60).add(BigInteger.valueOf(test+1));
            for(int i=0;i<m;i++) {weights[i]=test%3==0?(i%2==0?1:25):1+random.nextInt(25);history[i]=ordinal.multiply(BigInteger.valueOf(random.nextInt(40))).divide(BigInteger.valueOf(40));}
            var original=input(weights,history);var r=engine.alocar(n,ordinal,original);
            var shuffled=new ArrayList<>(original);Collections.shuffle(shuffled,random);assertEquals(r,engine.alocar(n,ordinal,shuffled));
            assertEquals(n,r.ordemSessoes().size());
            var W=Arrays.stream(weights).mapToObj(BigInteger::valueOf).reduce(BigInteger.ZERO,BigInteger::add);var N=BigInteger.valueOf(n);
            assertEquals(new Racional(N,ONE),r.parcelas().stream().map(AlocadorCiclo.Parcela::meta).reduce(Racional.ZERO,Racional::somar));
            Racional g=null;
            for(int i=0;i<m;i++) {
                var p=r.parcelas().get(i);assertTrue(p.meta().compareTo(Racional.ZERO)>0);
                assertEquals(p.sessoes(),Collections.frequency(r.ordemSessoes(),p.materia().id()));
                if(n<m) {
                    assertTrue(p.sessoes()==0 || p.sessoes()==1);assertTrue(p.meta().compareTo(UNIT)<=0);
                    if(p.meta().compareTo(UNIT)<0) {
                        var offset=p.meta().somar(new Racional(N.multiply(BigInteger.valueOf(weights[i])).negate(),W));
                        assertTrue(offset.compareTo(Racional.ZERO)>=0);
                        if(g==null)g=offset;else assertEquals(g,offset);
                    }
                } else {
                    var excess=N.subtract(BigInteger.valueOf(m)).multiply(BigInteger.valueOf(weights[i]));
                    assertEquals(new Racional(W.add(excess),W),p.meta());
                    int base=1+excess.divide(W).intValueExact();assertTrue(p.sessoes()==base || p.sessoes()==base+1);
                }
            }
            if(n>=m) {
                var K=N.subtract(BigInteger.valueOf(m));
                for(int i=0;i<m;i++) for(int j=0;j<m;j++) {
                    var wi=K.multiply(BigInteger.valueOf(weights[i]));var wj=K.multiply(BigInteger.valueOf(weights[j]));
                    int extraI=r.parcelas().get(i).sessoes()-1-wi.divide(W).intValueExact();
                    int extraJ=r.parcelas().get(j).sessoes()-1-wj.divide(W).intValueExact();
                    if(extraI==1 && extraJ==0) {
                        int comparison=wi.remainder(W).compareTo(wj.remainder(W));
                        assertTrue(comparison>0 || (comparison==0 && i<j));
                    }
                }
            }
            if(n<m) {
                assertNotNull(g);
                for(int i=0;i<m;i++) if(r.parcelas().get(i).meta().equals(UNIT)) assertTrue(new Racional(N.multiply(BigInteger.valueOf(weights[i])),W).somar(g).compareTo(UNIT)>=0);
                BigInteger actual=BigInteger.ZERO;BigInteger best=null;
                for(int mask=0;mask<(1<<m);mask++) if(Integer.bitCount(mask)==n) {
                    var score=BigInteger.ZERO;
                    for(int i=0;i<m;i++) if((mask&(1<<i))!=0)score=score.add(ordinal.multiply(N).multiply(BigInteger.valueOf(weights[i])).subtract(W.multiply(history[i])));
                    if(best==null || score.compareTo(best)>0)best=score;
                }
                for(int i=0;i<m;i++) if(r.parcelas().get(i).sessoes()==1)actual=actual.add(ordinal.multiply(N).multiply(BigInteger.valueOf(weights[i])).subtract(W.multiply(history[i])));
                assertEquals(best,actual);
            }
        }
    }
}

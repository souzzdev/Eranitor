package com.eranitor.tcc.domain.ciclo;

import java.math.BigInteger;
import java.util.*;

/** Ratified M-1, D-M4, D-D3 and M-4. No framework or persistence state. */
public final class AlocadorCiclo {
    public record Materia(long id, int ordem, int peso, BigInteger anteriores) {
        public Materia { if (peso < 1 || peso > 25 || ordem < 0 || anteriores.signum() < 0) throw new IllegalArgumentException(); }
    }
    public record Parcela(Materia materia, Racional meta, int sessoes) {}
    public record Resultado(List<Parcela> parcelas, List<Long> ordemSessoes) {
        public Resultado { parcelas = List.copyOf(parcelas); ordemSessoes = List.copyOf(ordemSessoes); }
    }
    public Resultado alocar(int n, BigInteger ordinal, List<Materia> entrada) {
        if (n < 1 || n > 40 || entrada.isEmpty() || entrada.size() > 40 || ordinal.signum() <= 0) throw new IllegalArgumentException();
        var materias = entrada.stream().sorted(Comparator.comparingInt(Materia::ordem)).toList();
        if (materias.stream().map(Materia::id).distinct().count() != materias.size()) throw new IllegalArgumentException();
        for (int i=0;i<materias.size();i++) if (materias.get(i).ordem()!=i) throw new IllegalArgumentException();
        int m=materias.size();
        var N=BigInteger.valueOf(n); var M=BigInteger.valueOf(m);
        var W=materias.stream().map(x->BigInteger.valueOf(x.peso())).reduce(BigInteger.ZERO, BigInteger::add);
        var metas=new HashMap<Long,Racional>(); var scores=new HashMap<Long,BigInteger>(); var counts=new HashMap<Long,Integer>();
        if (n>=m) {
            var k=N.subtract(M); int allocated=0;
            for(var x:materias) {
                var product=k.multiply(BigInteger.valueOf(x.peso())); var div=product.divideAndRemainder(W);
                metas.put(x.id(),new Racional(W.add(product),W)); scores.put(x.id(),div[1]);
                int count=1+div[0].intValueExact(); counts.put(x.id(),count); allocated+=count;
            }
            var ranked=rank(materias,scores);
            for(int i=0;i<n-allocated;i++) counts.compute(ranked.get(i).id(),(id,v)->v+1);
        } else {
            var sorted=materias.stream().sorted(Comparator.comparingInt(Materia::peso).reversed()).toList();
            boolean found=false;
            for(int c=0;c<m;c++) {
                var remaining=BigInteger.valueOf(m-c); var D=W.multiply(remaining);
                var tail=sorted.subList(c,m).stream().map(x->BigInteger.valueOf(x.peso())).reduce(BigInteger.ZERO,BigInteger::add);
                var G=N.subtract(BigInteger.valueOf(c)).multiply(W).subtract(N.multiply(tail));
                boolean valid=true;
                for(int i=0;i<m;i++) {
                    var num=N.multiply(BigInteger.valueOf(sorted.get(i).peso())).multiply(remaining).add(G);
                    if (i<c ? num.compareTo(D)<0 : num.compareTo(D)>0) valid=false;
                }
                if(valid) {
                    for(int i=0;i<m;i++) metas.put(sorted.get(i).id(),new Racional(i<c?D:N.multiply(BigInteger.valueOf(sorted.get(i).peso())).multiply(remaining).add(G),D));
                    found=true; break;
                }
            }
            if(!found) throw new IllegalStateException("Affine target missing");
            for(var x:materias) { scores.put(x.id(),ordinal.multiply(N).multiply(BigInteger.valueOf(x.peso())).subtract(W.multiply(x.anteriores()))); counts.put(x.id(),0); }
            var ranked=rank(materias,scores);
            for(int i=0;i<n;i++) counts.put(ranked.get(i).id(),1);
        }
        var sum=metas.values().stream().reduce(Racional.ZERO,Racional::somar);
        if(!sum.equals(new Racional(N,BigInteger.ONE)) || counts.values().stream().mapToInt(Integer::intValue).sum()!=n) throw new IllegalStateException("Allocation invariant");
        var parcelas=materias.stream().map(x->new Parcela(x,metas.get(x.id()),counts.get(x.id()))).toList();
        var sequence=new ArrayList<Long>(); var remaining=new HashMap<>(counts);
        while(sequence.size()<n) for(var x:materias) if(remaining.get(x.id())>0) { sequence.add(x.id()); remaining.compute(x.id(),(id,v)->v-1); }
        return new Resultado(parcelas,sequence);
    }
    private static List<Materia> rank(List<Materia> materias,Map<Long,BigInteger> scores) {
        return materias.stream().sorted(Comparator.<Materia,BigInteger>comparing(x->scores.get(x.id())).reversed()
                .thenComparingInt(Materia::ordem).thenComparing(Comparator.comparingInt(Materia::peso).reversed()).thenComparingLong(Materia::id)).toList();
    }
}

package com.eranitor.tcc.domain.ciclo;
import java.util.List;
import java.util.HashSet;
public record ConfiguracaoCiclo(int disponibilidadeHoras,List<Item> materias) {
    public record Item(long materiaId,int dificuldade,int conteudo) {}
    public ConfiguracaoCiclo {
        if(disponibilidadeHoras<1 || disponibilidadeHoras>40 || materias==null || materias.isEmpty() || materias.size()>40) throw new CicloException("VALIDACAO",400);
        if(materias.stream().anyMatch(java.util.Objects::isNull)) throw new CicloException("VALIDACAO",400);
        materias=List.copyOf(materias); var ids=new HashSet<Long>();
        for(var item:materias) {
            if(item.materiaId()<=0 || item.dificuldade()<1 || item.dificuldade()>5 || item.conteudo()<1 || item.conteudo()>5) throw new CicloException("VALIDACAO",400);
            if(!ids.add(item.materiaId())) throw new CicloException("MATERIA_REPETIDA",400,java.util.Map.of("materiaId",item.materiaId()));
        }
    }
}

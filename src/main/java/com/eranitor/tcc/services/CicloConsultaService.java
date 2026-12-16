package com.eranitor.tcc.services;

import com.eranitor.tcc.domain.ciclo.CicloException;
import com.eranitor.tcc.infra.security.OwnershipService;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Internal read models, not REST DTOs. Each composed result uses one database snapshot. */
@Service
public class CicloConsultaService {
    private final JdbcTemplate sql;
    private final OwnershipService ownership;
    public CicloConsultaService(JdbcTemplate sql,OwnershipService ownership) { this.sql=sql;this.ownership=ownership; }
    private static final String DETAIL="""
        select jsonb_build_object('execucao',to_jsonb(e),
          'materias',coalesce((select jsonb_agg(to_jsonb(em) order by em.ordem) from execucao_materia em where em.execucao_id=e.id_execucao),'[]'::jsonb),
          'sessoes',coalesce((select jsonb_agg(to_jsonb(s) order by s.ordem) from sessao_ciclo s where s.execucao_id=e.id_execucao),'[]'::jsonb))
        from execucao_ciclo e
        """;
    public Optional<String> atual() {
        var rows=sql.queryForList("""
            select jsonb_build_object('ciclo',to_jsonb(c),
              'materias',coalesce((select jsonb_agg(jsonb_build_object('vinculo',to_jsonb(cm),'nome',m.nome) order by cm.ordem)
                 from ciclo_materia cm join materia m on m.idmateria=cm.materia_id where cm.ciclo_id=c.id_ciclo),'[]'::jsonb),
              'execucao',(
            """+DETAIL+" where e.ciclo_id=c.id_ciclo and e.status='EM_ANDAMENTO'))::text from ciclo c where c.usuario_id=? and c.ativo",String.class,ownership.idUsuarioAutenticado());
        return rows.stream().findFirst();
    }
    public String execucao(long id) {
        var rows=sql.queryForList("select detail::text from ("+DETAIL+" join ciclo c on c.id_ciclo=e.ciclo_id where e.id_execucao=? and c.usuario_id=?) q(detail)",String.class,id,ownership.idUsuarioAutenticado());
        if(rows.isEmpty()) throw new CicloException("EXECUCAO_NAO_ENCONTRADA",404); return rows.getFirst();
    }
    /** Both execution snapshots use one statement, including nullable subject references. */
    public String conclusao(long execution,Long next) {
        long uid=ownership.idUsuarioAutenticado();
        return sql.queryForObject("select jsonb_build_object('execucao',("+DETAIL+
            " join ciclo c on c.id_ciclo=e.ciclo_id where e.id_execucao=? and c.usuario_id=?),'proximaExecucao',("+DETAIL+
            " join ciclo c on c.id_ciclo=e.ciclo_id where e.id_execucao=? and c.usuario_id=?))::text",String.class,execution,uid,next,uid);
    }
    private void pagina(int page,int size) { if(page<0 || size<1 || size>50) throw new CicloException("PAGINA_INVALIDA",400,Map.of("page",page,"size",size)); }
    public String historico(int page,int size) {
        pagina(page,size);
        return sql.queryForObject("""
            with owned as (select * from ciclo where usuario_id=?),
            items as (select * from owned order by arquivado_em desc nulls first,id_ciclo desc limit ? offset ?)
            select jsonb_build_object('totalElements',(select count(*) from owned),'content',coalesce(
              (select jsonb_agg(to_jsonb(i) || jsonb_build_object('total_execucoes',(select count(*) from execucao_ciclo e where e.ciclo_id=i.id_ciclo),'ultima_execucao_em',(select iniciada_em from execucao_ciclo e where e.ciclo_id=i.id_ciclo order by numero desc limit 1),'ultima_execucao_numero',(select numero from execucao_ciclo e where e.ciclo_id=i.id_ciclo order by numero desc limit 1)) order by i.arquivado_em desc nulls first,i.id_ciclo desc) from items i),'[]'::jsonb))::text
            """,String.class,ownership.idUsuarioAutenticado(),size,(long)page*size);
    }
    public String execucoes(long ciclo,int page,int size) {
        pagina(page,size);
        var rows=sql.queryForList("""
            select jsonb_build_object('totalElements',(select count(*) from execucao_ciclo where ciclo_id=c.id_ciclo),
              'content',coalesce((select jsonb_agg(to_jsonb(i) order by i.numero desc,i.id_execucao desc) from
                (select e.*,(select count(*) from sessao_ciclo s where s.execucao_id=e.id_execucao and s.concluida_em is not null) as sessoes_concluidas
                 from execucao_ciclo e where e.ciclo_id=c.id_ciclo order by e.numero desc,e.id_execucao desc limit ? offset ?) i),'[]'::jsonb))::text
            from ciclo c where c.id_ciclo=? and c.usuario_id=?
            """,String.class,size,(long)page*size,ciclo,ownership.idUsuarioAutenticado());
        if(rows.isEmpty()) throw new CicloException("CICLO_NAO_ENCONTRADO",404);return rows.getFirst();
    }
}

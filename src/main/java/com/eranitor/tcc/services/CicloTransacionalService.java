package com.eranitor.tcc.services;

import com.eranitor.tcc.domain.ciclo.*;
import java.math.BigInteger;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** One attempt only. The facade owns retries after this transaction has rolled back. */
@Service
@Transactional(isolation=Isolation.READ_COMMITTED, propagation=Propagation.REQUIRES_NEW)
public class CicloTransacionalService {
    private final JdbcTemplate sql;
    private final AlocadorCiclo engine=new AlocadorCiclo();
    public CicloTransacionalService(JdbcTemplate sql) { this.sql=sql; }
    public record Conclusao(long sessaoId,Instant concluidaEm,long execucaoId,String status,Long proximaExecucao) {}
    // Build the immutable operation result while the root lock is still held.
    // The Spring proxy commits (including deferred constraints) before exposing it.
    public <T> T criarComResposta(long uid, ConfiguracaoCiclo config, java.util.function.Supplier<T> response) {
        criar(uid,config); return response.get();
    }
    public <T> T substituirComResposta(long uid, ConfiguracaoCiclo config, java.util.function.Supplier<T> response) {
        substituir(uid,config); return response.get();
    }
    public <T> T concluirComResposta(long uid, long sessao, java.util.function.Function<Conclusao,T> response) {
        return response.apply(concluir(uid,sessao));
    }
    private Map<String,Object> one(String query,String error,Object... args) {
        var rows=sql.queryForList(query,args); if(rows.isEmpty()) throw new CicloException(error,404); return rows.getFirst();
    }
    private long number(Map<String,Object> row,String key) { return ((Number)row.get(key)).longValue(); }
    private long id(String query,Object... args) { return Objects.requireNonNull(sql.queryForObject(query,Long.class,args)); }
    private Map<String,Object> atual(long uid) { return one("select * from ciclo where usuario_id=? and ativo for update","CICLO_NAO_ENCONTRADO",uid); }
    private List<Map<String,Object>> materias(long ciclo) {
        return sql.queryForList("select cm.*,m.nome from ciclo_materia cm join materia m on m.idmateria=cm.materia_id where ciclo_id=? order by ordem",ciclo);
    }
    private void validar(long uid,ConfiguracaoCiclo config) {
        // Root first, then subject IDs ascending. SHARE also blocks non-key activity updates;
        // a foreign key's KEY SHARE would only stabilize identity. Keep payload order intact.
        var ordenadas=config.materias().stream()
                .sorted(Comparator.comparingLong(ConfiguracaoCiclo.Item::materiaId)).toList();
        for(var item:ordenadas) {
            var encontrada=sql.queryForList("select idmateria from materia where idmateria=? and usuario_idusuario=? and ativa for share",
                    Long.class,item.materiaId(),uid);
            if(encontrada.isEmpty()) throw new CicloException("MATERIA_NAO_ENCONTRADA",404,Map.of("materiaId",item.materiaId()));
        }
    }
    private void vincular(long ciclo,long uid,ConfiguracaoCiclo config) {
        int ordem=0; for(var item:config.materias()) sql.update("insert into ciclo_materia(ciclo_id,usuario_id,materia_id,ordem,dificuldade,conteudo) values(?,?,?,?,?,?)",ciclo,uid,item.materiaId(),ordem++,item.dificuldade(),item.conteudo());
    }
    public long criar(long uid,ConfiguracaoCiclo config) {
        var existing=sql.queryForList("select id_ciclo from ciclo where usuario_id=? and ativo",uid);
        if(!existing.isEmpty()) throw new CicloException("CICLO_JA_ATIVO",409,Map.of("cicloId",existing.getFirst().get("id_ciclo")));
        long ciclo=id("insert into ciclo(usuario_id,disponibilidade_horas) values(?,?) returning id_ciclo",uid,config.disponibilidadeHoras());
        validar(uid,config);
        vincular(ciclo,uid,config); gerar(one("select * from ciclo where id_ciclo=?","CICLO_NAO_ENCONTRADO",ciclo)); return ciclo;
    }
    public long substituir(long uid,ConfiguracaoCiclo config) {
        var root=atual(uid); long ciclo=number(root,"id_ciclo"); validar(uid,config); var old=materias(ciclo);
        var items=old.stream().map(x->new ConfiguracaoCiclo.Item(number(x,"materia_id"),(int)number(x,"dificuldade"),(int)number(x,"conteudo"))).toList();
        if(number(root,"disponibilidade_horas")==config.disponibilidadeHoras() && items.equals(config.materias())) return ciclo;
        boolean epoch=number(root,"disponibilidade_horas")!=config.disponibilidadeHoras() || !new HashSet<>(items).equals(new HashSet<>(config.materias()));
        // Ensure microsecond-distinct epochs even when two writes share a clock tick.
        sql.update("update ciclo set disponibilidade_horas=?,versao_config=versao_config+1,epoca_inicio_em=case when ? then greatest(clock_timestamp(),epoca_inicio_em+interval '1 microsecond') else epoca_inicio_em end where id_ciclo=?",config.disponibilidadeHoras(),epoch,ciclo);
        sql.update("delete from ciclo_materia where ciclo_id=?",ciclo); vincular(ciclo,uid,config); return ciclo;
    }
    private long gerar(Map<String,Object> root) {
        long ciclo=number(root,"id_ciclo"); var epoch=root.get("epoca_inicio_em");
        // Cast before aggregation. Never accumulate epoch history in a primitive long.
        var ordinal=Objects.requireNonNull(sql.queryForObject("select coalesce(sum(1::numeric),0)+1 from execucao_ciclo where ciclo_id=? and epoca_inicio_em=?",java.math.BigDecimal.class,ciclo,epoch)).toBigIntegerExact();
        var source=materias(ciclo); var inputs=new ArrayList<AlocadorCiclo.Materia>();
        for(var x:source) {
            long materia=number(x,"materia_id");
            var previous=Objects.requireNonNull(sql.queryForObject("select coalesce(sum(em.sessoes_planejadas::numeric),0) from execucao_materia em join execucao_ciclo e on e.id_execucao=em.execucao_id where e.ciclo_id=? and e.epoca_inicio_em=? and em.materia_id=?",java.math.BigDecimal.class,ciclo,epoch,materia)).toBigIntegerExact();
            inputs.add(new AlocadorCiclo.Materia(materia,(int)number(x,"ordem"),(int)number(x,"peso"),previous));
        }
        int n=(int)number(root,"disponibilidade_horas"); var allocation=engine.alocar(n,ordinal,inputs);
        long execution=id("insert into execucao_ciclo(ciclo_id,numero,versao_config,epoca_inicio_em,disponibilidade_horas) select ?,coalesce(max(numero),0)+1,?,?,? from execucao_ciclo where ciclo_id=? returning id_execucao",ciclo,root.get("versao_config"),epoch,n,ciclo);
        var snapshots=new HashMap<Long,Long>();
        for(var p:allocation.parcelas()) {
            var x=source.get(p.materia().ordem());
            snapshots.put(p.materia().id(),id("insert into execucao_materia(execucao_id,materia_id,ordem,nome_snapshot,dificuldade_snapshot,conteudo_snapshot,peso_snapshot,meta_sessoes,sessoes_planejadas) values(?,?,?,?,?,?,?,?,?) returning id_execucao_materia",execution,p.materia().id(),p.materia().ordem(),x.get("nome"),x.get("dificuldade"),x.get("conteudo"),p.materia().peso(),p.meta().paraPersistencia(),p.sessoes()));
        }
        int order=0; for(long materia:allocation.ordemSessoes()) sql.update("insert into sessao_ciclo(execucao_id,execucao_materia_id,ordem) values(?,?,?)",execution,snapshots.get(materia),order++);
        sql.update("update execucao_ciclo set composicao_selada=true where id_execucao=?",execution); return execution;
    }
    public Conclusao concluir(long uid,long sessao) {
        var discovery=one("select e.ciclo_id,e.id_execucao from sessao_ciclo s join execucao_ciclo e on e.id_execucao=s.execucao_id join ciclo c on c.id_ciclo=e.ciclo_id where s.id_sessao=? and c.usuario_id=?","SESSAO_NAO_ENCONTRADA",sessao,uid);
        long ciclo=number(discovery,"ciclo_id"),execution=number(discovery,"id_execucao");
        var root=one("select * from ciclo where id_ciclo=? and usuario_id=? for update","SESSAO_NAO_ENCONTRADA",ciclo,uid);
        var e=one("select * from execucao_ciclo where id_execucao=? and ciclo_id=? for update","SESSAO_NAO_ENCONTRADA",execution,ciclo);
        var s=one("select * from sessao_ciclo where id_sessao=? and execucao_id=? for update","SESSAO_NAO_ENCONTRADA",sessao,execution);
        if(s.get("concluida_em")==null) {
            if(!"EM_ANDAMENTO".equals(e.get("status"))) throw new CicloException("EXECUCAO_ENCERRADA",409,Map.of("status",e.get("status")));
            if(!Boolean.TRUE.equals(root.get("ativo"))) throw new CicloException("CICLO_ARQUIVADO",409);
            if(sql.update("update sessao_ciclo set concluida_em=clock_timestamp() where id_sessao=? and concluida_em is null",sessao)!=1) throw new IllegalStateException("Completion lost");
            if(id("select count(*) from sessao_ciclo where execucao_id=? and concluida_em is null",execution)==0) {
                sql.update("update execucao_ciclo set status='CONCLUIDA',encerrada_em=clock_timestamp() where id_execucao=?",execution); gerar(root);
            }
        }
        var result=one("select s.concluida_em,e.status from sessao_ciclo s join execucao_ciclo e on e.id_execucao=s.execucao_id where s.id_sessao=?","SESSAO_NAO_ENCONTRADA",sessao);
        var next=sql.queryForList("select id_execucao from execucao_ciclo where ciclo_id=? and numero=?",ciclo,number(e,"numero")+1);
        return new Conclusao(sessao,((Timestamp)result.get("concluida_em")).toInstant(),execution,(String)result.get("status"),next.isEmpty()?null:number(next.getFirst(),"id_execucao"));
    }
    public void arquivar(long uid,boolean descartar) {
        var root=atual(uid); long ciclo=number(root,"id_ciclo");
        var open=sql.queryForList("select * from execucao_ciclo where ciclo_id=? and status='EM_ANDAMENTO' order by id_execucao for update",ciclo);
        if(!open.isEmpty()) {
            long execution=number(open.getFirst(),"id_execucao");
            if(!descartar) throw new CicloException("EXECUCAO_EM_ANDAMENTO",409,Map.of("sessoesPendentes",id("select count(*) from sessao_ciclo where execucao_id=? and concluida_em is null",execution)));
            sql.update("update execucao_ciclo set status='INTERROMPIDA',encerrada_em=clock_timestamp() where id_execucao=?",execution);
        }
        String snapshot=sql.queryForObject("select jsonb_build_object('schema',1,'disponibilidadeHoras',c.disponibilidade_horas,'versaoConfig',c.versao_config,'materias',coalesce((select jsonb_agg(jsonb_build_object('materiaId',cm.materia_id,'nome',m.nome,'ordem',cm.ordem,'dificuldade',cm.dificuldade,'conteudo',cm.conteudo,'peso',cm.peso) order by cm.ordem) from ciclo_materia cm join materia m on m.idmateria=cm.materia_id where cm.ciclo_id=c.id_ciclo),'[]'::jsonb))::text from ciclo c where c.id_ciclo=?",String.class,ciclo);
        sql.update("delete from ciclo_materia where ciclo_id=?",ciclo);
        sql.update("update ciclo set ativo=false,arquivado_em=clock_timestamp(),config_arquivada=?::jsonb where id_ciclo=?",snapshot,ciclo);
    }
}

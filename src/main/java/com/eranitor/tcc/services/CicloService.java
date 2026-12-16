package com.eranitor.tcc.services;

import com.eranitor.tcc.domain.ciclo.*;
import com.eranitor.tcc.infra.security.OwnershipService;
import java.sql.SQLException;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;

/** JWT identity is obtained once per operation; all retries occur outside failed transactions. */
@Service
public class CicloService {
    private final OwnershipService ownership;
    private final CicloTransacionalService transactions;
    public CicloService(OwnershipService ownership,CicloTransacionalService transactions) { this.ownership=ownership;this.transactions=transactions; }
    public long criar(ConfiguracaoCiclo config) { long uid=ownership.idUsuarioAutenticado();return tentar(()->transactions.criar(uid,config)); }
    public long substituir(ConfiguracaoCiclo config) { long uid=ownership.idUsuarioAutenticado();return tentar(()->transactions.substituir(uid,config)); }
    public CicloTransacionalService.Conclusao concluir(long sessao) { long uid=ownership.idUsuarioAutenticado();return tentar(()->transactions.concluir(uid,sessao)); }
    public <T> T criarComResposta(ConfiguracaoCiclo config, Supplier<T> response) { long uid=ownership.idUsuarioAutenticado();return tentar(()->transactions.criarComResposta(uid,config,response)); }
    public <T> T substituirComResposta(ConfiguracaoCiclo config, Supplier<T> response) { long uid=ownership.idUsuarioAutenticado();return tentar(()->transactions.substituirComResposta(uid,config,response)); }
    public <T> T concluirComResposta(long sessao, java.util.function.Function<CicloTransacionalService.Conclusao,T> response) { long uid=ownership.idUsuarioAutenticado();return tentar(()->transactions.concluirComResposta(uid,sessao,response)); }
    public void arquivar(boolean descartar) { long uid=ownership.idUsuarioAutenticado();tentar(()->{transactions.arquivar(uid,descartar);return null;}); }
    private static String constraint(SQLException sql) {
        // PostgreSQL's structured diagnostics without a compile-time driver dependency.
        try {
            Object diagnostic=sql.getClass().getMethod("getServerErrorMessage").invoke(sql);
            return diagnostic==null?null:(String)diagnostic.getClass().getMethod("getConstraint").invoke(diagnostic);
        } catch(ReflectiveOperationException ignored) { return null; }
    }
    static <T> T tentar(Supplier<T> operation) {
        for(int attempt=0;;attempt++) {
            try { return operation.get(); }
            catch(RuntimeException ex) {
                SQLException sql=null;
                for(Throwable cause=ex;cause!=null;cause=cause.getCause()) if(cause instanceof SQLException found) { sql=found;break; }
                if(sql==null) throw ex;
                String state=sql.getSQLState();
                boolean transientState=Set.of("40001","40P01").contains(state==null?"":state);
                // Only known structural uniqueness conflicts can be resolved by redoing discovery.
                String constraint=constraint(sql);
                boolean unique="23505".equals(state) && Set.of("uq_ciclo_ativo_usuario","uq_execucao_em_andamento","execucao_ciclo_ciclo_id_numero_key").contains(constraint==null?"":constraint);
                if(!transientState && !unique) {
                    if("23505".equals(state)) throw new CicloException("CONFLITO_CONCORRENCIA",409);
                    throw ex;
                }
                if(attempt==2) throw new CicloException("CONFLITO_CONCORRENCIA",409);
                try { Thread.sleep(10L*(attempt+1)); }
                catch(InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new CicloException("CONFLITO_CONCORRENCIA",409); }
            }
        }
    }
}

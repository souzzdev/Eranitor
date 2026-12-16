package com.eranitor.tcc.testinfra;

import com.eranitor.tcc.services.*;
import com.eranitor.tcc.domain.ciclo.*;
import com.eranitor.tcc.dto.MateriaDTO;
import com.eranitor.tcc.mapper.*;
import com.eranitor.tcc.repository.MateriaRepository;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static com.eranitor.tcc.testinfra.CicloDomainPostgresIT.*;
import static com.eranitor.tcc.testinfra.PersistencePostgresIT.execute;
import static com.eranitor.tcc.testinfra.PersistencePostgresIT.number;

/** F-01 regressions against real PostgreSQL, legacy JPA services and unchanged V1–V4. */
class CicloReviewPostgresIT {
    @Configuration @EnableJpaRepositories(basePackageClasses=MateriaRepository.class)
    static class LegacyRepositories {}
    static AnnotationConfigApplicationContext legacyContext;
    static MateriaService legacy;
    @BeforeAll static void setup() throws Exception {
        CicloDomainPostgresIT.start();
        try {
            legacyContext=new AnnotationConfigApplicationContext();legacyContext.setParent(context);
            legacyContext.register(LegacyRepositories.class,MapperConfig.class,MateriaMapper.class,MateriaService.class);
            legacyContext.refresh();legacy=legacyContext.getBean(MateriaService.class);
        } catch(Exception|Error ex) {if(legacyContext!=null)legacyContext.close();CicloDomainPostgresIT.stop();throw ex;}
    }
    @AfterAll static void cleanup() {try{if(legacyContext!=null)legacyContext.close();}finally{CicloDomainPostgresIT.stop();}}
    static TransactionTemplate transaction() {
        var tx=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);return tx;
    }
    static void logout() {org.springframework.security.core.context.SecurityContextHolder.clearContext();}
    static void await(CountDownLatch latch) {
        try {assertTrue(latch.await(15,TimeUnit.SECONDS),"Deterministic transaction barrier timed out");}
        catch(InterruptedException ex){Thread.currentThread().interrupt();throw new IllegalStateException(ex);}
    }
    static void awaitBlocked(long waiter,long blocker,Future<?> pending) throws Exception {
        try(var observer=db.migrationConnection()) {
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
            while(System.nanoTime()<deadline) {
                if(number(observer,"select count(*) from unnest(pg_blocking_pids("+waiter+")) p where p="+blocker)>0)return;
                assertFalse(pending.isDone(),"Writer completed before the required conflicting row lock was observed");
                Thread.sleep(10);
            }
            fail("Expected a PostgreSQL wait for the identified blocking transaction");
        }
    }
    static final class ValidationGate extends JdbcTemplate {
        final long target;
        final CountDownLatch validated=new CountDownLatch(1),resume=new CountDownLatch(1);
        final List<Long> lockedIds=new ArrayList<>(),linkedIds=new ArrayList<>();
        volatile long pid,transactionId;
        ValidationGate(long target) {super(context.getBean(DataSource.class));this.target=target;}
        private void pause(long id) {
            if(id!=target)return;
            pid=super.queryForObject("select pg_backend_pid()",Long.class);
            transactionId=super.queryForObject("select txid_current()",Long.class);
            validated.countDown();await(resume);
        }
        @Override public <T> T queryForObject(String query,Class<T> type,Object... args) {
            T result=super.queryForObject(query,type,args);
            // Also recognizes the original implementation to prove this regression was red before the fix.
            if(query.startsWith("select count(*) from materia where") && ((Number)result).longValue()==1)pause(((Number)args[0]).longValue());
            return result;
        }
        @Override public <T> List<T> queryForList(String query,Class<T> type,Object... args) {
            var result=super.queryForList(query,type,args);
            if(query.startsWith("select idmateria from materia where") && query.endsWith("for share") && !result.isEmpty()) {
                long id=((Number)args[0]).longValue();lockedIds.add(id);pause(id);
            }
            return result;
        }
        @Override public int update(String query,Object... args) {
            if(query.startsWith("insert into ciclo_materia(")) {
                long id=((Number)args[2]).longValue();linkedIds.add(id);
                assertEquals(1,super.queryForObject("select count(*) from materia where idmateria=? and usuario_idusuario=? and ativa",Long.class,id,args[1]),"Activity and ownership must remain valid at association");
            }
            return super.update(query,args);
        }
    }
    static Object mutate(long uid,long subject,long otherOwner,String mutation) {
        login(uid);
        try {
            if(mutation.equals("delete"))legacy.deleteMateria(subject);
            else if(mutation.equals("owner"))sql.update("update materia set usuario_idusuario=? where idmateria=?",otherOwner,subject);
            else legacy.updateMateria(new MateriaDTO(mutation.equals("rename")?"renamed":"target",!mutation.equals("inactive"),mutation.equals("difficulty")?5:3),uid,subject);
            // Repository save/delete can defer DML until commit. Force it before signalling a held writer.
            org.springframework.orm.jpa.SharedEntityManagerCreator.createSharedEntityManager(context.getBean(jakarta.persistence.EntityManagerFactory.class)).flush();
            return true;
        } finally {logout();}
    }
    static CicloException businessFailure(Future<?> future) throws Exception {
        var ex=assertThrows(ExecutionException.class,()->future.get(15,TimeUnit.SECONDS));
        for(Throwable cause=ex;cause!=null;cause=cause.getCause())if(cause instanceof CicloException business)return business;
        throw new AssertionError("Expected a domain error after a completed rollback",ex);
    }
    static void assertRolledBack(long uid,long cycle,long original) {
        assertEquals(cycle==0?0:1,value("select count(*) from ciclo where usuario_id=?",uid));
        if(cycle!=0) {
            assertEquals(1,value("select versao_config from ciclo where id_ciclo=?",cycle));
            assertEquals(original,value("select materia_id from ciclo_materia where ciclo_id=?",cycle));
            assertEquals(1,value("select count(*) from execucao_ciclo where ciclo_id=?",cycle));
        }
    }
    @Test void cycleWinsAndLegacyMutationWaitsUntilCommit() throws Exception {
        for(int repetition=0;repetition<2;repetition++) for(boolean replace:List.of(false,true)) for(String mutation:List.of("inactive","rename","difficulty","delete","owner")) {
            var a=owner(2);sql.update("update materia set nome='target' where idmateria=?",a[2]);long otherOwner=owner(1)[0];
            long oldCycle=replace?tx.criar(a[0],config(1,a[1])):0;
            var gate=new ValidationGate(a[2]);var probe=new CicloTransacionalService(gate);
            try(var pool=Executors.newFixedThreadPool(2)) {
                var operation=pool.submit(()->transaction().execute(status->replace?probe.substituir(a[0],config(1,a[2])):probe.criar(a[0],config(1,a[2]))));
                var started=new CountDownLatch(1);var writerPid=new java.util.concurrent.atomic.AtomicLong();
                Future<?> writer=null;
                try {
                    await(gate.validated);
                    writer=pool.submit(()->transaction().execute(status->{
                        writerPid.set(value("select pg_backend_pid()"));assertNotEquals(gate.transactionId,value("select txid_current()"));started.countDown();
                        return mutate(a[0],a[2],otherOwner,mutation);
                    }));
                    await(started);assertNotEquals(gate.pid,writerPid.get());awaitBlocked(writerPid.get(),gate.pid,writer);
                } finally {gate.resume.countDown();}
                long cycle=operation.get(15,TimeUnit.SECONDS);
                assertEquals(List.of(a[2]),gate.lockedIds);assertEquals(List.of(a[2]),gate.linkedIds);
                if(Set.of("delete","owner").contains(mutation)) {
                    var completedWriter=writer;var ex=assertThrows(ExecutionException.class,()->writerResult(completedWriter));assertEquals("23503",state(ex));
                    assertEquals(a[0],value("select usuario_idusuario from materia where idmateria=?",a[2]));
                } else assertEquals(true,writer.get(15,TimeUnit.SECONDS));
                assertEquals(6,value("select peso from ciclo_materia where ciclo_id=?",cycle));
                assertEquals(1,value("select count(*) from ciclo_materia cm join materia m on m.idmateria=cm.materia_id and m.usuario_idusuario=cm.usuario_id where cm.ciclo_id=?",cycle));
                if(mutation.equals("inactive"))assertEquals(1,value("select count(*) from materia where idmateria=? and not ativa",a[2]),"Deactivation after cycle commit remains legitimate");
                if(!replace)assertEquals("target",sql.queryForObject("select nome_snapshot from execucao_materia where materia_id=?",String.class,a[2]));
                else assertEquals(a[1],value("select materia_id from execucao_materia where execucao_id=(select id_execucao from execucao_ciclo where ciclo_id=?)",oldCycle));
            }
        }
    }
    static Object writerResult(Future<?> future) throws Exception {return future.get(15,TimeUnit.SECONDS);}
    @Test void legacyMutationWinsAndValidationRechecksAfterWaiting() throws Exception {
        for(boolean replace:List.of(false,true)) for(String mutation:List.of("inactive","delete","owner")) {
            var a=owner(2);sql.update("update materia set nome='target' where idmateria=?",a[2]);long otherOwner=owner(1)[0];
            long oldCycle=replace?tx.criar(a[0],config(1,a[1])):0;
            var written=new CountDownLatch(1);var commit=new CountDownLatch(1);var writerPid=new java.util.concurrent.atomic.AtomicLong();var readerPid=new java.util.concurrent.atomic.AtomicLong();
            try(var pool=Executors.newFixedThreadPool(2)) {
                var writer=pool.submit(()->transaction().execute(status->{
                    writerPid.set(value("select pg_backend_pid()"));mutate(a[0],a[2],otherOwner,mutation);written.countDown();await(commit);return true;
                }));
                await(written);
                var started=new CountDownLatch(1);
                var operation=pool.submit(()->transaction().execute(status->{
                    readerPid.set(value("select pg_backend_pid()"));started.countDown();
                    return replace?new CicloTransacionalService(sql).substituir(a[0],config(1,a[2])):new CicloTransacionalService(sql).criar(a[0],config(1,a[2]));
                }));
                try {await(started);awaitBlocked(readerPid.get(),writerPid.get(),operation);}finally{commit.countDown();}
                assertEquals(true,writer.get(15,TimeUnit.SECONDS));var failure=businessFailure(operation);
                assertEquals("MATERIA_NAO_ENCONTRADA",failure.code());assertEquals(404,failure.status());assertEquals(a[2],failure.details().get("materiaId"));
                assertRolledBack(a[0],oldCycle,a[1]);
            }
        }
    }
    @Test void locksAreAscendingButConfigurationAndAllocationKeepPayloadOrder() throws Exception {
        var a=owner(3);var gate=new ValidationGate(-1);var probe=new CicloTransacionalService(gate);
        long cycle=transaction().execute(status->probe.criar(a[0],config(1,a[3],a[1],a[2])));
        assertEquals(List.of(a[1],a[2],a[3]),gate.lockedIds);
        assertEquals(List.of(a[3],a[1],a[2]),gate.linkedIds);
        assertEquals(List.of(a[3],a[1],a[2]),sql.queryForList("select materia_id from ciclo_materia where ciclo_id=? order by ordem",Long.class,cycle));
        assertEquals(a[3],value("select materia_id from execucao_materia where execucao_id=(select id_execucao from execucao_ciclo where ciclo_id=?) and sessoes_planejadas=1",cycle));
        gate.lockedIds.clear();gate.linkedIds.clear();
        transaction().execute(status->probe.substituir(a[0],config(1,a[2],a[3],a[1])));
        assertEquals(List.of(a[1],a[2],a[3]),gate.lockedIds);assertEquals(List.of(a[2],a[3],a[1]),gate.linkedIds);
        assertEquals(List.of(a[2],a[3],a[1]),sql.queryForList("select materia_id from ciclo_materia where ciclo_id=? order by ordem",Long.class,cycle));
    }
    @Test void concurrentCreationWithInversePayloadsRespectsSingleActiveCycle() throws Exception {
        var a=owner(2);var gate=new ValidationGate(a[2]);var probe=new CicloTransacionalService(gate);
        try(var pool=Executors.newFixedThreadPool(2);var observer=db.migrationConnection()) {
            var first=pool.submit(()->transaction().execute(status->probe.criar(a[0],config(1,a[2],a[1]))));
            var started=new CountDownLatch(1);Future<String> second=null;
            try {
                await(gate.validated);
                second=pool.submit(()->{login(a[0]);started.countDown();try{service.criar(config(1,a[1],a[2]));return "unexpected";}catch(CicloException ex){return ex.code();}finally{logout();}});
                await(started);long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);boolean blocked=false;
                while(System.nanoTime()<deadline) {
                    if(number(observer,"select count(*) from pg_stat_activity where usename='smoke_runtime' and "+gate.pid+"=any(pg_blocking_pids(pid))")>0){blocked=true;break;}
                    assertFalse(second.isDone());Thread.sleep(10);
                }
                assertTrue(blocked,"The competing root insert must wait before any subject validation");
            }finally{gate.resume.countDown();}
            long cycle=first.get(15,TimeUnit.SECONDS);assertEquals("CICLO_JA_ATIVO",second.get(15,TimeUnit.SECONDS));
            assertEquals(List.of(a[1],a[2]),gate.lockedIds);
            assertEquals(List.of(a[2],a[1]),sql.queryForList("select materia_id from ciclo_materia where ciclo_id=? order by ordem",Long.class,cycle));
            assertEquals(1,value("select count(*) from ciclo where usuario_id=? and ativo",a[0]));
        }
    }
    @Test void sameOwnerHistoricalAndActiveCyclesShareSubjectsWithoutLockInversion() throws Exception {
        var a=owner(2);long archived=tx.criar(a[0],config(2,a[1],a[2]));long completed=session(archived,0);
        var before=tx.concluir(a[0],completed);tx.arquivar(a[0],true);
        long active=tx.criar(a[0],config(1,a[2],a[1]));
        // Both valid roots are held concurrently; then each service reacquires its own root.
        // The historical replay takes execution/session locks, while replacement takes subjects.
        var rootsHeld=new CountDownLatch(2);var proceed=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            var replay=pool.submit(()->transaction().execute(status->{
                sql.queryForObject("select id_ciclo from ciclo where id_ciclo=? for update",Long.class,archived);
                rootsHeld.countDown();await(proceed);return new CicloTransacionalService(sql).concluir(a[0],completed);
            }));
            var replace=pool.submit(()->transaction().execute(status->{
                sql.queryForObject("select id_ciclo from ciclo where id_ciclo=? for update",Long.class,active);
                rootsHeld.countDown();await(proceed);return new CicloTransacionalService(sql).substituir(a[0],config(1,a[1],a[2]));
            }));
            try{await(rootsHeld);}finally{proceed.countDown();}
            var replayed=replay.get(15,TimeUnit.SECONDS);
            assertEquals(before.concluidaEm(),replayed.concluidaEm());assertEquals(before.execucaoId(),replayed.execucaoId());assertEquals("INTERROMPIDA",replayed.status());
            assertEquals(active,replace.get(15,TimeUnit.SECONDS));
        }
        assertEquals(List.of(a[1],a[2]),sql.queryForList("select materia_id from ciclo_materia where ciclo_id=? order by ordem",Long.class,active));
        assertEquals(List.of(a[1],a[2]),sql.queryForList("select materia_id from execucao_materia where execucao_id=? order by ordem",Long.class,before.execucaoId()));
        assertEquals(1,value("select count(*) from ciclo where usuario_id=? and ativo",a[0]));
    }
    @Test void validationFailureRollsBackNewRootOrReplacementAndReleasesPartialLocks() throws Exception {
        for(boolean replace:List.of(false,true)) {
            var a=owner(2);long cycle=replace?tx.criar(a[0],config(1,a[1])):0;
            long absent=Long.MAX_VALUE;
            var ex=assertThrows(CicloException.class,()->transaction().execute(status->replace?new CicloTransacionalService(sql).substituir(a[0],config(1,absent,a[2])):new CicloTransacionalService(sql).criar(a[0],config(1,absent,a[2]))));
            assertEquals("MATERIA_NAO_ENCONTRADA",ex.code());assertRolledBack(a[0],cycle,a[1]);
            try(var c=db.runtimeConnection()) {execute(c,"set lock_timeout='2s'");execute(c,"update smoke.materia set ativa=false where idmateria="+a[2]);}
        }
    }
    public static class CreationRetry extends CicloTransacionalService {
        final String state;final JdbcTemplate jdbc;final List<Long> transactions=new ArrayList<>();
        CreationRetry(JdbcTemplate jdbc,String state){super(jdbc);this.jdbc=jdbc;this.state=state;}
        @Override public long criar(long uid,ConfiguracaoCiclo config) {
            transactions.add(jdbc.queryForObject("select txid_current()",Long.class));long cycle=super.criar(uid,config);
            if(transactions.size()<3)jdbc.execute("DO $$ BEGIN RAISE EXCEPTION 'synthetic creation retry' USING ERRCODE='"+state+"'; END $$");return cycle;
        }
    }
    @Test void creationRetriesReleaseShareLocksAndRepeatWholeTransaction() throws Exception {
        for(String state:List.of("40001","40P01")) {
            var a=owner(2);login(a[0]);var target=new CreationRetry(sql,state);
            var factory=new org.springframework.aop.framework.ProxyFactory(target);
            factory.addAdvice(new org.springframework.transaction.interceptor.TransactionInterceptor(context.getBean(PlatformTransactionManager.class),new org.springframework.transaction.annotation.AnnotationTransactionAttributeSource()));
            var facade=new CicloService(context.getBean(com.eranitor.tcc.infra.security.OwnershipService.class),(CicloTransacionalService)factory.getProxy());
            long cycle;try{cycle=facade.criar(config(1,a[2],a[1]));}finally{logout();}
            assertEquals(3,target.transactions.size());assertEquals(3,new HashSet<>(target.transactions).size());
            assertEquals(1,value("select count(*) from ciclo where usuario_id=?",a[0]));assertEquals(1,value("select count(*) from execucao_ciclo where ciclo_id=?",cycle));
            try(var c=db.runtimeConnection()) {execute(c,"set lock_timeout='2s'");execute(c,"update smoke.materia set ativa=false where idmateria="+a[2]);}
        }
    }
    @Test void keyShareDoesNotProtectActivityButShareBlocksNonKeyUpdate() throws Exception {
        for(String mode:List.of("KEY SHARE","SHARE")) {
            var a=owner(1);
            try(var guard=db.runtimeConnection();var observer=db.migrationConnection();var pool=Executors.newSingleThreadExecutor()) {
                guard.setAutoCommit(false);execute(guard,"select idmateria from smoke.materia where idmateria="+a[1]+" for "+mode);
                var started=new CountDownLatch(1);var writerPid=new java.util.concurrent.atomic.AtomicLong();
                var future=pool.submit(()->transaction().execute(status->{
                    writerPid.set(value("select pg_backend_pid()"));started.countDown();
                    login(a[0]);try {legacy.updateMateria(new MateriaDTO("fixture",false,3),a[0],a[1]);}finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}
                    return true;
                }));
                try {
                    assertTrue(started.await(10,TimeUnit.SECONDS));
                    if(mode.equals("KEY SHARE")) assertTrue(future.get(10,TimeUnit.SECONDS));
                    else {
                        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);boolean blocked=false;
                        while(System.nanoTime()<deadline) {
                            if(number(observer,"select cardinality(pg_blocking_pids("+writerPid.get()+"))")>0){blocked=true;break;}Thread.sleep(10);
                        }
                        assertTrue(blocked);assertFalse(future.isDone());
                    }
                } finally {guard.commit();}
                assertTrue(future.get(10,TimeUnit.SECONDS));
                assertEquals(1,value("select count(*) from materia where idmateria=? and not ativa",a[1]));
                System.out.println("REVIEW F01 lock="+mode+" update="+(mode.equals("SHARE")?"WAIT_OBSERVED_THEN_COMMIT":"COMMITTED_WHILE_LOCK_HELD"));
            }
        }
    }
    @Test void aggregateCostAndGroupedQueryEquivalence() throws Exception {
        var a=owner(40);long cycle=tx.criar(a[0],config(1,Arrays.copyOfRange(a,1,a.length)));
        transaction().execute(status->{
            sql.update("update sessao_ciclo set concluida_em=clock_timestamp() where execucao_id=(select id_execucao from execucao_ciclo where ciclo_id=?)",cycle);
            sql.update("update execucao_ciclo set status='CONCLUIDA',encerrada_em=clock_timestamp() where ciclo_id=?",cycle);return null;
        });
        int previous=1;
        for(int executions:new int[]{1,100,1000}) {
            if(executions>previous) {
                final int from=previous+1,to=executions;
                transaction().execute(status->{sql.execute("""
                    DO $fixture$
                    DECLARE i integer;e bigint; BEGIN
                    FOR i IN %d..%d LOOP
                      INSERT INTO smoke.execucao_ciclo(ciclo_id,numero,versao_config,epoca_inicio_em,disponibilidade_horas)
                      SELECT id_ciclo,i,versao_config,epoca_inicio_em,1 FROM smoke.ciclo WHERE id_ciclo=%d RETURNING id_execucao INTO e;
                      INSERT INTO smoke.execucao_materia(execucao_id,materia_id,ordem,nome_snapshot,dificuldade_snapshot,conteudo_snapshot,peso_snapshot,meta_sessoes,sessoes_planejadas)
                      SELECT e,cm.materia_id,cm.ordem,m.nome,cm.dificuldade,cm.conteudo,cm.peso,0.025000,CASE WHEN cm.ordem=(i-1)%%40 THEN 1 ELSE 0 END
                      FROM smoke.ciclo_materia cm JOIN smoke.materia m ON m.idmateria=cm.materia_id WHERE cm.ciclo_id=%d;
                      INSERT INTO smoke.sessao_ciclo(execucao_id,execucao_materia_id,ordem) SELECT e,id_execucao_materia,0 FROM smoke.execucao_materia WHERE execucao_id=e AND sessoes_planejadas=1;
                      UPDATE smoke.execucao_ciclo SET composicao_selada=true WHERE id_execucao=e;
                      UPDATE smoke.sessao_ciclo SET concluida_em=clock_timestamp() WHERE execucao_id=e;
                      UPDATE smoke.execucao_ciclo SET status='CONCLUIDA',encerrada_em=clock_timestamp() WHERE id_execucao=e;
                    END LOOP;END $fixture$;
                    """.formatted(from,to,cycle,cycle));return null;});
            }
            previous=executions;
            try(var c=db.migrationConnection()) {execute(c,"ANALYZE smoke.execucao_ciclo;ANALYZE smoke.execucao_materia");}
            long[] individual=new long[7],grouped=new long[7];
            for(int sample=0;sample<9;sample++) {
                final int run=sample;
                transaction().execute(status->{
                    var epoch=sql.queryForObject("select epoca_inicio_em from ciclo where id_ciclo=?",java.sql.Timestamp.class,cycle);
                    String single="select coalesce(sum(em.sessoes_planejadas::numeric),0) from execucao_materia em join execucao_ciclo e on e.id_execucao=em.execucao_id where e.ciclo_id=? and e.epoca_inicio_em=? and em.materia_id=?";
                    String group="select em.materia_id, sum(em.sessoes_planejadas::numeric) as total from execucao_materia em join execucao_ciclo e on e.id_execucao=em.execucao_id where e.ciclo_id=? and e.epoca_inicio_em=? group by em.materia_id";
                    var expected=new HashMap<Long,java.math.BigDecimal>();
                    long start=System.nanoTime();
                    for(int i=1;i<a.length;i++) expected.put(a[i],sql.queryForObject(single,java.math.BigDecimal.class,cycle,epoch,a[i]));
                    long individualTime=System.nanoTime()-start;
                    start=System.nanoTime();var actual=sql.queryForList(group,cycle,epoch);long groupTime=System.nanoTime()-start;
                    assertEquals(40,actual.size());for(var row:actual)assertEquals(0,expected.get(((Number)row.get("materia_id")).longValue()).compareTo((java.math.BigDecimal)row.get("total")));
                    if(run>=2){individual[run-2]=individualTime;grouped[run-2]=groupTime;}
                    if(run==8) {
                        var planSingle=sql.queryForList("EXPLAIN (ANALYZE,BUFFERS,FORMAT JSON) "+single,String.class,cycle,epoch,a[1]).getFirst();
                        var planGroup=sql.queryForList("EXPLAIN (ANALYZE,BUFFERS,FORMAT JSON) "+group,String.class,cycle,epoch).getFirst();
                        try {java.nio.file.Files.writeString(java.nio.file.Path.of("/tmp/eranitor-review-plan-"+executions+"-single.json"),planSingle);java.nio.file.Files.writeString(java.nio.file.Path.of("/tmp/eranitor-review-plan-"+executions+"-group.json"),planGroup);}
                        catch(java.io.IOException ex){throw new IllegalStateException(ex);}
                    }
                    return null;
                });
            }
            Arrays.sort(individual);Arrays.sort(grouped);
            System.out.printf(java.util.Locale.ROOT,"REVIEW F03 M=40 history=%d rows=%d single_commands=40 group_commands=1 median_single_ms=%.3f median_group_ms=%.3f%n",executions,executions*40,individual[3]/1e6,grouped[3]/1e6);
        }
    }
    static String state(Throwable failure) {for(var c=failure;c!=null;c=c.getCause())if(c instanceof SQLException ex)return ex.getSQLState();return null;}
}

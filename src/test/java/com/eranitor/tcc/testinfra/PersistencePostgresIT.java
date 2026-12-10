package com.eranitor.tcc.testinfra;

import static org.junit.jupiter.api.Assertions.*;
import java.sql.*;
import org.junit.jupiter.api.*;

/** PostgreSQL integrity evidence against the authoritative V1–V4 migration chain. */
class PersistencePostgresIT {
    static PostgresHarness db;
    @BeforeAll static void start() throws Exception {
        db = PostgresHarness.startPersistence();
        try { db.preparePersistence(); } catch (Exception | Error ex) { db.close(); throw ex; }
    }
    @AfterAll static void stop() { if (db != null) db.close(); }
    @Test void fiveModuleTablesExist() throws Exception {
        try (var c = db.migrationConnection()) {
            assertEquals(5, number(c, "SELECT count(*) FROM information_schema.tables WHERE table_schema='smoke' AND table_name IN ('ciclo','ciclo_materia','execucao_ciclo','execucao_materia','sessao_ciclo')"));
        }
    }
    @Test void flywayHistoryValidateAndRepeatedMigrate() throws Exception {
        db.persistenceFlyway().validate();
        assertEquals(0, db.persistenceFlyway().migrate().migrationsExecuted);
        try (var c=db.migrationConnection()) {
            assertEquals(3, number(c,"SELECT count(*) FROM smoke.flyway_schema_history_ciclo WHERE success AND version IN ('2','3','4')"));
            assertEquals(1, number(c,"SELECT count(*) FROM smoke.flyway_schema_history_ciclo WHERE version='1'"));
            assertEquals(17, number(c,"SELECT current_setting('server_version_num')::int/10000"));
        }
    }
    @Test void ownerForeignKeysAndPartialActiveIndex() throws Exception {
        try (var c=db.runtimeConnection()) {
            var a=root(c,1); var b=root(c,1);
            rejected(c,"23503", linkSql(a[0],a[1],b[2],0));
            rejected(c,"23503", linkSql(a[0],b[1],b[2],0));
            rejected(c,"23505","INSERT INTO smoke.ciclo(usuario_id,disponibilidade_horas) VALUES ("+a[1]+",1)");
            execute(c,linkSql(a[0],a[1],a[2],0));
            assertEquals(6,number(c,"SELECT peso FROM smoke.ciclo_materia WHERE ciclo_id="+a[0]));
            rejected(c,"23505",linkSql(a[0],a[1],a[2],1));
            rejected(c,"23503","DELETE FROM smoke.materia WHERE idmateria="+a[2]);
        }
    }
    @Test void maximumFortyAndReplacementRollback() throws Exception {
        try (var c=db.runtimeConnection()) {
            var a=root(c,1);
            for(int i=0;i<40;i++) execute(c,linkSql(a[0],a[1],subject(c,a[1]),i));
            rejected(c,"23514",linkSql(a[0],a[1],a[2],40));
            assertEquals(40,number(c,"SELECT count(*) FROM smoke.ciclo_materia WHERE ciclo_id="+a[0]));
            c.setAutoCommit(false);
            execute(c,"DELETE FROM smoke.ciclo_materia WHERE ciclo_id="+a[0]);
            execute(c,linkSql(a[0],a[1],a[2],0));
            c.rollback(); c.setAutoCommit(true);
            assertEquals(40,number(c,"SELECT count(*) FROM smoke.ciclo_materia WHERE ciclo_id="+a[0]));
        }
    }
    @Test void nonReadCommittedWritesFailClosed() throws Exception {
        for(int isolation:new int[]{Connection.TRANSACTION_REPEATABLE_READ,Connection.TRANSACTION_SERIALIZABLE,Connection.TRANSACTION_READ_UNCOMMITTED}) {
            try(var c=db.runtimeConnection()) {
                var a=root(c,1);
                c.setTransactionIsolation(isolation); c.setAutoCommit(false);
                rejected(c,"25001",linkSql(a[0],a[1],a[2],0)); c.rollback();
                rejected(c,"25001","UPDATE smoke.ciclo SET versao_config=2 WHERE id_ciclo="+a[0]); c.rollback();
            }
        }
    }
    @Test void parentOnlyCommitAndUnsealedCompleteCompositionAreRejected() throws Exception {
        try(var c=db.runtimeConnection()) {
            var a=root(c,1); c.setAutoCommit(false);
            long e=execution(c,a[0],1,1);
            assertState("23514",()->c.commit()); c.rollback();
            assertEquals(0,number(c,"SELECT count(*) FROM smoke.execucao_ciclo WHERE id_execucao="+e));
            e=execution(c,a[0],1,1); long em=snapshot(c,e,a[2],0,1);
            session(c,e,em,0);
            assertState("23514",()->c.commit()); c.rollback();
        }
    }
    @Test void allThreeDeferredNumericInvariants() throws Exception {
        // Total missing; planned sum wrong; per-subject distribution wrong despite correct totals.
        int[][] plans={{1},{0},{1,1}}; int[][] actual={{0},{1},{2,0}};
        for(int i=0;i<plans.length;i++) {
            try(var c=db.runtimeConnection()) {
                var a=root(c,plans[i].length==2?2:1); c.setAutoCommit(false);
                long e=execution(c,a[0],plans[i].length==2?2:1,1); int order=0;
                for(int j=0;j<plans[i].length;j++) {
                    long em=snapshot(c,e,subject(c,a[1]),j,plans[i][j]);
                    for(int k=0;k<actual[i][j];k++) session(c,e,em,order++);
                }
                seal(c,e); assertState("23514",()->c.commit()); c.rollback();
                assertEquals(0,number(c,"SELECT count(*) FROM smoke.execucao_ciclo WHERE id_execucao="+e));
            }
        }
    }
    @Test void compositionWithZeroSessionSnapshotCommitsAndSealIsIrreversible() throws Exception {
        try(var c=db.runtimeConnection()) {
            var a=root(c,1); c.setAutoCommit(false);
            long e=execution(c,a[0],1,1), em=snapshot(c,e,a[2],0,1);
            snapshot(c,e,subject(c,a[1]),1,0); session(c,e,em,0); seal(c,e); c.commit(); c.setAutoCommit(true);
            rejected(c,"23514","UPDATE smoke.execucao_ciclo SET composicao_selada=false WHERE id_execucao="+e);
            rejected(c,"23514",snapshotSql(e,subject(c,a[1]),2,0));
            rejected(c,"23514",sessionSql(e,em,1));
            rejected(c,"23505",executionSql(a[0],1,2));
            assertEquals(2,number(c,"SELECT count(*) FROM smoke.execucao_materia WHERE execucao_id="+e));
        }
    }
    @Test void sealingCannotChangeOtherFieldsAndTerminalRequiresSeal() throws Exception {
        try(var c=db.runtimeConnection()) {
            var a=root(c,1); c.setAutoCommit(false); long e=execution(c,a[0],1,1);
            rejected(c,"23514","UPDATE smoke.execucao_ciclo SET composicao_selada=true,status='INTERROMPIDA',encerrada_em=now() WHERE id_execucao="+e); c.rollback();
            e=execution(c,a[0],1,1);
            rejected(c,"23514","UPDATE smoke.execucao_ciclo SET status='INTERROMPIDA',encerrada_em=now() WHERE id_execucao="+e); c.rollback();
        }
    }
    @Test void sessionCompositeForeignKeyAndDuplicateOrder() throws Exception {
        try(var c=db.runtimeConnection()) {
            var a=root(c,1); var b=root(c,1);
            c.setAutoCommit(false);
            long e=execution(c,a[0],1,1), em=snapshot(c,e,a[2],0,1);
            long other=execution(c,b[0],1,1);
            rejected(c,"23503",sessionSql(other,em,0)); c.rollback();
            e=execution(c,a[0],1,1); em=snapshot(c,e,a[2],0,1); session(c,e,em,0);
            rejected(c,"23505",sessionSql(e,em,0)); c.rollback();
        }
    }
    @Test void historicalImmutabilityEvenForOwnerAndMonotonicCompletion() throws Exception {
        try(var c=db.migrationConnection()) {
            var a=root(c,1); long[] rows=completeFixture(c,a);
            long e=rows[0], em=rows[1], session=rows[2];
            rejected(c,"23514","UPDATE smoke.execucao_materia SET nome_snapshot='changed' WHERE id_execucao_materia="+em);
            rejected(c,"23514","UPDATE smoke.execucao_materia SET materia_id=NULL WHERE id_execucao_materia="+em);
            rejected(c,"23514","DELETE FROM smoke.execucao_materia WHERE id_execucao_materia="+em);
            rejected(c,"23514","DELETE FROM smoke.sessao_ciclo WHERE id_sessao="+session);
            rejected(c,"23514","UPDATE smoke.execucao_ciclo SET numero=99 WHERE id_execucao="+e);
            rejected(c,"23514","DELETE FROM smoke.execucao_ciclo WHERE id_execucao="+e);
            execute(c,"UPDATE smoke.sessao_ciclo SET concluida_em=now() WHERE id_sessao="+session);
            rejected(c,"23514","UPDATE smoke.sessao_ciclo SET concluida_em=now() WHERE id_sessao="+session);
            rejected(c,"23514","UPDATE smoke.sessao_ciclo SET concluida_em=NULL WHERE id_sessao="+session);
            execute(c,"UPDATE smoke.execucao_ciclo SET status='CONCLUIDA',encerrada_em=now() WHERE id_execucao="+e);
            rejected(c,"23514","UPDATE smoke.execucao_ciclo SET status='EM_ANDAMENTO',encerrada_em=NULL WHERE id_execucao="+e);
        }
    }
    @Test void terminalExecutionRejectsPendingSessionCompletionAndAppend() throws Exception {
        try(var c=db.runtimeConnection()) {
            var a=root(c,1); long[] rows=completeFixture(c,a);
            execute(c,"UPDATE smoke.execucao_ciclo SET status='INTERROMPIDA',encerrada_em=now() WHERE id_execucao="+rows[0]);
            rejected(c,"23514","UPDATE smoke.sessao_ciclo SET concluida_em=now() WHERE id_sessao="+rows[2]);
            rejected(c,"23514",snapshotSql(rows[0],subject(c,a[1]),1,0));
        }
    }
    @Test void archiveWithoutDeletingLinksFailsAtCommit() throws Exception {
        try(var c=db.runtimeConnection()) {
            var a=root(c,1); execute(c,linkSql(a[0],a[1],a[2],0)); c.setAutoCommit(false);
            execute(c,archiveSql(a[0])); assertState("23514",()->c.commit()); c.rollback();
            assertEquals(1,number(c,"SELECT count(*) FROM smoke.ciclo WHERE ativo AND id_ciclo="+a[0]));
        }
    }
    @Test void archiveIsTerminalAndSubjectDeletionPreservesSnapshot() throws Exception {
        try(var c=db.runtimeConnection()) {
            var a=root(c,1); execute(c,linkSql(a[0],a[1],a[2],0)); long[] rows=completeFixture(c,a);
            c.setAutoCommit(false);
            execute(c,"UPDATE smoke.execucao_ciclo SET status='INTERROMPIDA',encerrada_em=now() WHERE id_execucao="+rows[0]);
            execute(c,"DELETE FROM smoke.ciclo_materia WHERE ciclo_id="+a[0]); execute(c,archiveSql(a[0])); c.commit(); c.setAutoCommit(true);
            rejected(c,"23514","UPDATE smoke.ciclo SET ativo=true,arquivado_em=NULL WHERE id_ciclo="+a[0]);
            rejected(c,"23514",linkSql(a[0],a[1],a[2],0));
            rejected(c,"23514",executionSql(a[0],1,2));
            execute(c,"DELETE FROM smoke.materia WHERE idmateria="+a[2]);
            assertEquals(1,number(c,"SELECT count(*) FROM smoke.execucao_materia WHERE id_execucao_materia="+rows[1]+" AND materia_id IS NULL AND nome_snapshot='snapshot' AND sessoes_planejadas=1"));
            assertEquals(1,number(c,"SELECT count(*) FROM smoke.sessao_ciclo WHERE id_sessao="+rows[2]));
            rejected(c,"23503","DELETE FROM smoke.usuario WHERE idusuario="+a[1]);
        }
        try(var c=db.migrationConnection()) {
            var a=root(c,1); execute(c,archiveSql(a[0]));
            rejected(c,"23514","DELETE FROM smoke.ciclo WHERE id_ciclo="+a[0]);
            rejected(c,"23514","UPDATE smoke.ciclo SET versao_config=versao_config WHERE id_ciclo="+a[0]);
        }
    }
    @Test void runtimeColumnPrivilegesAndDdlDenied() throws Exception {
        try(var c=db.runtimeConnection()) {
            var a=root(c,1); long[] rows=completeFixture(c,a);
            String[] denied={"UPDATE smoke.execucao_materia SET nome_snapshot='x' WHERE id_execucao_materia="+rows[1],
              "UPDATE smoke.sessao_ciclo SET ordem=8 WHERE id_sessao="+rows[2],
              "UPDATE smoke.execucao_ciclo SET disponibilidade_horas=2 WHERE id_execucao="+rows[0],
              "UPDATE smoke.ciclo SET usuario_id="+a[1]+" WHERE id_ciclo="+a[0],
              "DELETE FROM smoke.ciclo WHERE id_ciclo="+a[0],"TRUNCATE smoke.sessao_ciclo",
              "ALTER TABLE smoke.ciclo ADD COLUMN forbidden integer","CREATE TABLE smoke.forbidden(id int)",
              "ALTER TABLE smoke.ciclo DISABLE TRIGGER ALL","SET session_replication_role=replica"};
            for(String sql:denied) rejected(c,"42501",sql);
            assertEquals(0,number(c,"SELECT count(*) FROM information_schema.columns WHERE table_schema='smoke' AND column_name='forbidden'"));
            assertEquals(0,number(c,"SELECT count(*) FROM information_schema.tables WHERE table_schema='smoke' AND table_name='forbidden'"));
            execute(c,"UPDATE smoke.ciclo SET versao_config=2 WHERE id_ciclo="+a[0]);
            execute(c,"UPDATE smoke.sessao_ciclo SET concluida_em=now() WHERE id_sessao="+rows[2]);
            assertEquals(1,number(c,"SELECT count(*) FROM smoke.sessao_ciclo WHERE id_sessao="+rows[2]+" AND concluida_em IS NOT NULL"));
        }
    }
    @Test void publicRoleHasNoTableColumnSequenceOrFunctionAccess() throws Exception {
        try(var c=db.migrationConnection()) {
            for(String table:new String[]{"ciclo","ciclo_materia","execucao_ciclo","execucao_materia","sessao_ciclo"}) {
                assertEquals(0,number(c,"SELECT has_table_privilege('smoke_public','smoke."+table+"','SELECT,INSERT,UPDATE,DELETE,TRUNCATE,REFERENCES,TRIGGER')::int"));
                assertEquals(0,number(c,"SELECT has_any_column_privilege('smoke_public','smoke."+table+"','SELECT,INSERT,UPDATE,REFERENCES')::int"));
            }
            assertEquals(0,number(c,"SELECT has_function_privilege('smoke_public','smoke.ciclo_bloquear_raiz(bigint)','EXECUTE')::int"));
            assertEquals(0,number(c,"SELECT has_sequence_privilege('smoke_public','smoke.ciclo_id_ciclo_seq','USAGE,SELECT,UPDATE')::int"));
            assertEquals(0,number(c,"SELECT count(*) FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace WHERE n.nspname='smoke' AND p.prosecdef"));
        }
    }
    @Test void declarativeChecksAndGeneratedWeightCannotBeBypassed() throws Exception {
        try(var c=db.migrationConnection()) {
            var a=root(c,1);
            rejected(c,"23514","INSERT INTO smoke.ciclo(usuario_id,disponibilidade_horas) VALUES ("+user(c)+",41)");
            rejected(c,"23514",linkSql(a[0],a[1],a[2],-1));
            rejected(c,"23514",linkSql(a[0],a[1],a[2],0).replace(",2,3)",",0,3)"));
            rejected(c,"428C9","INSERT INTO smoke.ciclo_materia(ciclo_id,usuario_id,materia_id,ordem,dificuldade,conteudo,peso) VALUES ("+a[0]+","+a[1]+","+a[2]+",0,2,3,25)");
            c.setAutoCommit(false); long e=execution(c,a[0],1,1);
            execute(c,"SAVEPOINT invalid_probe");
            rejected(c,"23514",snapshotSql(e,a[2],0,1).replace("'snapshot',1,1,1,","'snapshot',1,1,2,"));
            execute(c,"ROLLBACK TO SAVEPOINT invalid_probe");
            long em=snapshot(c,e,a[2],0,1);
            rejected(c,"23514","INSERT INTO smoke.sessao_ciclo(execucao_id,execucao_materia_id,ordem,duracao_minutos) VALUES ("+e+","+em+",0,30)");
            c.rollback();
        }
    }
    @Test void roundedMetaIsNotAnExactSumConstraintAndDeletedSubjectsRemainDistinct() throws Exception {
        try(var c=db.runtimeConnection()) {
            var a=root(c,1); long b=subject(c,a[1]), d=subject(c,a[1]);
            c.setAutoCommit(false); long e=execution(c,a[0],1,1);
            long em=number(c,snapshotSql(e,a[2],0,1).replace("1.000000","0.333333"));
            number(c,snapshotSql(e,b,1,0).replace("1.000000","0.333333"));
            number(c,snapshotSql(e,d,2,0).replace("1.000000","0.333333"));
            session(c,e,em,0); seal(c,e); c.commit(); c.setAutoCommit(true);
            execute(c,"DELETE FROM smoke.materia WHERE idmateria IN ("+a[2]+","+b+","+d+")");
            assertEquals(3,number(c,"SELECT count(*) FROM smoke.execucao_materia WHERE execucao_id="+e+" AND materia_id IS NULL"));
            try(var st=c.createStatement();var r=st.executeQuery("SELECT sum(meta_sessoes) FROM smoke.execucao_materia WHERE execucao_id="+e)) {
                assertTrue(r.next()); assertEquals(new java.math.BigDecimal("0.999999"),r.getBigDecimal(1));
            }
        }
    }
    @Test void aclMigrationRejectsMissingAuthorizationAndSchemaOwnership() throws Exception {
        try(var c=db.migrationConnection()) {
            assertState("P0001",()->applyAcl(c));
            configureAcl(c);
            db.runtimeOwnsSchemaForProbe(true);
            try { assertState("P0001",()->applyAcl(c)); }
            finally { db.runtimeOwnsSchemaForProbe(false); }
            applyAcl(c);
        }
    }
    @Test void aclRevokesPreexistingPublicTableColumnAndSequenceGrants() throws Exception {
        try(var c=db.migrationConnection()) {
            execute(c,"GRANT SELECT ON smoke.ciclo TO PUBLIC,smoke_public");
            execute(c,"GRANT UPDATE (versao_config) ON smoke.ciclo TO PUBLIC,smoke_public,smoke_runtime");
            execute(c,"GRANT USAGE ON SEQUENCE smoke.ciclo_id_ciclo_seq TO PUBLIC,smoke_public");
            configureAcl(c); applyAcl(c);
            assertEquals(0,number(c,"SELECT has_any_column_privilege('smoke_public','smoke.ciclo','SELECT,UPDATE')::int"));
            assertEquals(0,number(c,"SELECT has_sequence_privilege('smoke_public','smoke.ciclo_id_ciclo_seq','USAGE')::int"));
            assertEquals(0,number(c,"SELECT has_column_privilege('smoke_runtime','smoke.ciclo','usuario_id','UPDATE')::int"));
            assertEquals(1,number(c,"SELECT has_column_privilege('smoke_runtime','smoke.ciclo','versao_config','UPDATE')::int"));
        }
    }
    static void configureAcl(Connection c) throws SQLException {
        execute(c,"SELECT set_config('eranitor.runtime_role','smoke_runtime',false),set_config('eranitor.public_roles','[\"smoke_public\"]',false)");
    }
    static void applyAcl(Connection c) throws SQLException {
        try(var stream=PersistencePostgresIT.class.getResourceAsStream("/db/migration/V4__study_cycle_runtime_privileges.sql")) {
            assertNotNull(stream);
            execute(c,new String(stream.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).replace("${ciclo_schema}","smoke"));
        } catch(java.io.IOException ex) { throw new java.io.UncheckedIOException(ex); }
    }
    @Test void concurrentFortiethAndFortyFirstInsertAreSerialized() throws Exception {
        try(var first=db.runtimeConnection(); var second=db.runtimeConnection()) {
            var a=root(first,1);
            for(int i=0;i<39;i++) execute(first,linkSql(a[0],a[1],subject(first,a[1]),i));
            long other=subject(first,a[1]);
            first.setAutoCommit(false);
            execute(first,"SELECT id_ciclo FROM smoke.ciclo WHERE id_ciclo="+a[0]+" FOR UPDATE");
            execute(first,linkSql(a[0],a[1],a[2],39));
            int pid=(int)number(second,"SELECT pg_backend_pid()");
            try(var executor=java.util.concurrent.Executors.newSingleThreadExecutor()) {
                var blocked=executor.submit(()-> {
                    try { execute(second,linkSql(a[0],a[1],other,40)); return "accepted"; }
                    catch(SQLException ex) { return ex.getSQLState(); }
                });
                try { awaitBlocked(first,pid); } finally { first.commit(); }
                assertEquals("23514",blocked.get(10,java.util.concurrent.TimeUnit.SECONDS));
            }
            first.setAutoCommit(true);
            assertEquals(40,number(first,"SELECT count(*) FROM smoke.ciclo_materia WHERE ciclo_id="+a[0]));
        }
    }
    @Test void archiveCommittedWhileInsertWaitsIsRechecked() throws Exception {
        try(var first=db.runtimeConnection(); var second=db.runtimeConnection()) {
            var a=root(first,1); first.setAutoCommit(false); execute(first,archiveSql(a[0]));
            int pid=(int)number(second,"SELECT pg_backend_pid()");
            try(var executor=java.util.concurrent.Executors.newSingleThreadExecutor()) {
                var blocked=executor.submit(()-> {
                    try { execute(second,linkSql(a[0],a[1],a[2],0)); return "accepted"; }
                    catch(SQLException ex) { return ex.getSQLState(); }
                });
                try { awaitBlocked(first,pid); } finally { first.commit(); }
                assertEquals("23514",blocked.get(10,java.util.concurrent.TimeUnit.SECONDS));
            }
            first.setAutoCommit(true);
            assertEquals(0,number(first,"SELECT count(*) FROM smoke.ciclo_materia WHERE ciclo_id="+a[0]));
        }
    }
    @Test void insertCommittedFirstIsVisibleToWaitingArchive() throws Exception {
        try(var first=db.runtimeConnection();var second=db.runtimeConnection()) {
            var a=root(first,1); first.setAutoCommit(false);
            execute(first,linkSql(a[0],a[1],a[2],0));
            int pid=(int)number(second,"SELECT pg_backend_pid()");
            try(var executor=java.util.concurrent.Executors.newSingleThreadExecutor()) {
                var archive=executor.submit(()-> {
                    second.setAutoCommit(false);
                    try {
                        execute(second,"SELECT id_ciclo FROM smoke.ciclo WHERE id_ciclo="+a[0]+" FOR UPDATE");
                        long visible=number(second,"SELECT count(*) FROM smoke.ciclo_materia WHERE ciclo_id="+a[0]);
                        // Copy the real final list before removing links, as the future service must do.
                        execute(second,"UPDATE smoke.ciclo SET config_arquivada=(SELECT jsonb_agg(materia_id ORDER BY ordem) FROM smoke.ciclo_materia WHERE ciclo_id="+a[0]+") WHERE id_ciclo="+a[0]);
                        execute(second,"DELETE FROM smoke.ciclo_materia WHERE ciclo_id="+a[0]);
                        execute(second,"UPDATE smoke.ciclo SET ativo=false,arquivado_em=now() WHERE id_ciclo="+a[0]);
                        second.commit(); return visible;
                    } finally { second.rollback(); }
                });
                try { awaitBlocked(first,pid); } finally { first.commit(); }
                assertEquals(1L,archive.get(10,java.util.concurrent.TimeUnit.SECONDS));
            }
            first.setAutoCommit(true);
            assertEquals(1,number(first,"SELECT count(*) FROM smoke.ciclo WHERE id_ciclo="+a[0]+" AND NOT ativo AND config_arquivada=jsonb_build_array("+a[2]+"::bigint)"));
        }
    }
    @Test void archiveRollbackReleasesInsertWithoutArchiving() throws Exception {
        try(var first=db.runtimeConnection();var second=db.runtimeConnection()) {
            var a=root(first,1); first.setAutoCommit(false); execute(first,archiveSql(a[0]));
            int pid=(int)number(second,"SELECT pg_backend_pid()");
            try(var executor=java.util.concurrent.Executors.newSingleThreadExecutor()) {
                var insert=executor.submit(()-> { execute(second,linkSql(a[0],a[1],a[2],0)); return true; });
                try { awaitBlocked(first,pid); } finally { first.rollback(); }
                assertTrue(insert.get(10,java.util.concurrent.TimeUnit.SECONDS));
            }
            first.setAutoCommit(true);
            assertEquals(1,number(first,"SELECT count(*) FROM smoke.ciclo WHERE id_ciclo="+a[0]+" AND ativo AND config_arquivada IS NULL"));
            assertEquals(1,number(first,"SELECT count(*) FROM smoke.ciclo_materia WHERE ciclo_id="+a[0]));
        }
    }
    static void awaitBlocked(Connection observer,int pid) throws Exception {
        long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(8);
        while(System.nanoTime()<deadline) {
            if(number(observer,"SELECT cardinality(pg_blocking_pids("+pid+"))")>0) return;
            Thread.sleep(20);
        }
        fail("Expected PostgreSQL lock wait was not observed");
    }
    @FunctionalInterface interface SqlAction { void run() throws SQLException; }
    static void assertState(String state,SqlAction action) {
        assertEquals(state,assertThrows(SQLException.class,action::run).getSQLState());
    }
    static void rejected(Connection c,String state,String sql) { assertState(state,()->execute(c,sql)); }
    static void execute(Connection c,String sql) throws SQLException { try(var s=c.createStatement()) { s.execute(sql); } }
    static long subject(Connection c,long owner) throws SQLException {
        return number(c,"INSERT INTO smoke.materia(usuario_idusuario,nome) VALUES ("+owner+",'fixture') RETURNING idmateria");
    }
    static long user(Connection c) throws SQLException {
        String login="fixture-"+java.util.UUID.randomUUID()+"@example.invalid";
        return number(c,"INSERT INTO smoke.usuario(nome,login,senhahash,criadoem) VALUES ('synthetic','"+login+"','non-authenticating-test-fixture',now()) RETURNING idusuario");
    }
    static long[] root(Connection c,int n) throws SQLException {
        long u=user(c);
        long m=subject(c,u);
        long id=number(c,"INSERT INTO smoke.ciclo(usuario_id,disponibilidade_horas) VALUES ("+u+","+n+") RETURNING id_ciclo");
        return new long[]{id,u,m};
    }
    static String linkSql(long cycle,long owner,long subject,int order) {
        return "INSERT INTO smoke.ciclo_materia(ciclo_id,usuario_id,materia_id,ordem,dificuldade,conteudo) VALUES ("+cycle+","+owner+","+subject+","+order+",2,3)";
    }
    static String executionSql(long cycle,int n,int number) {
        return "INSERT INTO smoke.execucao_ciclo(ciclo_id,numero,versao_config,epoca_inicio_em,disponibilidade_horas) VALUES ("+cycle+","+number+",1,now(),"+n+") RETURNING id_execucao";
    }
    static long execution(Connection c,long cycle,int n,int sequence) throws SQLException { return number(c,executionSql(cycle,n,sequence)); }
    static String snapshotSql(long execution,long subject,int order,int planned) {
        return "INSERT INTO smoke.execucao_materia(execucao_id,materia_id,ordem,nome_snapshot,dificuldade_snapshot,conteudo_snapshot,peso_snapshot,meta_sessoes,sessoes_planejadas) VALUES ("+execution+","+subject+","+order+",'snapshot',1,1,1,1.000000,"+planned+") RETURNING id_execucao_materia";
    }
    static long snapshot(Connection c,long execution,long subject,int order,int planned) throws SQLException { return number(c,snapshotSql(execution,subject,order,planned)); }
    static String sessionSql(long execution,long snapshot,int order) {
        return "INSERT INTO smoke.sessao_ciclo(execucao_id,execucao_materia_id,ordem) VALUES ("+execution+","+snapshot+","+order+") RETURNING id_sessao";
    }
    static long session(Connection c,long execution,long snapshot,int order) throws SQLException { return number(c,sessionSql(execution,snapshot,order)); }
    static void seal(Connection c,long execution) throws SQLException { execute(c,"UPDATE smoke.execucao_ciclo SET composicao_selada=true WHERE id_execucao="+execution); }
    static String archiveSql(long cycle) { return "UPDATE smoke.ciclo SET ativo=false,arquivado_em=now(),config_arquivada='{}'::jsonb WHERE id_ciclo="+cycle; }
    static long[] completeFixture(Connection c,long[] a) throws SQLException {
        c.setAutoCommit(false);
        long e=execution(c,a[0],1,1), em=snapshot(c,e,a[2],0,1), session=session(c,e,em,0);
        seal(c,e); c.commit(); c.setAutoCommit(true); return new long[]{e,em,session};
    }
    static long number(Connection c, String sql) throws SQLException {
        try (var s = c.createStatement(); var r = s.executeQuery(sql)) { assertTrue(r.next()); return r.getLong(1); }
    }
}

package com.eranitor.tcc.testinfra;

import static org.junit.jupiter.api.Assertions.*;
import static com.eranitor.tcc.testinfra.PersistencePostgresIT.*;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.flywaydb.core.api.MigrationVersion;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import tools.jackson.databind.json.JsonMapper;

/** Source is an authorized catalog-only snapshot. Every connection below is container-owned. */
class BaselinePostgresIT {
    @Test void v1MatchesAuthoritativeCatalogAndFullChainValidatesHibernate() throws Exception {
        try(var db=PostgresHarness.startPersistence()) {
            try(var c=db.migrationConnection()) {
                assertEquals(0,number(c,"SELECT count(*) FROM pg_tables WHERE schemaname='smoke'"));
            }
            var v1=db.persistenceFlyway().getConfiguration();
            var first=org.flywaydb.core.Flyway.configure().configuration(v1).target(MigrationVersion.fromVersion("1")).load();
            assertEquals(1,first.migrate().migrationsExecuted);
            try(var c=db.migrationConnection()) { assertAuthoritativeCatalog(c); }
            assertEquals(3,db.persistenceFlyway().migrate().migrationsExecuted);
            db.persistenceFlyway().validate(); db.grantLegacyTestAccess();
            assertEquals(0,db.persistenceFlyway().migrate().migrationsExecuted);
            try(var c=db.runtimeConnection()) { validateHibernate(c); }
        }
    }
    @Test void explicitAdoptionRequiresCatalogEquivalenceAndRejectsDrift() throws Exception {
        try(var db=PostgresHarness.startPersistence();var c=db.migrationConnection()) {
            execute(c,resource("/db/migration/V1__authoritative_existing_schema.sql").replace("${ciclo_schema}","smoke"));
            // No Flyway history exists: refuse a structural mismatch before any baseline mark.
            execute(c,"ALTER TABLE smoke.materia ALTER COLUMN dificuldade DROP DEFAULT");
            assertThrows(AssertionError.class,()->assertAuthoritativeCatalog(c));
            assertEquals(0,number(c,"SELECT count(*) FROM pg_tables WHERE schemaname='smoke' AND tablename='flyway_schema_history_ciclo'"));
            execute(c,"ALTER TABLE smoke.materia ALTER COLUMN dificuldade SET DEFAULT 3");
            assertAuthoritativeCatalog(c);
            org.flywaydb.core.Flyway.configure().configuration(db.persistenceFlyway().getConfiguration())
                    .baselineVersion("1").load().baseline(); // Only after demonstrated equivalence.
            assertEquals(3,db.persistenceFlyway().migrate().migrationsExecuted);
            db.persistenceFlyway().validate();
            assertEquals(1,number(c,"SELECT count(*) FROM smoke.flyway_schema_history_ciclo WHERE type='BASELINE' AND version='1'"));
        }
    }
    @Test void adoptionRejectsForeignKeyAndSequenceInWrongSchema() throws Exception {
        try(var db=PostgresHarness.startPersistence();var c=db.migrationConnection()) {
            execute(c,resource("/db/migration/V1__authoritative_existing_schema.sql").replace("${ciclo_schema}","smoke"));
            db.createPublicCatalogDecoys();
            assertAuthoritativeCatalog(c);
            execute(c,"ALTER TABLE smoke.agenda DROP CONSTRAINT agenda_usuario_idusuario_fkey");
            execute(c,"ALTER TABLE smoke.agenda ADD CONSTRAINT agenda_usuario_idusuario_fkey FOREIGN KEY (usuario_idusuario) REFERENCES public.usuario(idusuario) ON DELETE CASCADE");
            assertAll(
                ()->assertThrows(AssertionError.class,()->assertAuthoritativeCatalog(c),"Wrong-schema FK must not be normalized away"),
                ()->{
                    execute(c,"ALTER TABLE smoke.agenda DROP CONSTRAINT agenda_usuario_idusuario_fkey");
                    execute(c,"ALTER TABLE smoke.agenda ADD CONSTRAINT agenda_usuario_idusuario_fkey FOREIGN KEY (usuario_idusuario) REFERENCES smoke.usuario(idusuario) ON DELETE CASCADE");
                    execute(c,"ALTER TABLE smoke.usuario ALTER COLUMN idusuario SET DEFAULT nextval('public.usuario_idusuario_seq'::regclass)");
                    assertThrows(AssertionError.class,()->assertAuthoritativeCatalog(c),"Wrong-schema sequence must not be normalized away");
                });
            assertEquals(0,number(c,"SELECT count(*) FROM pg_tables WHERE schemaname='smoke' AND tablename='flyway_schema_history_ciclo'"));
        }
    }
    @Test void checksumsRejectTamperingWithoutReapplyingMigration() throws Exception {
        try(var db=PostgresHarness.startPersistence()) {
            db.preparePersistence();
            try(var c=db.migrationConnection()) {
                execute(c,"UPDATE smoke.flyway_schema_history_ciclo SET checksum=checksum+1 WHERE version='1'");
                var validation=db.persistenceFlyway().validateWithResult();
                assertFalse(validation.validationSuccessful);
                assertEquals(1,validation.invalidMigrations.size());
                assertEquals("CHECKSUM_MISMATCH",validation.invalidMigrations.getFirst().errorDetails.errorCode.toString());
                assertEquals(4,number(c,"SELECT count(*) FROM smoke.flyway_schema_history_ciclo WHERE success"));
            }
        }
    }
    @Test void syntheticBackupRestoresDataSequencesHistoryTriggersAndAcls() throws Exception {
        try(var db=PostgresHarness.startPersistence()) {
            db.preparePersistence(); long[] root; long[] history;
            try(var c=db.runtimeConnection()) { root=root(c,1); history=completeFixture(c,root); }
            db.restoreSyntheticBackup();
            try(var c=db.restoredConnection(true)) {
                assertEquals(1,number(c,"SELECT count(*) FROM smoke.usuario WHERE idusuario="+root[1]));
                assertEquals(1,number(c,"SELECT count(*) FROM smoke.sessao_ciclo WHERE id_sessao="+history[2]));
                assertTrue(user(c)>root[1]);
                rejected(c,"42501","ALTER TABLE smoke.ciclo ADD COLUMN forbidden integer");
                rejected(c,"23514",snapshotSql(history[0],subject(c,root[1]),1,0));
                execute(c,"UPDATE smoke.sessao_ciclo SET concluida_em=now() WHERE id_sessao="+history[2]);
                assertEquals(1,number(c,"SELECT count(*) FROM smoke.sessao_ciclo WHERE id_sessao="+history[2]+" AND concluida_em IS NOT NULL"));
                validateHibernate(c);
            }
            try(var c=db.restoredConnection(false)) {
                org.flywaydb.core.Flyway.configure().configuration(db.persistenceFlyway().getConfiguration())
                        .dataSource(new SingleConnectionDataSource(c,true)).load().validate();
                assertEquals(4,number(c,"SELECT count(*) FROM smoke.flyway_schema_history_ciclo WHERE success AND version IN ('1','2','3','4')"));
                assertEquals(0,number(c,"SELECT has_table_privilege('smoke_public','smoke.ciclo','SELECT,INSERT,UPDATE,DELETE')::int"));
                assertEquals(0,number(c,"SELECT has_any_column_privilege('smoke_runtime','smoke.execucao_materia','UPDATE')::int"));
            }
        }
    }
    static void assertAuthoritativeCatalog(Connection c) throws Exception {
        var mapper=JsonMapper.builder().build();
        var expected=mapper.readTree(normalize(resource("/db/baseline/authoritative-structure.json"),"public"));
        execute(c,"SET search_path=pg_catalog"); // Force explicit namespaces in deparsed definitions.
        try(var s=c.prepareStatement(resource("/db/baseline/catalog.sql"))) {
            s.setString(1,"smoke");
            try(var r=s.executeQuery()) {
                assertTrue(r.next()); var actual=mapper.readTree(normalize(r.getString(1),"smoke"));
                assertEquals(expected.get("tables"),actual.get("tables"),"Authoritative table catalog differs");
                assertEquals(expected.get("sequences"),actual.get("sequences"),"Authoritative sequence catalog differs");
            }
        }
    }
    static String normalize(String json,String applicationSchema) { return json.replace(applicationSchema+".",""); }
    static String resource(String name) throws Exception {
        try(var stream=BaselinePostgresIT.class.getResourceAsStream(name)) { assertNotNull(stream);return new String(stream.readAllBytes(),StandardCharsets.UTF_8); }
    }
    static void validateHibernate(Connection connection) {
        DataSource source=new SingleConnectionDataSource(connection,true);
        var registry=new StandardServiceRegistryBuilder().applySettings(Map.of(
                "hibernate.connection.datasource",source,"hibernate.default_schema","smoke",
                "hibernate.hbm2ddl.auto","validate","hibernate.show_sql",false)).build();
        try {
            var metadata=new MetadataSources(registry);
            for(Class<?> type:new Class<?>[]{com.eranitor.tcc.entity.Usuario.class,com.eranitor.tcc.entity.Materia.class,
                    com.eranitor.tcc.entity.Topico.class,com.eranitor.tcc.entity.Tarefa.class,
                    com.eranitor.tcc.entity.TempoEstudo.class,com.eranitor.tcc.entity.Agenda.class,
                    com.eranitor.tcc.entity.Desempenho.class,com.eranitor.tcc.entity.JwtIdentidadeEmail.class,
                    com.eranitor.tcc.entity.Ciclo.class,com.eranitor.tcc.entity.CicloMateria.class,
                    com.eranitor.tcc.entity.ExecucaoCiclo.class,com.eranitor.tcc.entity.ExecucaoMateria.class,
                    com.eranitor.tcc.entity.SessaoCiclo.class}) metadata.addAnnotatedClass(type);
            try(var factory=metadata.buildMetadata().buildSessionFactory()) { assertTrue(factory.isOpen()); }
        } finally { StandardServiceRegistryBuilder.destroy(registry); }
    }
}

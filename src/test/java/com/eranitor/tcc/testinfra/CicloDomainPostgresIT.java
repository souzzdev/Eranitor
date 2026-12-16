package com.eranitor.tcc.testinfra;

import com.eranitor.tcc.domain.ciclo.*;
import com.eranitor.tcc.entity.*;
import com.eranitor.tcc.repository.*;
import com.eranitor.tcc.services.*;
import com.eranitor.tcc.infra.security.OwnershipService;
import java.util.*;
import java.util.concurrent.*;
import java.sql.*;
import javax.sql.DataSource;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import static org.junit.jupiter.api.Assertions.*;
import static com.eranitor.tcc.testinfra.PersistencePostgresIT.*;

/** Commits through the real Spring transaction proxy using V1–V4 and the unprivileged runtime. */
class CicloDomainPostgresIT {
    static PostgresHarness db;
    static AnnotationConfigApplicationContext context;
    static JdbcTemplate sql;
    static CicloService service;
    static CicloTransacionalService tx;
    static CicloConsultaService reads;
    @Configuration @EnableTransactionManagement static class Transactions {
        @Bean org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource source) {
            var factory=new org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean();
            factory.setDataSource(source);factory.setPackagesToScan("com.eranitor.tcc.entity");
            factory.setJpaVendorAdapter(new org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter());
            factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto","validate","hibernate.default_schema","smoke"));
            return factory;
        }
        @Bean org.springframework.transaction.PlatformTransactionManager transactionManager(jakarta.persistence.EntityManagerFactory factory) {
            return new org.springframework.orm.jpa.JpaTransactionManager(factory);
        }
    }
    @BeforeAll static void start() throws Exception {
        db=PostgresHarness.startPersistence();
        try {
            db.preparePersistence();
            var p=db.runtimeProperties();
            var ds=new DriverManagerDataSource(p.get("spring.datasource.url"),p.get("spring.datasource.username"),p.get("spring.datasource.password"));
            ds.setSchema("smoke"); sql=new JdbcTemplate(ds);
            context=new AnnotationConfigApplicationContext();
            context.register(Transactions.class);
            context.registerBean(DataSource.class,()->ds);
            context.registerBean(JdbcTemplate.class,()->sql);
            context.register(OwnershipService.class,CicloTransacionalService.class,CicloService.class,CicloConsultaService.class);
            context.refresh();
            service=context.getBean(CicloService.class);tx=context.getBean(CicloTransacionalService.class);reads=context.getBean(CicloConsultaService.class);
        } catch(Exception|Error ex) { if(context!=null) context.close();db.close();throw ex; }
    }
    @Test void restLifecycleUsesRealPostgres() throws Exception {
        var ids=owner(1);login(ids[0]);
        var mapper=new com.eranitor.tcc.mapper.CicloRestMapper(tools.jackson.databind.json.JsonMapper.builder().build());
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(new com.eranitor.tcc.controller.CicloController(service,reads,mapper))
            .setControllerAdvice(new com.eranitor.tcc.infra.exception.GlobalExceptionHandler()).build();
        String body="{\"usuarioId\":999999,\"disponibilidadeHoras\":1,\"materias\":[{\"materiaId\":"+ids[1]+",\"dificuldade\":1,\"conteudo\":1}]}";
        var created=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/ciclos").contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(body))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated()).andReturn();
        var n=mapper.parse(created.getResponse().getContentAsString());
        long cycle=n.path("cicloId").longValue(), session=n.path("execucaoAtual").path("sessoes").get(0).path("sessaoId").longValue();
        assertTrue(created.getResponse().getContentAsString().contains("1.000000"));
        var conflict=assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->sql.update("delete from materia where idmateria=?",ids[1]));
        assertEquals("MATERIA_EM_CICLO_ATIVO",new com.eranitor.tcc.infra.exception.GlobalExceptionHandler().handleIntegrity(conflict).getBody().code());
        long execution=n.path("execucaoAtual").path("execucaoId").longValue();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/ciclos/atual"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.cicloId").value(cycle));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/ciclos/historico/execucoes/"+execution))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.materias[0].metaSessoes").value(1));
        long[] outsider=owner(1);login(outsider[0]);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/ciclos/historico/execucoes/"+execution))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNotFound());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/ciclos/sessoes/"+session+"/concluir"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNotFound());
        login(ids[0]);
        for(int i=0;i<2;i++)mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/ciclos/sessoes/"+session+"/concluir"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.proximaExecucao.numero").value(2));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/ciclos/atual").contentType(org.springframework.http.MediaType.APPLICATION_JSON).content(body.replace("Horas\":1","Horas\":2")))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/ciclos/historico/"+cycle+"/execucoes"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/ciclos/atual").param("descartarPendentes","true"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNoContent());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/ciclos/historico"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.content[0].configArquivada.disponibilidadeHoras").value(2));
    }
    @Test void responseMustSurviveConcurrentArchiveAfterCreateCommit() throws Exception {
        for(String action:List.of("archive","replace","recreate")) {
            var ids=owner(1);login(ids[0]);
            var observed=org.mockito.Mockito.spy(service);
            org.mockito.Mockito.doAnswer(call->{
                Object result=call.callRealMethod();
                try(var executor=Executors.newSingleThreadExecutor()) {
                    executor.submit(()->{
                        var config=new ConfiguracaoCiclo(3,List.of(new ConfiguracaoCiclo.Item(ids[1],1,1)));
                        if(action.equals("replace"))tx.substituir(ids[0],config);
                        else {tx.arquivar(ids[0],true);if(action.equals("recreate"))tx.criar(ids[0],config);}
                    }).get(10,TimeUnit.SECONDS);
                }
                return result;
            }).when(observed).criarComResposta(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.any());
            var mapper=new com.eranitor.tcc.mapper.CicloRestMapper(tools.jackson.databind.json.JsonMapper.builder().build());
            var controller=new com.eranitor.tcc.controller.CicloController(observed,reads,mapper);
            var request=new com.eranitor.tcc.dto.ciclo.ConfiguracaoCicloRequestDTO(1,List.of(new com.eranitor.tcc.dto.ciclo.MateriaConfiguracaoRequestDTO(ids[1],1,1)));
            var response=controller.criar(request);
            assertEquals(201,response.getStatusCode().value());assertTrue(response.getBody().ativo());
            assertEquals(1,response.getBody().disponibilidadeHoras());
        }
    }
    @Test void replacementResponseSurvivesArchiveReplacementAndRecreation() throws Exception {
        for(String action:List.of("archive","replace","recreate")) {
            var ids=owner(1);login(ids[0]);
            var initial=new ConfiguracaoCiclo(1,List.of(new ConfiguracaoCiclo.Item(ids[1],1,1)));
            long original=service.criar(initial);
            var observed=org.mockito.Mockito.spy(service);
            org.mockito.Mockito.doAnswer(call->{
                Object result=call.callRealMethod();
                try(var executor=Executors.newSingleThreadExecutor()) {
                    executor.submit(()->{
                        if(action.equals("replace")) tx.substituir(ids[0],new ConfiguracaoCiclo(3,initial.materias()));
                        else { tx.arquivar(ids[0],true);if(action.equals("recreate"))tx.criar(ids[0],new ConfiguracaoCiclo(4,initial.materias())); }
                    }).get(10,TimeUnit.SECONDS);
                }
                return result;
            }).when(observed).substituirComResposta(org.mockito.ArgumentMatchers.any(),org.mockito.ArgumentMatchers.any());
            var mapper=new com.eranitor.tcc.mapper.CicloRestMapper(tools.jackson.databind.json.JsonMapper.builder().build());
            var controller=new com.eranitor.tcc.controller.CicloController(observed,reads,mapper);
            var response=controller.substituir(new com.eranitor.tcc.dto.ciclo.ConfiguracaoCicloRequestDTO(2,List.of(new com.eranitor.tcc.dto.ciclo.MateriaConfiguracaoRequestDTO(ids[1],1,1))));
            assertEquals(original,response.cicloId());assertEquals(2,response.disponibilidadeHoras());
            assertEquals(1,response.execucaoAtual().disponibilidadeHoras());
        }
    }
    @Test void completionResponsePrecedesConcurrentSuccessorCompletion() throws Exception {
        var ids=owner(1);login(ids[0]);
        long cycle=service.criar(new ConfiguracaoCiclo(1,List.of(new ConfiguracaoCiclo.Item(ids[1],1,1))));
        long session=sql.queryForObject("select s.id_sessao from sessao_ciclo s join execucao_ciclo e on e.id_execucao=s.execucao_id where e.ciclo_id=?",Long.class,cycle);
        var observed=org.mockito.Mockito.spy(service);
        org.mockito.Mockito.doAnswer(call->{
            Object result=call.callRealMethod();
            long next=sql.queryForObject("select s.id_sessao from sessao_ciclo s join execucao_ciclo e on e.id_execucao=s.execucao_id where e.ciclo_id=? and e.numero=2",Long.class,cycle);
            try(var executor=Executors.newSingleThreadExecutor()) {executor.submit(()->tx.concluir(ids[0],next)).get(10,TimeUnit.SECONDS);}
            return result;
        }).when(observed).concluirComResposta(org.mockito.ArgumentMatchers.eq(session),org.mockito.ArgumentMatchers.any());
        var mapper=new com.eranitor.tcc.mapper.CicloRestMapper(tools.jackson.databind.json.JsonMapper.builder().build());
        var result=new com.eranitor.tcc.controller.CicloController(observed,reads,mapper).concluir(session);
        assertEquals("CONCLUIDA",result.execucao().status());
        assertEquals("EM_ANDAMENTO",result.proximaExecucao().status());
        assertEquals(0,result.proximaExecucao().sessoesConcluidas());
    }
    @Test void responseConstructionFailureRollsBackMutation() throws Exception {
        var ids=owner(1);login(ids[0]);
        assertThrows(IllegalStateException.class,()->service.criarComResposta(new ConfiguracaoCiclo(1,List.of(new ConfiguracaoCiclo.Item(ids[1],1,1))),()->{throw new IllegalStateException("synthetic response failure");}));
        assertEquals(0,sql.queryForObject("select count(*) from ciclo where usuario_id=?",Integer.class,ids[0]));
    }
    @Test void deferredCommitFailureCannotReturnConstructedResponse() throws Exception {
        var ids=owner(1);login(ids[0]);var built=new java.util.concurrent.atomic.AtomicBoolean();
        assertThrows(RuntimeException.class,()->service.criarComResposta(config(1,ids[1]),()->{
            sql.update("update execucao_ciclo set status='INTERROMPIDA',encerrada_em=clock_timestamp() where ciclo_id in (select id_ciclo from ciclo where usuario_id=? and ativo)",ids[0]);
            sql.update("insert into execucao_ciclo(ciclo_id,numero,versao_config,epoca_inicio_em,disponibilidade_horas) select id_ciclo,999,versao_config,epoca_inicio_em,1 from ciclo where usuario_id=? and ativo",ids[0]);
            built.set(true);return "must not escape commit";
        }));
        assertTrue(built.get(),"failure must occur after response construction");
        assertEquals(0,sql.queryForObject("select count(*) from ciclo where usuario_id=?",Integer.class,ids[0]));
    }
    @AfterAll static void stop() { try {if(context!=null)context.close();} finally {if(db!=null)db.close();} }
    @AfterEach void clearIdentity() { SecurityContextHolder.clearContext(); }
    static void login(long uid) {
        var user=new Usuario();user.setIdUsuario(uid);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user,null,List.of()));
    }
    static long[] owner(int subjects) throws Exception {
        try(var c=db.runtimeConnection()) {
            long[] ids=new long[subjects+1];ids[0]=user(c);
            for(int i=1;i<ids.length;i++) ids[i]=subject(c,ids[0]); return ids;
        }
    }
    static ConfiguracaoCiclo config(int n,long... subjects) {
        return new ConfiguracaoCiclo(n,Arrays.stream(subjects).mapToObj(id->new ConfiguracaoCiclo.Item(id,2,3)).toList());
    }
    static long value(String query,Object... args) { return Objects.requireNonNull(sql.queryForObject(query,Long.class,args)); }
    static long session(long ciclo,int order) { return value("select s.id_sessao from sessao_ciclo s join execucao_ciclo e on e.id_execucao=s.execucao_id where e.ciclo_id=? and e.numero=1 and s.ordem=?",ciclo,order); }
    @Test void mappingsGeneratedWeightAndScopedRepositories() throws Exception {
        var a=owner(2);login(a[0]);long ciclo=service.criar(config(1,a[1],a[2]));
        var registry=new StandardServiceRegistryBuilder().applySettings(Map.of("hibernate.connection.datasource",context.getBean(DataSource.class),"hibernate.default_schema","smoke","hibernate.hbm2ddl.auto","validate")).build();
        try {
            var metadata=new MetadataSources(registry);
            for(var type:List.of(Ciclo.class,CicloMateria.class,ExecucaoCiclo.class,ExecucaoMateria.class,SessaoCiclo.class))metadata.addAnnotatedClass(type);
            try(var factory=metadata.buildMetadata().buildSessionFactory();var em=factory.createEntityManager()) {
                var repos=new JpaRepositoryFactory(em);
                assertTrue(repos.getRepository(CicloRepository.class).buscar(ciclo,a[0]).isPresent());
                assertTrue(repos.getRepository(CicloRepository.class).buscar(ciclo,a[0]+9999).isEmpty());
                long link=value("select id_ciclo_materia from ciclo_materia where ciclo_id=? order by ordem limit 1",ciclo);
                assertEquals((short)6,repos.getRepository(CicloMateriaRepository.class).buscar(link,a[0]).orElseThrow().getPeso());
                long execution=value("select id_execucao from execucao_ciclo where ciclo_id=?",ciclo);
                assertTrue(repos.getRepository(ExecucaoCicloRepository.class).buscar(execution,a[0]).orElseThrow().getComposicaoSelada());
                long snapshot=value("select id_execucao_materia from execucao_materia where execucao_id=? order by ordem limit 1",execution);
                assertEquals("0.500000",repos.getRepository(ExecucaoMateriaRepository.class).buscar(snapshot,a[0]).orElseThrow().getMetaSessoes().toString());
                assertNull(repos.getRepository(SessaoCicloRepository.class).buscar(session(ciclo,0),a[0]).orElseThrow().getConcluidaEm());
                assertTrue(repos.getRepository(SessaoCicloRepository.class).buscar(session(ciclo,0),a[0]+9999).isEmpty());
            }
        } finally { StandardServiceRegistryBuilder.destroy(registry); }
    }
    @Test void configurationVersionEpochAndHistoricalSnapshots() throws Exception {
        var a=owner(2);login(a[0]);var initial=config(2,a[1],a[2]);long ciclo=service.criar(initial);
        var epoch=sql.queryForObject("select epoca_inicio_em from ciclo where id_ciclo=?",Timestamp.class,ciclo);
        service.substituir(initial);assertEquals(1,value("select versao_config from ciclo where id_ciclo=?",ciclo));
        service.substituir(config(2,a[2],a[1]));assertEquals(2,value("select versao_config from ciclo where id_ciclo=?",ciclo));
        assertEquals(epoch,sql.queryForObject("select epoca_inicio_em from ciclo where id_ciclo=?",Timestamp.class,ciclo));
        service.substituir(config(1,a[2],a[1]));
        assertNotEquals(epoch,sql.queryForObject("select epoca_inicio_em from ciclo where id_ciclo=?",Timestamp.class,ciclo));
        assertEquals(1,value("select versao_config from execucao_ciclo where ciclo_id=?",ciclo));
        service.concluir(session(ciclo,1));var done=service.concluir(session(ciclo,0));
        assertEquals("CONCLUIDA",done.status());assertNotNull(done.proximaExecucao());
        assertEquals(3,value("select versao_config from execucao_ciclo where id_execucao=?",done.proximaExecucao()));
        assertEquals(1,value("select count(*) from sessao_ciclo where execucao_id=?",done.proximaExecucao()));
        assertTrue(reads.atual().orElseThrow().contains("materias"));
        assertTrue(reads.execucao(done.execucaoId()).contains("nome_snapshot"));
        assertTrue(reads.execucoes(ciclo,0,10).contains("sessoes_concluidas"));
    }
    @Test void archiveFinalConfigReplayAndOwnership() throws Exception {
        var a=owner(2);login(a[0]);long ciclo=service.criar(config(2,a[1]));long s=session(ciclo,0);
        var completed=service.concluir(s);service.substituir(config(3,a[2]));
        assertEquals("EXECUCAO_EM_ANDAMENTO",assertThrows(CicloException.class,()->service.arquivar(false)).code());
        service.arquivar(true);
        var archive=sql.queryForObject("select config_arquivada::text from ciclo where id_ciclo=?",String.class,ciclo);
        assertTrue(archive.contains("\"schema\": 1"));assertTrue(archive.contains("\"disponibilidadeHoras\": 3"));assertTrue(archive.contains("\"materiaId\": "+a[2]));
        assertEquals(0,value("select count(*) from ciclo_materia where ciclo_id=?",ciclo));
        assertEquals(completed.concluidaEm(),service.concluir(s).concluidaEm());
        assertEquals("EXECUCAO_ENCERRADA",assertThrows(CicloException.class,()->service.concluir(session(ciclo,1))).code());
        assertTrue(reads.historico(0,10).contains("config_arquivada"));assertTrue(reads.atual().isEmpty());
        login(owner(1)[0]);
        assertEquals("SESSAO_NAO_ENCONTRADA",assertThrows(CicloException.class,()->service.concluir(s)).code());
        assertEquals("EXECUCAO_NAO_ENCONTRADA",assertThrows(CicloException.class,()->reads.execucao(completed.execucaoId())).code());
        assertEquals("CICLO_NAO_ENCONTRADO",assertThrows(CicloException.class,()->reads.execucoes(ciclo,0,10)).code());
        assertFalse(reads.historico(0,10).contains("\"id_ciclo\": "+ciclo));
    }
    @Test void failedSuccessorRollsBackCompletionAndExecution() throws Exception {
        var a=owner(1);login(a[0]);long ciclo=service.criar(config(1,a[1]));long s=session(ciclo,0);
        // A migrator-only test constraint fails at the last step of generation, after completion.
        try(var c=db.migrationConnection()) { execute(c,"ALTER TABLE smoke.execucao_ciclo ADD CONSTRAINT test_successor_failure CHECK(ciclo_id<>"+ciclo+" OR numero=1)"); }
        try {
            assertThrows(org.springframework.dao.DataAccessException.class,()->service.concluir(s));
            assertNull(sql.queryForObject("select concluida_em from sessao_ciclo where id_sessao=?",Timestamp.class,s));
            assertEquals(1,value("select count(*) from execucao_ciclo where ciclo_id=? and status='EM_ANDAMENTO'",ciclo));
        } finally {try(var c=db.migrationConnection()) {execute(c,"ALTER TABLE smoke.execucao_ciclo DROP CONSTRAINT test_successor_failure");}}
        assertNotNull(service.concluir(s).proximaExecucao());
    }
    @Test void concurrentSameAndDifferentCompletionsGenerateOneSuccessor() throws Exception {
        for(boolean same:List.of(true,false)) {
            var a=owner(1);long ciclo=tx.criar(a[0],config(same?1:2,a[1]));long s=session(ciclo,0),other=same?s:session(ciclo,1);
            var results=race(ciclo,()->tx.concluir(a[0],s),()->tx.concluir(a[0],other));
            assertEquals(2,results.size());
            assertEquals(2,value("select count(*) from execucao_ciclo where ciclo_id=?",ciclo));
            assertEquals(1,value("select count(*) from execucao_ciclo where ciclo_id=? and status='EM_ANDAMENTO'",ciclo));
            var replay=tx.concluir(a[0],s);assertNotNull(replay.proximaExecucao());
            if(same) assertEquals(results.get(0),results.get(1));
        }
    }
    @Test void archiveAndCompletionRaceHasOnlySerializableOutcomes() throws Exception {
        for(int i=0;i<6;i++) {
            var a=owner(1);long ciclo=tx.criar(a[0],config(1,a[1]));long s=session(ciclo,0);
            var outcomes=race(ciclo,()->{try{return tx.concluir(a[0],s).status();}catch(CicloException ex){return ex.code();}},()->{tx.arquivar(a[0],true);return "ARCHIVED";});
            assertTrue(outcomes.contains("ARCHIVED"));
            assertTrue(outcomes.contains("CONCLUIDA") || outcomes.contains("EXECUCAO_ENCERRADA"));
            assertEquals(0,value("select count(*) from execucao_ciclo where ciclo_id=? and status='EM_ANDAMENTO'",ciclo));
            assertEquals(0,value("select count(*) from ciclo_materia where ciclo_id=?",ciclo));
        }
    }
    @Test void boundaryValidationAndCreationRaces() throws Exception {
        var a=owner(40);login(a[0]);
        long ciclo=service.criar(config(40,Arrays.copyOfRange(a,1,a.length)));
        assertEquals(40,value("select count(*) from ciclo_materia where ciclo_id=?",ciclo));
        assertEquals(40,value("select count(*) from sessao_ciclo s join execucao_ciclo e on e.id_execucao=s.execucao_id where e.ciclo_id=?",ciclo));
        assertEquals("CICLO_JA_ATIVO",assertThrows(CicloException.class,()->service.criar(config(1,a[1]))).code());
        var b=owner(1);login(b[0]);
        assertEquals("MATERIA_NAO_ENCONTRADA",assertThrows(CicloException.class,()->service.criar(config(1,a[1]))).code());
        assertEquals(0,value("select count(*) from ciclo where usuario_id=?",b[0]));
        try(var c=db.migrationConnection()) {execute(c,"update smoke.materia set ativa=false where idmateria="+b[1]);}
        assertEquals("MATERIA_NAO_ENCONTRADA",assertThrows(CicloException.class,()->service.criar(config(1,b[1]))).code());
        var c=owner(1);var barrier=new CyclicBarrier(2);
        try(var pool=Executors.newFixedThreadPool(2)) {
            Callable<String> create=()->{login(c[0]);try {barrier.await(10,TimeUnit.SECONDS);service.criar(config(1,c[1]));return "CREATED";}catch(CicloException ex){return ex.code();}finally{SecurityContextHolder.clearContext();}};
            var x=pool.submit(create);var y=pool.submit(create);
            assertEquals(Set.of("CREATED","CICLO_JA_ATIVO"),Set.of(x.get(20,TimeUnit.SECONDS),y.get(20,TimeUnit.SECONDS)));
        }
        assertEquals(1,value("select count(*) from ciclo where usuario_id=?",c[0]));
    }
    @Test void nominalHistorySurvivesOrderChangesAndEpochResetStartsFresh() throws Exception {
        var a=owner(3);long ciclo=tx.criar(a[0],config(1,a[1],a[2],a[3]));
        var first=tx.concluir(a[0],session(ciclo,0));
        assertEquals(a[2],value("select materia_id from execucao_materia where execucao_id=? and sessoes_planejadas=1",first.proximaExecucao()));
        tx.substituir(a[0],config(1,a[2],a[1],a[3]));
        long second=value("select id_sessao from sessao_ciclo where execucao_id=?",first.proximaExecucao());
        var next=tx.concluir(a[0],second);
        assertEquals(a[3],value("select materia_id from execucao_materia where execucao_id=? and sessoes_planejadas=1",next.proximaExecucao()));
        tx.substituir(a[0],new ConfiguracaoCiclo(1,List.of(new ConfiguracaoCiclo.Item(a[2],2,4),new ConfiguracaoCiclo.Item(a[1],2,3),new ConfiguracaoCiclo.Item(a[3],2,3))));
        long third=value("select id_sessao from sessao_ciclo where execucao_id=?",next.proximaExecucao());
        var fresh=tx.concluir(a[0],third);
        assertEquals(a[2],value("select materia_id from execucao_materia where execucao_id=? and sessoes_planejadas=1",fresh.proximaExecucao()));
    }
    public static class FalhaTransitoria extends CicloTransacionalService {
        final String state;final JdbcTemplate jdbc;final List<Long> transactions=new ArrayList<>();
        FalhaTransitoria(JdbcTemplate jdbc,String state) {super(jdbc);this.jdbc=jdbc;this.state=state;}
        @Override public Conclusao concluir(long uid,long sessao) {
            transactions.add(jdbc.queryForObject("select txid_current()",Long.class));
            var result=super.concluir(uid,sessao);
            if(transactions.size()<3) jdbc.execute("DO $$ BEGIN RAISE EXCEPTION 'synthetic retry' USING ERRCODE='"+state+"'; END $$");
            return result;
        }
    }
    @Test void retryRepeatsWholeUnitAfterRollbackWithNewTransactions() throws Exception {
        for(var state:List.of("40001","40P01")) {
            var a=owner(1);long ciclo=tx.criar(a[0],config(1,a[1]));login(a[0]);
            var target=new FalhaTransitoria(sql,state);
            try(var local=new AnnotationConfigApplicationContext()) {
                local.register(Transactions.class,OwnershipService.class,CicloService.class);
                local.registerBean(CicloTransacionalService.class,()->target);
                local.registerBean(DataSource.class,()->context.getBean(DataSource.class));
                local.refresh();
                assertNotNull(local.getBean(CicloService.class).concluir(session(ciclo,0)).proximaExecucao());
            }
            assertEquals(3,target.transactions.size());assertEquals(3,new HashSet<>(target.transactions).size());
            assertEquals(2,value("select count(*) from execucao_ciclo where ciclo_id=?",ciclo));
        }
    }
    @Test void responsePathRetriesWholeUnitAfterRollback() throws Exception {
        for(var state:List.of("40001","40P01")) {
            var a=owner(1);long ciclo=tx.criar(a[0],config(1,a[1]));login(a[0]);
            var target=new FalhaTransitoria(sql,state);
            try(var local=new AnnotationConfigApplicationContext()) {
                local.register(Transactions.class,OwnershipService.class,CicloService.class);
                local.registerBean(CicloTransacionalService.class,()->target);
                local.registerBean(DataSource.class,()->context.getBean(DataSource.class));
                local.refresh();
                assertNotNull(local.getBean(CicloService.class).concluirComResposta(session(ciclo,0),result->result).proximaExecucao());
            }
            assertEquals(3,target.transactions.size());assertEquals(3,new HashSet<>(target.transactions).size());
            assertEquals(2,value("select count(*) from execucao_ciclo where ciclo_id=?",ciclo));
        }
    }
    @Test void archiveFailureRollsBackInterruptionAndRemovedLinks() throws Exception {
        var a=owner(1);long ciclo=tx.criar(a[0],config(1,a[1]));
        try(var c=db.migrationConnection()) {execute(c,"alter table smoke.ciclo add constraint test_archive_failure check(id_ciclo<>"+ciclo+" or ativo)");}
        try {
            assertThrows(org.springframework.dao.DataAccessException.class,()->tx.arquivar(a[0],true));
            assertEquals(1,value("select count(*) from ciclo_materia where ciclo_id=?",ciclo));
            assertEquals(1,value("select count(*) from execucao_ciclo where ciclo_id=? and status='EM_ANDAMENTO'",ciclo));
        } finally {try(var c=db.migrationConnection()) {execute(c,"alter table smoke.ciclo drop constraint test_archive_failure");}}
    }
    @Test void historySurvivesSubjectDeletionAndReplayIgnoresNewActiveCycle() throws Exception {
        var a=owner(1);login(a[0]);long ciclo=service.criar(config(1,a[1]));long firstSession=session(ciclo,0);
        var first=service.concluir(firstSession);
        long secondSession=value("select id_sessao from sessao_ciclo where execucao_id=?",first.proximaExecucao());
        var second=service.concluir(secondSession);service.arquivar(true);
        try(var c=db.migrationConnection()) {execute(c,"update smoke.materia set nome='changed after snapshot' where idmateria="+a[1]);}
        try(var c=db.runtimeConnection()) {execute(c,"delete from smoke.materia where idmateria="+a[1]);}
        String detail=reads.execucao(first.execucaoId());
        assertTrue(detail.contains("\"materia_id\": null"));assertTrue(detail.contains("\"nome_snapshot\": \"fixture\""));
        long newSubject;try(var c=db.runtimeConnection()) {newSubject=subject(c,a[0]);}
        long newCycle=service.criar(config(1,newSubject));
        assertEquals(first.proximaExecucao(),service.concluir(firstSession).proximaExecucao());
        assertEquals(second.proximaExecucao(),service.concluir(secondSession).proximaExecucao());
        assertEquals(1,value("select count(*) from execucao_ciclo where ciclo_id=?",newCycle));
        long[] legacy;try(var c=db.runtimeConnection()) {legacy=root(c,1);execute(c,linkSql(legacy[0],legacy[1],legacy[2],0));}
        login(legacy[1]);service.arquivar(true);
        assertTrue(reads.historico(0,10).contains("config_arquivada"));
        assertEquals(0,value("select count(*) from execucao_ciclo where ciclo_id=?",legacy[0]));
        assertTrue(reads.historico(0,10).contains("\"materiaId\": "+legacy[2]));
    }
    static <T> List<T> race(long ciclo,Callable<T> first,Callable<T> second) throws Exception {
        var barrier=new CyclicBarrier(2);
        try(var gate=db.runtimeConnection();var observer=db.migrationConnection();var pool=Executors.newFixedThreadPool(2)) {
            gate.setAutoCommit(false);
            execute(gate,"select id_ciclo from smoke.ciclo where id_ciclo="+ciclo+" for update");
            var a=pool.submit(()->{barrier.await(10,TimeUnit.SECONDS);return first.call();});
            var b=pool.submit(()->{barrier.await(10,TimeUnit.SECONDS);return second.call();});
            try {
                long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
                boolean blocked=false;
                while(System.nanoTime()<deadline) {
                    if(number(observer,"select count(*) from pg_stat_activity where usename='smoke_runtime' and cardinality(pg_blocking_pids(pid))>0")>=2) {blocked=true;break;}
                    Thread.sleep(20);
                }
                assertTrue(blocked,"Both writers must demonstrably wait for the canonical root lock");
            } finally { gate.commit(); }
            return List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS));
        }
    }
}

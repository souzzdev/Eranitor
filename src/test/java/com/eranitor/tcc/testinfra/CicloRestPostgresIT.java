package com.eranitor.tcc.testinfra;

import com.eranitor.tcc.TccApplication;
import java.net.URI;
import java.net.http.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

/** Real HTTP, JWT filters, services and production mappings on disposable V1–V4 PostgreSQL. */
class CicloRestPostgresIT {
    private final HttpClient http=HttpClient.newHttpClient();
    private final JsonMapper json=JsonMapper.builder().build();
    private String base;
    private String token;
    private record Reply(int status,String body,JsonNode data) {}
    private Reply request(String method,String path,String body) throws Exception {
        var b=HttpRequest.newBuilder(URI.create(base+path)).timeout(java.time.Duration.ofSeconds(20)).header("Content-Type","application/json");
        if(token!=null)b.header("Authorization","Bearer "+token);
        var r=http.send(b.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
        return new Reply(r.statusCode(),r.body(),r.body().isBlank()?null:json.readTree(r.body()));
    }
    private JsonNode expect(int status,String method,String path,String body) throws Exception {
        var r=request(method,path,body);assertEquals(status,r.status(),method+" "+path);return r.data();
    }
    private String authenticate(String email) throws Exception {
        token=null;
        expect(201,"POST","/auth/register","{\"email\":\""+email+"\",\"password\":\"Synthetic@12345\",\"confirmPassword\":\"Synthetic@12345\",\"nome\":\"REST fixture\",\"instituicao\":\"fixture\",\"serie\":\"3\"}");
        return expect(200,"POST","/auth/login","{\"email\":\""+email+"\",\"password\":\"Synthetic@12345\"}").path("token").asText();
    }
    @Test void authenticatedLifecycleAndContract() throws Exception {
        try(var db=PostgresHarness.startPersistence()) {
            db.preparePersistence();db.prepareRestRuntime();
            var args=new ArrayList<String>();db.runtimeProperties().forEach((k,v)->args.add("--"+k+"="+v));
            args.add("--server.port=0");args.add("--server.address=127.0.0.1");args.add("--spring.config.location=classpath:/application-test.properties");
            try(var app=new SpringApplicationBuilder(TccApplication.class).profiles("test").run(args.toArray(String[]::new))) {
                base="http://127.0.0.1:"+((WebServerApplicationContext)app).getWebServer().getPort();
                expect(401,"GET","/ciclos/atual",null);
                String owner=authenticate("owner@example.invalid");token=owner;
                expect(204,"GET","/ciclos/atual",null);
                long uid=expect(200,"GET","/usuarios/me",null).path("idUsuario").longValue();
                expect(201,"POST","/materias/usuario/"+uid,"{\"nome\":\"Subject\",\"ativa\":true,\"dificuldade\":2}");
                var subjects=expect(200,"GET","/materias/usuario/"+uid,null);
                long subject=subjects.get(0).path("idMateria").longValue();
                String config="{\"usuarioId\":999999,\"disponibilidadeHoras\":1,\"materias\":[{\"materiaId\":"+subject+",\"dificuldade\":2,\"conteudo\":3}]}";
                var created=request("POST","/ciclos",config);assertEquals(201,created.status());assertTrue(created.body().contains("1.000000"));assertTrue(created.body().contains("\"concluidaEm\":null"));
                long cycle=created.data().path("cicloId").longValue();
                long execution=created.data().path("execucaoAtual").path("execucaoId").longValue();
                long session=created.data().path("execucaoAtual").path("sessoes").get(0).path("sessaoId").longValue();
                assertEquals(cycle,expect(200,"GET","/ciclos/atual",null).path("cicloId").longValue());
                assertEquals("CICLO_JA_ATIVO",expect(409,"POST","/ciclos",config).path("code").asText());
                expect(400,"POST","/ciclos","{}");
                String item="{\"materiaId\":"+subject+",\"dificuldade\":2,\"conteudo\":3}";
                var duplicate=expect(400,"PUT","/ciclos/atual","{\"disponibilidadeHoras\":1,\"materias\":["+item+","+item+"]}");
                assertEquals("MATERIA_REPETIDA",duplicate.path("code").asText());assertEquals(subject,duplicate.path("details").path("materiaId").longValue());
                assertEquals("VALIDACAO",expect(400,"PUT","/ciclos/atual","{\"disponibilidadeHoras\":1,\"materias\":["+String.join(",",Collections.nCopies(41,item))+"]}").path("code").asText());
                var pageError=expect(400,"GET","/ciclos/historico?page=-1&size=51",null);assertEquals("PAGINA_INVALIDA",pageError.path("code").asText());assertEquals(51,pageError.path("details").path("size").asInt());
                token=authenticate("outsider@example.invalid");
                for(String path:List.of("/ciclos/historico/"+cycle+"/execucoes","/ciclos/historico/execucoes/"+execution))expect(404,"GET",path,null);
                assertEquals("SESSAO_NAO_ENCONTRADA",expect(404,"POST","/ciclos/sessoes/"+session+"/concluir",null).path("code").asText());
                token=owner;
                var updated=expect(200,"PUT","/ciclos/atual",config.replace("Horas\":1","Horas\":2"));assertEquals(2,updated.path("disponibilidadeHoras").asInt());assertEquals(1,updated.path("execucaoAtual").path("disponibilidadeHoras").asInt());
                assertEquals("MATERIA_EM_CICLO_ATIVO",expect(409,"DELETE","/materias/"+subject,null).path("code").asText());
                var done=expect(200,"POST","/ciclos/sessoes/"+session+"/concluir",null);long successor=done.path("proximaExecucao").path("execucaoId").longValue();
                assertEquals(successor,expect(200,"POST","/ciclos/sessoes/"+session+"/concluir",null).path("proximaExecucao").path("execucaoId").longValue());
                assertEquals(2,expect(200,"GET","/ciclos/historico/"+cycle+"/execucoes?size=1",null).path("totalElements").asInt());
                assertEquals("EXECUCAO_EM_ANDAMENTO",expect(409,"DELETE","/ciclos/atual",null).path("code").asText());
                expect(204,"DELETE","/ciclos/atual?descartarPendentes=true",null);
                assertEquals(2,expect(200,"GET","/ciclos/historico",null).path("content").get(0).path("configArquivada").path("disponibilidadeHoras").asInt());
                expect(204,"DELETE","/materias/"+subject,null);
                var detail=expect(200,"GET","/ciclos/historico/execucoes/"+execution,null);assertTrue(detail.path("materias").get(0).path("materiaId").isNull());assertEquals("Subject",detail.path("materias").get(0).path("nome").asText());
                expect(200,"POST","/ciclos/sessoes/"+session+"/concluir",null);
                expect(204,"GET","/ciclos/atual",null);
                assertTrue(expect(200,"GET","/v3/api-docs",null).path("paths").has("/ciclos"));
                db.persistenceFlyway().validate();assertEquals(4,db.persistenceFlyway().info().applied().length);
                try(var connection=app.getBean(javax.sql.DataSource.class).getConnection()) {
                    assertEquals(17,connection.getMetaData().getDatabaseMajorVersion());
                    try(var statement=connection.createStatement()) {assertThrows(java.sql.SQLException.class,()->statement.execute("CREATE TABLE forbidden_runtime_probe(id int)"));}
                }
            }
        }
    }
}

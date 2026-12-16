package com.eranitor.tcc.controller;
import com.eranitor.tcc.services.*;
import com.eranitor.tcc.mapper.CicloRestMapper;
import com.eranitor.tcc.domain.ciclo.*;
import com.eranitor.tcc.infra.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.http.MediaType;
import tools.jackson.databind.json.JsonMapper;
import java.util.Optional;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
class CicloControllerTest {
    CicloService service=mock(CicloService.class);
    CicloConsultaService reads=mock(CicloConsultaService.class);
    MockMvc mvc=MockMvcBuilders.standaloneSetup(new CicloController(service,reads,new CicloRestMapper(JsonMapper.builder().build()))).setControllerAdvice(new GlobalExceptionHandler()).build();
    @Test void duplicatedSubjectHasRatifiedEnvelope() throws Exception {
        mvc.perform(post("/ciclos").contentType(MediaType.APPLICATION_JSON).content("""
            {"disponibilidadeHoras":1,"materias":[{"materiaId":4,"dificuldade":1,"conteudo":1},{"materiaId":4,"dificuldade":2,"conteudo":3}]}
            """)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MATERIA_REPETIDA")).andExpect(jsonPath("$.details.materiaId").value(4)).andExpect(jsonPath("$.message").exists()).andExpect(jsonPath("$.timestamp").exists()).andExpect(jsonPath("$.errors").doesNotExist());
        verifyNoInteractions(service);
    }
    @Test void absentActiveIsEmpty204() throws Exception { when(reads.atual()).thenReturn(Optional.empty());mvc.perform(get("/ciclos/atual")).andExpect(status().isNoContent()).andExpect(content().string("")); }
    @Test void archiveReturns204() throws Exception {mvc.perform(delete("/ciclos/atual").param("descartarPendentes","true")).andExpect(status().isNoContent());verify(service).arquivar(true);}
    @Test void validationRejectsNullAndBounds() throws Exception {
        for(String body:new String[]{"{}","{\"disponibilidadeHoras\":41,\"materias\":[]}","{\"disponibilidadeHoras\":1,\"materias\":[null]}"})
            mvc.perform(post("/ciclos").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDACAO"));
        verifyNoInteractions(service);
    }
    @Test void resourceErrorsPreserveUniform404() throws Exception {
        when(reads.execucao(anyLong())).thenThrow(new CicloException("EXECUCAO_NAO_ENCONTRADA",404));
        for(int id:new int[]{1,2})mvc.perform(get("/ciclos/historico/execucoes/"+id)).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("EXECUCAO_NAO_ENCONTRADA"));
    }
    @Test void businessCataloguePassesStatusCodeAndDetails() throws Exception {
        for(var ex:new CicloException[]{new CicloException("CICLO_JA_ATIVO",409,java.util.Map.of("cicloId",3)),new CicloException("MATERIA_NAO_ENCONTRADA",404,java.util.Map.of("materiaId",4)),new CicloException("CONFLITO_CONCORRENCIA",409)}) {
            doThrow(ex).when(service).criarComResposta(any(),any());
            mvc.perform(post("/ciclos").contentType(MediaType.APPLICATION_JSON).content("{\"disponibilidadeHoras\":1,\"materias\":[{\"materiaId\":4,\"dificuldade\":1,\"conteudo\":1}]}"))
                .andExpect(status().is(ex.status())).andExpect(jsonPath("$.code").value(ex.code()));
        }
    }
    @Test void paginationErrorsHaveRequestedCoordinates() throws Exception {
        when(reads.historico(-1,51)).thenThrow(new CicloException("PAGINA_INVALIDA",400,java.util.Map.of("page",-1,"size",51)));
        mvc.perform(get("/ciclos/historico?page=-1&size=51")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.details.page").value(-1)).andExpect(jsonPath("$.details.size").value(51));
    }
    @Test void nullSuccessFieldsAndPaginationAreExplicit() throws Exception {
        when(reads.historico(0,10)).thenReturn("{\"totalElements\":1,\"content\":[{\"id_ciclo\":1,\"ativo\":true,\"disponibilidade_horas\":1,\"total_execucoes\":0,\"ultima_execucao_numero\":null}]}");
        mvc.perform(get("/ciclos/historico")).andExpect(status().isOk()).andExpect(jsonPath("$.totalPages").value(1)).andExpect(content().string(org.hamcrest.Matchers.containsString("\"configArquivada\":null"))).andExpect(content().string(org.hamcrest.Matchers.containsString("\"arquivadoEm\":null")));
    }
}

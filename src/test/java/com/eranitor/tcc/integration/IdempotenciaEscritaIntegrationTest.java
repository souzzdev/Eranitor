package com.eranitor.tcc.integration;

import com.eranitor.tcc.entity.Materia;
import com.eranitor.tcc.entity.TempoEstudo;
import com.eranitor.tcc.entity.Usuario;
import com.eranitor.tcc.enums.UsuarioRole;
import com.eranitor.tcc.infra.security.TokenService;
import com.eranitor.tcc.repository.MateriaRepository;
import com.eranitor.tcc.repository.TempoEstudoRepository;
import com.eranitor.tcc.repository.UsuarioRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integridade das escritas com Idempotency-Key: repetição não duplica registro,
 * 503 não é cacheado e a chave é isolada por conta.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class IdempotenciaEscritaIntegrationTest {

    private static final String CORPO_A = "{\"tipo\":\"EXERCICIO\",\"minutos\":30,\"materiaId\":1}";
    private static final String CORPO_B = "{\"tipo\":\"EXERCICIO\",\"minutos\":30,\"materiaId\":2}";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private TokenService tokenService;

    @MockitoBean
    private UsuarioRepository usuarioRepository;

    @MockitoBean
    private MateriaRepository materiaRepository;

    @MockitoBean
    private TempoEstudoRepository tempoEstudoRepository;

    private String tokenA;
    private String tokenB;

    @BeforeEach
    void preparar() {
        Usuario usuarioA = usuario(1L, "conta-a@eranitor.test");
        Usuario usuarioB = usuario(2L, "conta-b@eranitor.test");

        given(usuarioRepository.findById(1L)).willReturn(Optional.of(usuarioA));
        given(usuarioRepository.findById(2L)).willReturn(Optional.of(usuarioB));
        given(materiaRepository.findById(1L)).willReturn(Optional.of(materia(1L, usuarioA)));
        given(materiaRepository.findById(2L)).willReturn(Optional.of(materia(2L, usuarioB)));
        doAnswer(invocacao -> {
            TempoEstudo registro = invocacao.getArgument(0);
            registro.setIdTempoEstudo(1);
            return registro;
        }).when(tempoEstudoRepository).save(any());

        tokenA = tokenService.generateToken(usuarioA);
        tokenB = tokenService.generateToken(usuarioB);
    }

    @Test
    void mesmaChaveRepetida_deveResponderIgualSemGravarDuasVezes() throws Exception {
        String chave = "duplicata-" + UUID.randomUUID();

        registrar(1L, tokenA, CORPO_A, chave).andExpect(status().isCreated());
        registrar(1L, tokenA, CORPO_A, chave).andExpect(status().isCreated());

        verify(tempoEstudoRepository, times(1)).save(any());
    }

    @Test
    void chavesDiferentes_devemGravarDuasVezes() throws Exception {
        registrar(1L, tokenA, CORPO_A, "operacao-1-" + UUID.randomUUID()).andExpect(status().isCreated());
        registrar(1L, tokenA, CORPO_A, "operacao-2-" + UUID.randomUUID()).andExpect(status().isCreated());

        verify(tempoEstudoRepository, times(2)).save(any());
    }

    @Test
    void mesmaChaveEmContasDiferentes_naoDeveCompartilharRespostaEmCache() throws Exception {
        String chave = "entre-contas-" + UUID.randomUUID();

        registrar(1L, tokenA, CORPO_A, chave).andExpect(status().isCreated());
        registrar(2L, tokenB, CORPO_B, chave).andExpect(status().isCreated());

        // A chave é escopada pelo usuário do token: as duas escritas executam.
        verify(tempoEstudoRepository, times(2)).save(any());
    }

    @Test
    void contaNaoDonaDaMateria_deveReceber403ENaoGravar() throws Exception {
        registrar(1L, tokenA, CORPO_B, "invasor-" + UUID.randomUUID())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        verify(tempoEstudoRepository, never()).save(any());
    }

    @Test
    void escritaCom503_naoDeveFicarEmCacheEPodeSerRepetida() throws Exception {
        AtomicInteger tentativas = new AtomicInteger();
        doAnswer(invocacao -> {
            if (tentativas.getAndIncrement() == 0) {
                throw new DataAccessResourceFailureException("pool esgotado");
            }
            TempoEstudo registro = invocacao.getArgument(0);
            registro.setIdTempoEstudo(1);
            return registro;
        }).when(tempoEstudoRepository).save(any());

        String chave = "retry-503-" + UUID.randomUUID();

        registrar(1L, tokenA, CORPO_A, chave)
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "5"))
                .andExpect(jsonPath("$.status").value(503));

        registrar(1L, tokenA, CORPO_A, chave).andExpect(status().isCreated());

        assertEquals(2, tentativas.get());
        verify(tempoEstudoRepository, times(2)).save(any());
    }

    @Test
    void chaveMuitoLonga_deveRetornar400SemExecutarEscrita() throws Exception {
        registrar(1L, tokenA, CORPO_A, "x".repeat(201))
                .andExpect(status().isBadRequest());

        verify(tempoEstudoRepository, never()).save(any());
    }

    private org.springframework.test.web.servlet.ResultActions registrar(
            Long usuarioId, String token, String corpo, String chave) throws Exception {
        return mockMvc.perform(post("/tempos-estudo/{usuarioId}", usuarioId)
                .header("Authorization", "Bearer " + token)
                .header("Idempotency-Key", chave)
                .contentType(MediaType.APPLICATION_JSON)
                .content(corpo));
    }

    private static Usuario usuario(Long id, String email) {
        Usuario usuario = new Usuario();
        usuario.setIdUsuario(id);
        usuario.setEmail(email);
        usuario.setRole(UsuarioRole.USER);
        return usuario;
    }

    private static Materia materia(Long id, Usuario dono) {
        Materia materia = new Materia();
        materia.setIdMateria(id);
        materia.setUsuario(dono);
        materia.setNome("Matéria " + id);
        materia.setAtiva(true);
        materia.setDificuldade(3);
        return materia;
    }
}

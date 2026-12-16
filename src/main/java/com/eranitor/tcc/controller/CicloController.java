package com.eranitor.tcc.controller;

import com.eranitor.tcc.dto.ciclo.*;
import com.eranitor.tcc.mapper.CicloRestMapper;
import com.eranitor.tcc.services.CicloService;
import com.eranitor.tcc.services.CicloConsultaService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/ciclos")
@Tag(name="Ciclo de Estudos")
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name="bearerAuth")
@io.swagger.v3.oas.annotations.responses.ApiResponses({
 @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode="400",description="VALIDACAO, MATERIA_REPETIDA ou PAGINA_INVALIDA"),
 @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode="401",description="JWT ausente, inválido ou expirado"),
 @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode="404",description="Recurso inexistente ou de outro usuário"),
 @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode="409",description="Conflito de estado ou concorrência"),
 @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode="500",description="ERRO_INTERNO"),
 @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode="503",description="SERVICO_INDISPONIVEL; Retry-After")
})
public class CicloController {
    private final CicloService service;private final CicloConsultaService reads;private final CicloRestMapper mapper;
    public CicloController(CicloService service,CicloConsultaService reads,CicloRestMapper mapper) { this.service=service;this.reads=reads;this.mapper=mapper; }
    @org.springframework.web.bind.annotation.ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    @PostMapping @Operation(summary="Criar ciclo e primeira execução")
    public ResponseEntity<CicloAtualResponseDTO> criar(@Valid @RequestBody ConfiguracaoCicloRequestDTO request) { service.criar(mapper.config(request));return ResponseEntity.status(201).body(mapper.atual(reads.atual().orElseThrow())); }
    @GetMapping("/atual") @Operation(summary="Consultar ciclo ativo")
    public ResponseEntity<CicloAtualResponseDTO> atual() { return reads.atual().map(mapper::atual).map(ResponseEntity::ok).orElseGet(()->ResponseEntity.noContent().build()); }
    @PutMapping("/atual") @Operation(summary="Substituir configuração completa")
    public CicloAtualResponseDTO substituir(@Valid @RequestBody ConfiguracaoCicloRequestDTO request) { service.substituir(mapper.config(request));return mapper.atual(reads.atual().orElseThrow()); }
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode="204",description="Ciclo arquivado, sem corpo")
    @DeleteMapping("/atual") @Operation(summary="Arquivar ciclo")
    public ResponseEntity<Void> arquivar(@RequestParam(defaultValue="false") boolean descartarPendentes) { service.arquivar(descartarPendentes);return ResponseEntity.noContent().build(); }
    @PostMapping("/sessoes/{sessaoId}/concluir") @Operation(summary="Concluir sessão com replay estrutural")
    public ConclusaoSessaoResponseDTO concluir(@PathVariable long sessaoId) { var done=service.concluir(sessaoId);var e=mapper.detalhe(reads.execucao(done.execucaoId()));return new ConclusaoSessaoResponseDTO(e.sessoes().stream().filter(s->s.sessaoId()==sessaoId).findFirst().orElseThrow(),mapper.resumo(e),done.proximaExecucao()==null?null:mapper.resumo(mapper.detalhe(reads.execucao(done.proximaExecucao())))); }
    @GetMapping("/historico") @Operation(summary="Listar histórico e configuração arquivada")
    public PaginaResponseDTO<ResumoCicloResponseDTO> historico(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="10") int size) { return mapper.historico(reads.historico(page,size),page,size); }
    @GetMapping("/historico/{cicloId}/execucoes") @Operation(summary="Listar execuções do ciclo")
    public PaginaResponseDTO<ResumoExecucaoResponseDTO> execucoes(@PathVariable long cicloId,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="10") int size) { return mapper.execucoes(reads.execucoes(cicloId,page,size),page,size); }
    @GetMapping("/historico/execucoes/{execucaoId}") @Operation(summary="Consultar snapshot da execução")
    public DetalheExecucaoResponseDTO detalhe(@PathVariable long execucaoId) { return mapper.detalhe(reads.execucao(execucaoId)); }
}

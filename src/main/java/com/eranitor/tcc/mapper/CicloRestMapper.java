package com.eranitor.tcc.mapper;

import com.eranitor.tcc.dto.ciclo.*;
import com.eranitor.tcc.domain.ciclo.ConfiguracaoCiclo;
import java.time.Instant;
import java.util.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

@Component
public class CicloRestMapper {
    private final ObjectMapper json;
    public CicloRestMapper(ObjectMapper json) { this.json=json; }
    public JsonNode parse(String value) { return json.readTree(value); }
    private Long id(JsonNode n,String key) { return n.path(key).isNull()||n.path(key).isMissingNode()?null:n.path(key).longValue(); }
    private int num(JsonNode n,String key) { return n.path(key).asInt(); }
    private Instant time(JsonNode n,String key) { return n.path(key).isNull()||n.path(key).isMissingNode()?null:java.time.OffsetDateTime.parse(n.path(key).asText()).toInstant(); }
    public ConfiguracaoCiclo config(ConfiguracaoCicloRequestDTO r) { return new ConfiguracaoCiclo(r.disponibilidadeHoras(),r.materias().stream().map(m->new ConfiguracaoCiclo.Item(m.materiaId(),m.dificuldade(),m.conteudo())).toList()); }
    private MateriaConfiguracaoResponseDTO materia(JsonNode m,String name) { return new MateriaConfiguracaoResponseDTO(id(m,"materia_id"),name,num(m,"dificuldade"),num(m,"conteudo"),num(m,"peso"),num(m,"ordem")); }
    public DetalheExecucaoResponseDTO detalhe(String raw) { return detalhe(parse(raw)); }
    public DetalheExecucaoResponseDTO detalhe(JsonNode n) {
        var e=n.path("execucao"); var materias=new ArrayList<MateriaExecucaoResponseDTO>();var sessoes=new ArrayList<SessaoResponseDTO>();
        for(var m:n.path("materias")) {
            int done=0;
            for(var s:n.path("sessoes")) if(Objects.equals(id(s,"execucao_materia_id"),id(m,"id_execucao_materia"))) {
                var at=time(s,"concluida_em");if(at!=null)done++;
                sessoes.add(new SessaoResponseDTO(id(s,"id_sessao"),num(s,"ordem"),id(m,"materia_id"),m.path("nome_snapshot").asText(),num(s,"duracao_minutos"),at!=null,at));
            }
            materias.add(new MateriaExecucaoResponseDTO(id(m,"materia_id"),m.path("nome_snapshot").asText(),num(m,"dificuldade_snapshot"),num(m,"conteudo_snapshot"),num(m,"peso_snapshot"),num(m,"ordem"),m.path("meta_sessoes").decimalValue().setScale(6),num(m,"sessoes_planejadas"),done));
        }
        sessoes.sort(Comparator.comparing(SessaoResponseDTO::ordem));
        return new DetalheExecucaoResponseDTO(id(e,"id_execucao"),id(e,"ciclo_id"),num(e,"numero"),e.path("status").asText(),time(e,"iniciada_em"),time(e,"encerrada_em"),num(e,"disponibilidade_horas"),num(e,"versao_config"),time(e,"epoca_inicio_em"),materias,sessoes);
    }
    public ResumoExecucaoResponseDTO resumo(DetalheExecucaoResponseDTO e) { return new ResumoExecucaoResponseDTO(e.execucaoId(),e.numero(),e.status(),e.iniciadaEm(),e.encerradaEm(),e.disponibilidadeHoras(),e.sessoes().size(),(int)e.sessoes().stream().filter(SessaoResponseDTO::concluida).count()); }
    public ConclusaoSessaoResponseDTO conclusao(String raw,long session) {
        var n=parse(raw);var e=detalhe(n.path("execucao"));
        return new ConclusaoSessaoResponseDTO(e.sessoes().stream().filter(s->s.sessaoId()==session).findFirst().orElseThrow(),resumo(e),
            n.path("proximaExecucao").isNull()?null:resumo(detalhe(n.path("proximaExecucao"))));
    }
    public CicloAtualResponseDTO atual(String raw) {
        var n=parse(raw);var c=n.path("ciclo");var ms=new ArrayList<MateriaConfiguracaoResponseDTO>();
        for(var m:n.path("materias"))ms.add(materia(m.path("vinculo"),m.path("nome").asText()));
        var e=detalhe(n.path("execucao"));var r=resumo(e);
        return new CicloAtualResponseDTO(id(c,"id_ciclo"),c.path("ativo").asBoolean(),num(c,"disponibilidade_horas"),num(c,"versao_config"),time(c,"criado_em"),time(c,"epoca_inicio_em"),ms,new ExecucaoAtualResponseDTO(e.execucaoId(),e.numero(),e.status(),e.iniciadaEm(),e.disponibilidadeHoras(),e.versaoConfig(),e.epocaInicioEm(),r.totalSessoes(),r.sessoesConcluidas(),e.materias(),e.sessoes()));
    }
    public PaginaResponseDTO<ResumoCicloResponseDTO> historico(String raw,int page,int size) {
        var n=parse(raw);var result=new ArrayList<ResumoCicloResponseDTO>();
        for(var c:n.path("content")) {
            ConfigArquivadaResponseDTO archived=null;var a=c.path("config_arquivada");
            if(!a.isNull()&&!a.isMissingNode()) {
                var ms=new ArrayList<MateriaConfiguracaoResponseDTO>();for(var m:a.path("materias"))ms.add(new MateriaConfiguracaoResponseDTO(id(m,"materiaId"),m.path("nome").asText(),num(m,"dificuldade"),num(m,"conteudo"),num(m,"peso"),num(m,"ordem")));
                archived=new ConfigArquivadaResponseDTO(num(a,"schema"),num(a,"versaoConfig"),num(a,"disponibilidadeHoras"),ms);
            }
            result.add(new ResumoCicloResponseDTO(id(c,"id_ciclo"),num(c,"disponibilidade_horas"),c.path("ativo").asBoolean(),time(c,"criado_em"),time(c,"arquivado_em"),archived,num(c,"total_execucoes"),time(c,"ultima_execucao_em"),c.path("ultima_execucao_numero").isNull()?null:num(c,"ultima_execucao_numero")));
        }
        return pagina(result,n,page,size);
    }
    public PaginaResponseDTO<ResumoExecucaoResponseDTO> execucoes(String raw,int page,int size) {
        var n=parse(raw);var result=new ArrayList<ResumoExecucaoResponseDTO>();
        for(var e:n.path("content"))result.add(new ResumoExecucaoResponseDTO(id(e,"id_execucao"),num(e,"numero"),e.path("status").asText(),time(e,"iniciada_em"),time(e,"encerrada_em"),num(e,"disponibilidade_horas"),num(e,"disponibilidade_horas"),num(e,"sessoes_concluidas")));
        return pagina(result,n,page,size);
    }
    private <T> PaginaResponseDTO<T> pagina(List<T> content,JsonNode n,int page,int size) { long total=n.path("totalElements").longValue();return new PaginaResponseDTO<>(content,page,size,total,(int)((total+size-1)/size)); }
}

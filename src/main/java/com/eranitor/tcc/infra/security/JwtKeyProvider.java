package com.eranitor.tcc.infra.security;

import com.auth0.jwt.algorithms.Algorithm;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Carrega as chaves HMAC usadas para assinar e verificar JWTs.
 *
 * <p>A chave atual é obrigatória e precisa ter entropia verificável: no mínimo
 * 32 bytes, informados como {@code base64:<chave em base64>} (forma recomendada)
 * ou como texto longo e não trivial. A chave anterior é opcional e existe apenas
 * para permitir rotação sem indisponibilidade: tokens assinados por ela continuam
 * sendo aceitos enquanto estiver configurada. Nenhuma chave é gravada em log —
 * apenas os identificadores públicos ({@code k1}/{@code k0}).</p>
 */
@Component
public class JwtKeyProvider {

    private static final Logger log = LoggerFactory.getLogger(JwtKeyProvider.class);

    private static final int MIN_KEY_BYTES = 32;
    private static final String BASE64_PREFIX = "base64:";
    private static final String ID_ATUAL = "k1";
    private static final String ID_ANTERIOR = "k0";
    private static final List<String> TRECHOS_FRACOS = List.of(
            "eranitor", "senha", "password", "secret", "teste", "dummy",
            "exemplo", "example", "change", "123456", "admin"
    );

    private final Algorithm algoritmoAssinatura;
    private final List<Algorithm> algoritmosVerificacao;
    private final String idAnterior;

    public JwtKeyProvider(
            @Value("${api.security.token.secret}") String secret,
            @Value("${api.security.token.previous-secret:}") String previousSecret) {

        byte[] atual = decodificarEValidar(secret, "principal");
        byte[] anterior = previousSecret == null || previousSecret.isBlank()
                ? null
                : decodificarEValidar(previousSecret, "anterior");

        this.algoritmoAssinatura = Algorithm.HMAC256(atual);

        if (anterior != null && !Arrays.equals(atual, anterior)) {
            this.algoritmosVerificacao = List.of(algoritmoAssinatura, Algorithm.HMAC256(anterior));
            this.idAnterior = ID_ANTERIOR;
            log.info("jwt_keys event=loaded rotation=true current_id={} previous_id={}", ID_ATUAL, ID_ANTERIOR);
        } else {
            this.algoritmosVerificacao = List.of(algoritmoAssinatura);
            this.idAnterior = null;
            log.info("jwt_keys event=loaded rotation=false current_id={}", ID_ATUAL);
        }
    }

    public Algorithm algoritmoAssinatura() {
        return algoritmoAssinatura;
    }

    public List<Algorithm> algoritmosVerificacao() {
        return algoritmosVerificacao;
    }

    public String idAtual() {
        return ID_ATUAL;
    }

    public boolean rotacaoAtiva() {
        return idAnterior != null;
    }

    private static byte[] decodificarEValidar(String valor, String nome) {
        if (valor == null || valor.isBlank()) {
            throw new IllegalStateException("api.security.token.secret " + nome + " ausente ou vazia");
        }

        String texto = valor.trim();
        byte[] bytes;

        if (texto.startsWith(BASE64_PREFIX)) {
            String codificado = texto.substring(BASE64_PREFIX.length()).trim();
            try {
                bytes = Base64.getDecoder().decode(codificado);
            } catch (IllegalArgumentException exception) {
                throw new IllegalStateException(
                        "api.security.token.secret " + nome + " em formato base64 inválido");
            }
        } else {
            if (!aparentaAleatoria(texto)) {
                throw new IllegalStateException("api.security.token.secret " + nome + " é fraca");
            }
            bytes = texto.getBytes(StandardCharsets.UTF_8);
        }

        if (bytes.length < MIN_KEY_BYTES) {
            throw new IllegalStateException(
                    "api.security.token.secret " + nome + " tem menos de 32 bytes");
        }
        if (conteudoFraco(bytes)) {
            throw new IllegalStateException("api.security.token.secret " + nome + " é fraca");
        }

        return bytes;
    }

    private static boolean conteudoFraco(byte[] bytes) {
        boolean todosIguais = true;
        for (int i = 1; i < bytes.length; i++) {
            if (bytes[i] != bytes[0]) {
                todosIguais = false;
                break;
            }
        }
        if (todosIguais) {
            return true;
        }

        for (byte b : bytes) {
            if (b < 32 || b > 126) {
                return false; // bytes aleatórios binários não são texto fraco
            }
        }

        Set<Integer> distintos = new HashSet<>();
        for (byte b : bytes) {
            distintos.add((int) b);
        }
        String texto = new String(bytes, StandardCharsets.US_ASCII);
        return distintos.size() < 8 || contemTrechoFraco(texto.toLowerCase(Locale.ROOT));
    }

    private static boolean contemTrechoFraco(String textoMinusculo) {
        return TRECHOS_FRACOS.stream().anyMatch(textoMinusculo::contains);
    }

    private static boolean aparentaAleatoria(String texto) {
        String compacto = texto.replaceAll("\\s+", "");

        if (compacto.length() < MIN_KEY_BYTES) {
            return false;
        }
        if (compacto.matches("(.)\\1+")) {
            return false;
        }
        if (compacto.chars().allMatch(Character::isDigit)) {
            return false;
        }

        Set<Integer> distintos = new HashSet<>();
        compacto.chars().forEach(distintos::add);
        if (distintos.size() < 8) {
            return false;
        }

        return !contemTrechoFraco(compacto.toLowerCase(Locale.ROOT));
    }
}

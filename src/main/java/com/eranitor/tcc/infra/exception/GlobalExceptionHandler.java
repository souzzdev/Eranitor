package com.eranitor.tcc.infra.exception;

import com.eranitor.tcc.dto.ErrorResponseDTO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import com.eranitor.tcc.infra.security.RateLimitExceededException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;


import java.time.format.DateTimeParseException;
import java.util.List;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(com.eranitor.tcc.domain.ciclo.CicloException.class)
    public ResponseEntity<ErrorResponseDTO> handleCiclo(com.eranitor.tcc.domain.ciclo.CicloException ex) {
        return ResponseEntity.status(ex.status()).body(new ErrorResponseDTO(ex.status(), ex.code(), ex.code(), ex.details().isEmpty()?null:ex.details()));
    }

    @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponseDTO> handleIntegrity(org.springframework.dao.DataIntegrityViolationException ex) {
        for(Throwable cause=ex;cause!=null;cause=cause.getCause()) {
            if(cause instanceof java.sql.SQLException sql && "23503".equals(sql.getSQLState())) {
                try {
                    Object diagnostic=sql.getClass().getMethod("getServerErrorMessage").invoke(sql);
                    String constraint=(String)diagnostic.getClass().getMethod("getConstraint").invoke(diagnostic);
                    if("ciclo_materia_materia_id_usuario_id_fkey".equals(constraint))
                        return ResponseEntity.status(409).body(new ErrorResponseDTO(409,"MATERIA_EM_CICLO_ATIVO","Matéria vinculada a ciclo ativo.",null));
                } catch(ReflectiveOperationException ignored) { }
            }
        }
        return handleRunTimeException(ex);
    }

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /**
     * Datas em query/path e corps malformados são erro do cliente, não do servidor.
     * A mensagem da exceção pode conter trechos internos e nunca é devolvida.
     */
    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            DateTimeParseException.class,
            MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<ErrorResponseDTO> handleFormatoInvalido(Exception ex) {
        log.warn("Requisição com formato inválido: {}", ex.getMessage());

        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(new ErrorResponseDTO(
                        HttpStatus.BAD_REQUEST.value(),
                        "VALIDACAO", "Data ou formato inválido na requisição.", null
                ));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponseDTO> handleIllegalArgumentException(IllegalArgumentException ex) {
        log.warn("Argumento inválido: {}", ex.getMessage());
        ErrorResponseDTO error = new ErrorResponseDTO(
                HttpStatus.BAD_REQUEST.value(),
                "VALIDACAO", "Requisição inválida. Verifique os dados enviados.", null
        );

        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(error);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponseDTO> handleValidation(MethodArgumentNotValidException ex) {

        List<String> errors = ex.getBindingResult()
                .getFieldErrors()
                .stream()
                .map(fieldError ->
                        fieldError.getField() + ": "
                                + fieldError.getDefaultMessage())
                .toList();

        ErrorResponseDTO error = new ErrorResponseDTO(
                HttpStatus.BAD_REQUEST.value(),
                "Erro de validação dos campos",
                errors
        );

        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(error);
    }

    @ExceptionHandler(AcessoNegadoException.class)
    public ResponseEntity<ErrorResponseDTO> handleAcessoNegado(AcessoNegadoException ex) {
        log.warn("Acesso negado: {}", ex.getMessage());

        ErrorResponseDTO error = new ErrorResponseDTO(
                HttpStatus.FORBIDDEN.value(),
                ex.getMessage()
        );

        return ResponseEntity
                .status(HttpStatus.FORBIDDEN)
                .body(error);
    }

    /**
     * Banco fora do ar, pool esgotado ou timeout de conexão: é
     * indisponibilidade temporária, não erro de programação.
     */
    @ExceptionHandler({
            DataAccessResourceFailureException.class,
            TransientDataAccessException.class
    })
    public ResponseEntity<ErrorResponseDTO> handleBancoIndisponivel(DataAccessException ex) {
        log.error("Falha de acesso ao banco de dados: {}", ex.getMessage(), ex);

        ErrorResponseDTO error = new ErrorResponseDTO(
                HttpStatus.SERVICE_UNAVAILABLE.value(),
                "SERVICO_INDISPONIVEL", "Serviço indisponível no momento. Tente novamente em instantes.", null
        );

        return ResponseEntity
                .status(HttpStatus.SERVICE_UNAVAILABLE)
                .header("Retry-After", "5")
                .body(error);
    }

    /**
     * Falha ao consultar o banco durante a autenticação (login).
     */
    @ExceptionHandler(InternalAuthenticationServiceException.class)
    public ResponseEntity<ErrorResponseDTO> handleFalhaNaAutenticacao(
            InternalAuthenticationServiceException ex) {

        log.error("Falha interna ao autenticar: {}", ex.getMessage(), ex);

        ErrorResponseDTO error = new ErrorResponseDTO(
                HttpStatus.SERVICE_UNAVAILABLE.value(),
                "SERVICO_INDISPONIVEL", "Serviço indisponível no momento. Tente novamente em instantes.", null
        );

        return ResponseEntity
                .status(HttpStatus.SERVICE_UNAVAILABLE)
                .header("Retry-After", "5")
                .body(error);
    }

    @ExceptionHandler(RateLimitExceededException.class)
    public ResponseEntity<ErrorResponseDTO> handleRateLimit(RateLimitExceededException ex) {
        return ResponseEntity
                .status(HttpStatus.TOO_MANY_REQUESTS)
                .header("Retry-After", String.valueOf(ex.getRetryAfterSeconds()))
                .body(new ErrorResponseDTO(
                        HttpStatus.TOO_MANY_REQUESTS.value(),
                        ex.getMessage()
                ));
    }

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<ErrorResponseDTO> handleRunTimeException(RuntimeException ex) {
        log.error("Erro interno não tratado (RuntimeException): {}", ex.getMessage(), ex);

        ErrorResponseDTO error = new ErrorResponseDTO(
                HttpStatus.INTERNAL_SERVER_ERROR.value(),
                "ERRO_INTERNO", "Ocorreu um erro interno no servidor", null
        );

        return ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(error);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponseDTO> handleException(Exception ex) {
        log.error("Erro inesperado não tratado: {}", ex.getMessage(), ex);

        ErrorResponseDTO error = new ErrorResponseDTO(
                HttpStatus.INTERNAL_SERVER_ERROR.value(),
                "ERRO_INTERNO", "Ocorreu um erro inesperado", null
        );

        return ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(error);
    }

    @ExceptionHandler(ValidacaoException.class)
    public ResponseEntity<ErrorResponseDTO> handleValidacaoException (ValidacaoException ex) {
        ErrorResponseDTO error = new ErrorResponseDTO(
                HttpStatus.BAD_REQUEST.value(),
                "VALIDACAO", ex.getMessage(), null
        );

        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(error);
    }

    @ExceptionHandler(UsuarioNaoEncontradoException.class)
    public ResponseEntity<ErrorResponseDTO> handleUsuarioNaoEncontradoException (UsuarioNaoEncontradoException ex) {
        ErrorResponseDTO error = new ErrorResponseDTO(
                HttpStatus.NOT_FOUND.value(),
                ex.getMessage()
        );

        return ResponseEntity
                .status(HttpStatus.NOT_FOUND)
                .body(error);
    }

    @ExceptionHandler(MateriaException.class)
    public ResponseEntity<ErrorResponseDTO> handleMateriaException (MateriaException ex) {
        ErrorResponseDTO error = new ErrorResponseDTO(
                HttpStatus.NOT_FOUND.value(),
                ex.getMessage()
        );

        return ResponseEntity
                .status(HttpStatus.NOT_FOUND)
                .body(error);
    }
}

package com.eranitor.tcc.dto;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorResponseDTO(int status,String code,String message,LocalDateTime timestamp,Map<String,Object> details,List<String> errors) {
 public ErrorResponseDTO(int status,String message) { this(status,"GERAL",message,LocalDateTime.now(),null,null); }
 public ErrorResponseDTO(int status,String message,List<String> errors) { this(status,"VALIDACAO",message,LocalDateTime.now(),null,errors); }
 public ErrorResponseDTO(int status,String code,String message,Map<String,Object> details) { this(status,code,message,LocalDateTime.now(),details,null); }
 public ErrorResponseDTO(int status,String message,LocalDateTime timestamp,List<String> errors) { this(status,errors==null?"GERAL":"VALIDACAO",message,timestamp,null,errors); }
}

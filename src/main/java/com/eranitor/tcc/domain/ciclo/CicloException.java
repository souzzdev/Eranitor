package com.eranitor.tcc.domain.ciclo;
import java.util.Map;
public class CicloException extends RuntimeException {
    private final String code;
    private final int status;
    private final Map<String,Object> details;
    public CicloException(String code,int status) { this(code,status,Map.of()); }
    public CicloException(String code,int status,Map<String,Object> details) { super(code);this.code=code;this.status=status;this.details=Map.copyOf(details); }
    public String code() { return code; }
    public int status() { return status; }
    public Map<String,Object> details() { return details; }
}

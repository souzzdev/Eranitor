package com.eranitor.tcc.services;
import com.eranitor.tcc.domain.ciclo.*;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.dao.DataAccessResourceFailureException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class CicloRetryTest {
    @Test void retriesTransientSqlStatesOnlyAndStopsAfterThreeAttempts() {
        for(String state:new String[]{"40001","40P01"}) {
            var attempts=new AtomicInteger();
            assertEquals("done",CicloService.tentar(()->{if(attempts.incrementAndGet()<3)throw failure(state);return "done";}));
            assertEquals(3,attempts.get());attempts.set(0);
            assertEquals("CONFLITO_CONCORRENCIA",assertThrows(CicloException.class,()->CicloService.tentar(()->{attempts.incrementAndGet();throw failure(state);})).code());
            assertEquals(3,attempts.get());
        }
        var attempts=new AtomicInteger();
        assertThrows(DataAccessResourceFailureException.class,()->CicloService.tentar(()->{attempts.incrementAndGet();throw failure("23514");}));
        assertEquals(1,attempts.get());
    }
    @Test void validatesMaximumAndDuplicateSubjectsBeforePersistence() {
        assertThrows(CicloException.class,()->new ConfiguracaoCiclo(41,java.util.List.of(new ConfiguracaoCiclo.Item(1,1,1))));
        assertEquals("MATERIA_REPETIDA",assertThrows(CicloException.class,()->new ConfiguracaoCiclo(1,java.util.List.of(new ConfiguracaoCiclo.Item(1,1,1),new ConfiguracaoCiclo.Item(1,2,2)))).code());
        assertThrows(CicloException.class,()->new ConfiguracaoCiclo(1,java.util.stream.LongStream.rangeClosed(1,41).mapToObj(i->new ConfiguracaoCiclo.Item(i,1,1)).toList()));
    }
    static RuntimeException failure(String state) {return new DataAccessResourceFailureException("synthetic",new SQLException("synthetic",state));}
}

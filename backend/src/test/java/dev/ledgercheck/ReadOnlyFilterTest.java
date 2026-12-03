package dev.ledgercheck;

import static org.assertj.core.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
class ReadOnlyFilterTest {
    @Test void rejectsWritesBeforeMultipartParsing()throws Exception{
        for(String method:java.util.List.of("POST","PUT","PATCH","DELETE")) {
            var response=new MockHttpServletResponse();
            new ReadOnlyFilter(true,new ObjectMapper()).doFilter(new MockHttpServletRequest(method,"/api/v1/imports/refunds"),response,(a,b)->{throw new AssertionError("Write reached controller");});
            assertThat(response.getStatus()).isEqualTo(403);assertThat(response.getContentAsString()).contains("read-only");
        }
    }
    @Test void localWritesAndReadOnlyGetsRemainAvailable()throws Exception{
        for(boolean readOnly:java.util.List.of(true,false)) {
            var chain=new MockFilterChain();var response=new MockHttpServletResponse();
            new ReadOnlyFilter(readOnly,new ObjectMapper()).doFilter(new MockHttpServletRequest(readOnly?"GET":"POST","/api/v1/reconciliations/latest"),response,chain);
            assertThat(chain.getRequest()).isNotNull();
        }
    }
}

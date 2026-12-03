package dev.ledgercheck;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(0)
public class ReadOnlyFilter extends OncePerRequestFilter {
    private final boolean readOnly;
    private final ObjectMapper json;
    public ReadOnlyFilter(@Value("${app.read-only}") boolean readOnly,ObjectMapper json) {this.readOnly=readOnly;this.json=json;}
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain) throws ServletException,IOException {
        if (readOnly && request.getRequestURI().startsWith("/api/") && !Set.of("GET","HEAD","OPTIONS").contains(request.getMethod())) {
            response.setStatus(403);response.setContentType("application/json");
            json.writeValue(response.getOutputStream(),new Models.ErrorResponse("This demo is read-only. Run LedgerCheck locally to import CSVs.",java.util.List.of()));
            return;
        }
        chain.doFilter(request,response);
    }
}

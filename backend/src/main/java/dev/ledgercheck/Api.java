package dev.ledgercheck;

import static dev.ledgercheck.Models.*;
import java.io.IOException;
import java.time.*;
import java.time.format.DateTimeParseException;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.config.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class Api {
    private final LedgerService ledger;
    public Api(LedgerService ledger) { this.ledger=ledger; }
    @PostMapping(value="/imports/{kind}",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ImportResult ingest(@PathVariable String kind,@RequestParam("file") MultipartFile file,@RequestParam(required=false) String asOf) throws IOException {
        LocalDate date;
        try {
            if (asOf!=null && !asOf.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) throw new DateTimeParseException("date",asOf,0);
            date=asOf==null?LocalDate.now(ZoneOffset.UTC):LocalDate.parse(asOf);
        } catch (DateTimeParseException ex) { throw new InvalidImport("Invalid reconciliation date.",List.of(new RowError(0,"asOf","Use a real date in YYYY-MM-DD format."))); }
        return ledger.ingest(kind,file.getBytes(),file.getOriginalFilename(),date);
    }
    @GetMapping("/reconciliations/latest") public Result latest() { return ledger.get(null); }
    @GetMapping("/reconciliations/{id}") public Result run(@PathVariable String id) { return ledger.get(id); }
    @GetMapping("/reconciliations") public List<RunInfo> history() { return ledger.history(); }
    @GetMapping("/health") public java.util.Map<String,String> health() { return java.util.Map.of("status","UP"); }
    @GetMapping("/config") public java.util.Map<String,Boolean> config(@Value("${app.read-only}") boolean readOnly) { return java.util.Map.of("readOnly",readOnly); }
    @ExceptionHandler(InvalidImport.class)
    public ResponseEntity<ErrorResponse> invalid(InvalidImport ex) { return ResponseEntity.badRequest().body(new ErrorResponse(ex.getMessage(),ex.errors)); }
    @ExceptionHandler({MaxUploadSizeExceededException.class})
    public ResponseEntity<ErrorResponse> large(Exception ex) { return ResponseEntity.status(413).body(new ErrorResponse("File exceeds the 5 MB limit.",List.of())); }
    @ExceptionHandler({org.springframework.web.bind.MissingServletRequestParameterException.class,org.springframework.web.multipart.support.MissingServletRequestPartException.class})
    public ResponseEntity<ErrorResponse> missing(Exception ex) { return ResponseEntity.badRequest().body(new ErrorResponse("A CSV file is required.",List.of())); }
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErrorResponse> absent(ResponseStatusException ex) { return ResponseEntity.status(ex.getStatusCode()).body(new ErrorResponse(ex.getReason(),List.of())); }
    @Configuration static class Cors {
        @Bean WebMvcConfigurer corsConfigurer(@Value("${app.allowed-origin}") String origin) {
            return new WebMvcConfigurer() { @Override public void addCorsMappings(CorsRegistry registry) { registry.addMapping("/api/**").allowedOrigins(origin).allowedMethods("GET","POST"); } };
        }
    }
}

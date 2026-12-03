package dev.ledgercheck;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public final class Models {
    private Models() {}
    public record RowError(long row, String field, String reason) {}
    public record ErrorResponse(String message, List<RowError> rowErrors) {}
    public record ImportResult(String importId, String status, int insertedRows, int skippedRows, String runId) {}
    public record Source(String kind, String recordId, String fileName, int row, Map<String, String> values) {}
    public record Finding(String id, String type, String orderId, Long expectedMinor, Long reportedMinor, String message, List<Source> sources) {}
    public record Summary(int orderCount, int matchedOrderCount, int pendingOrderCount, int affectedOrderCount, long expectedNetMinor, long reportedNetMinor) {}
    public record Result(String runId, LocalDate asOf, String currency, Summary summary, List<Finding> findings) {}
    public record RunInfo(String runId, LocalDate asOf, String createdAt) {}
    public record ParsedRow(int row, String id, String orderId, Map<String, String> values) {}
    public static class InvalidImport extends RuntimeException {
        public final List<RowError> errors;
        public InvalidImport(String message, List<RowError> errors) { super(message); this.errors = errors; }
    }
}

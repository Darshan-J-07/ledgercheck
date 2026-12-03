package dev.ledgercheck;

import static dev.ledgercheck.Models.*;
import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.*;
import org.apache.commons.csv.*;

public final class CsvInput {
    public static final Map<String, List<String>> HEADERS = Map.of(
        "orders", List.of("order_id", "gross_minor", "expected_fee_minor", "payout_due_date"),
        "refunds", List.of("refund_id", "order_id", "refund_minor"),
        "payouts", List.of("payout_id", "order_id", "reported_refund_minor", "net_minor"));
    private CsvInput() {}
    public static List<ParsedRow> parse(String kind, byte[] bytes) {
        var headers = HEADERS.get(kind);
        if (headers == null) throw new InvalidImport("Choose orders, refunds, or payouts.", List.of());
        List<ParsedRow> rows = new ArrayList<>();
        List<RowError> errors = new ArrayList<>();
        try {
            String input = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString();
            if (input.startsWith("\uFEFF")) input = input.substring(1);
            // Index physical line starts once. CSV character positions refer to this
            // decoded StringReader, so embedded newlines and CRLF stay accurate.
            List<Long> lineStarts = new ArrayList<>();
            lineStarts.add(0L);
            for (int i=0;i<input.length();i++) {
                char c=input.charAt(i);
                if (c=='\r') {
                    if (i+1<input.length() && input.charAt(i+1)=='\n') i++;
                    lineStarts.add((long)i+1);
                } else if (c=='\n') lineStarts.add((long)i+1);
            }
            try (var parser = CSVFormat.RFC4180.builder().setHeader().setSkipHeaderRecord(true)
                    .setIgnoreEmptyLines(false).get().parse(new StringReader(input))) {
                if (!parser.getHeaderNames().equals(headers))
                    throw new InvalidImport("CSV headers must match the selected type and order.", List.of(new RowError(1,"headers",String.join(",",headers))));
                for (var row : parser) {
                    int position=Collections.binarySearch(lineStarts,row.getCharacterPosition());
                    int number=position>=0?position+1:-position-1;
                    if (row.getRecordNumber() > 10000) throw new InvalidImport("Maximum 10,000 data rows per file.", List.of());
                    if (row.size() != headers.size()) { errors.add(new RowError(number,"row","Wrong number of columns.")); continue; }
                    Map<String,String> values = new LinkedHashMap<>();
                    for (String field : headers) {
                        String value = row.get(field); values.put(field,value);
                        String reason = null;
                        if (value.isBlank()) reason = "Required field.";
                        else if (field.endsWith("_id") && !value.matches("[A-Za-z0-9][A-Za-z0-9_.:-]{0,99}")) reason = "Use 1–100 letters, digits, dots, colons, underscores or hyphens.";
                        else if (field.endsWith("_minor")) {
                            try {
                                if (!value.matches("0|[1-9][0-9]*") || Long.parseLong(value) > 10_000_000_000L)
                                    reason = "Use integer paise between 0 and 10000000000.";
                            } catch (NumberFormatException ex) { reason = "Amount is outside the supported integer range."; }
                        } else if (field.equals("payout_due_date")) {
                            try { if (!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) throw new DateTimeParseException("date",value,0); LocalDate.parse(value); }
                            catch (DateTimeParseException ex) { reason = "Use a real date in YYYY-MM-DD format."; }
                        }
                        if (reason != null) errors.add(new RowError(number,field,reason));
                    }
                    rows.add(new ParsedRow(number, values.get(headers.get(0)), values.get("order_id"),values));
                }
            }
        } catch (InvalidImport ex) { throw ex; }
        catch (IOException | UncheckedIOException | IllegalArgumentException ex) {
            throw new InvalidImport("Cannot read CSV. Use UTF-8 and correctly quoted, single-line fields.", List.of());
        }
        if (rows.isEmpty() && errors.isEmpty()) errors.add(new RowError(2,"row","Include at least one data row."));
        if (!errors.isEmpty()) throw new InvalidImport("No rows imported. Correct the file and try again.", errors);
        return rows;
    }
}

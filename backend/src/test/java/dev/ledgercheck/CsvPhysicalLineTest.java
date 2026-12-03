package dev.ledgercheck;

import static dev.ledgercheck.Models.*;
import static org.assertj.core.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CsvPhysicalLineTest {
    @ParameterizedTest
    @ValueSource(strings={"\n","\r\n","\r"})
    void reportsPhysicalStartLinesAfterMultilineRecord(String newline) {
        String input="\uFEFFrefund_id,order_id,refund_minor"+newline+
            "\"REF"+newline+"BROKEN\",ORD-001,100"+newline+
            "REF-INVALID,ORD-001,not-a-number"+newline;
        assertThatThrownBy(()->CsvInput.parse("refunds",input.getBytes(StandardCharsets.UTF_8)))
            .isInstanceOfSatisfying(InvalidImport.class,error->{
                assertThat(error.errors).contains(new RowError(2,"refund_id","Use 1–100 letters, digits, dots, colons, underscores or hyphens."));
                assertThat(error.errors).anySatisfy(row->{assertThat(row.field()).isEqualTo("refund_minor");assertThat(row.row()).isEqualTo(4);});
            });
    }
}

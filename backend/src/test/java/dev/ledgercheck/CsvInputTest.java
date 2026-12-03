package dev.ledgercheck;
import static org.assertj.core.api.Assertions.*;
import static dev.ledgercheck.Models.*;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
class CsvInputTest {
    void invalid(String kind,String csv){assertThatThrownBy(()->CsvInput.parse(kind,csv.getBytes(StandardCharsets.UTF_8))).isInstanceOf(InvalidImport.class);}
    @Test void rejectsWrongAndDuplicateHeaders(){invalid("orders","order_id,gross_minor,gross_minor,payout_due_date\nO1,1,1,2026-12-04");invalid("payouts","order_id,net_minor\nO1,10");}
    @Test void rejectsMissingFieldsFractionalAndOverflowAmounts(){invalid("refunds","refund_id,order_id,refund_minor\nR1,,1.5\nR2,O1,9999999999999999999999");}
    @Test void rejectsMalformedUtf8(){assertThatThrownBy(()->CsvInput.parse("orders",new byte[]{(byte)0xc3,(byte)0x28})).isInstanceOf(InvalidImport.class);}
    @Test void rejectsEmptyHeaderOnlyUnknownTypeAndExtraColumns(){invalid("orders","");invalid("refunds","refund_id,order_id,refund_minor\n");invalid("other","x\n1");invalid("refunds","refund_id,order_id,refund_minor\nR1,O1,0,extra");}
    @Test void supportsBomCrLfAndQuotedFields(){var csv="\uFEFFrefund_id,order_id,refund_minor\r\n\"R1\",O1,0\r\n";assertThat(CsvInput.parse("refunds",csv.getBytes(StandardCharsets.UTF_8))).hasSize(1).first().satisfies(r->assertThat(r.row()).isEqualTo(2));}
}

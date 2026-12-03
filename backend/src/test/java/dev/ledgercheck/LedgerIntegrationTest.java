package dev.ledgercheck;

import static dev.ledgercheck.Models.*;
import static org.assertj.core.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(properties={
    "spring.datasource.url=${TEST_DATABASE_URL:jdbc:postgresql://localhost:54329/ledgercheck?currentSchema=ledgercheck_test}",
    "spring.flyway.schemas=ledgercheck_test", "spring.flyway.default-schema=ledgercheck_test", "spring.flyway.create-schemas=true"
})
class LedgerIntegrationTest {
    @Autowired LedgerService ledger;
    @Autowired JdbcTemplate db;
    final LocalDate day=LocalDate.of(2026,12,4);
    @BeforeEach void clearTestSchema(){ db.execute("TRUNCATE import_rows, source_records, imports, reconciliation_runs RESTART IDENTITY CASCADE"); }
    byte[] fixture(String name)throws Exception{return Files.readAllBytes(Path.of("fixtures",name+".csv"));}
    ImportResult file(String kind,String name)throws Exception{return ledger.ingest(kind,fixture(name),name+".csv",day);}
    ImportResult csv(String kind,String value,LocalDate asOf){return ledger.ingest(kind,value.getBytes(StandardCharsets.UTF_8),"test.csv",asOf);}
    void baseline()throws Exception{file("orders","orders");file("refunds","refunds");file("payouts","payouts");}
    long count(String table){return db.queryForObject("SELECT count(*) FROM "+table,Long.class);}
    @Test void fixtureTotalsAndSourceTrace()throws Exception{
        baseline();var r=ledger.get(null);
        assertThat(r.summary()).isEqualTo(new Summary(3,1,0,2,220200,166200));
        assertThat(r.findings()).extracting(Finding::type).containsExactly("MISSING_PAYOUT","REFUND_MISMATCH","NET_MISMATCH");
        var missing=r.findings().get(0);assertThat(missing.expectedMinor()).isEqualTo(59000L);assertThat(missing.reportedMinor()).isNull();
        assertThat(missing.sources().get(0)).satisfies(s->{assertThat(s.recordId()).isEqualTo("ORD-002");assertThat(s.fileName()).isEqualTo("orders.csv");assertThat(s.row()).isEqualTo(3);assertThat(s.values().get("payout_due_date")).isEqualTo("2026-12-04");});
        assertThat(r.findings().get(1).sources()).extracting(Source::fileName).containsExactly("orders.csv","refunds.csv","payouts.csv");
    }
    @Test void exactReplayAndDifferentFileCountOnce()throws Exception{
        file("orders","orders");file("refunds","refunds");var first=file("payouts","payouts");
        var replay=file("payouts","payouts");assertThat(replay.status()).isEqualTo("REPLAYED");assertThat(replay.importId()).isEqualTo(first.importId());assertThat(replay.insertedRows()).isZero();assertThat(replay.skippedRows()).isEqualTo(2);
        var reordered=file("payouts","payouts-same-records");assertThat(reordered.status()).isEqualTo("IMPORTED");assertThat(reordered.insertedRows()).isZero();assertThat(reordered.skippedRows()).isEqualTo(2);
        assertThat(db.queryForObject("select count(*) from source_records where kind='payouts'",Long.class)).isEqualTo(2);
        assertThat(ledger.get(null).summary().reportedNetMinor()).isEqualTo(166200);
    }
    @Test void concurrentFirstImportsSerializeAndDeduplicate()throws Exception{
        file("orders","orders");file("refunds","refunds");
        var pool=Executors.newFixedThreadPool(6);var gate=new CountDownLatch(1);
        try{List<Future<ImportResult>> futures=new ArrayList<>();
            for(int i=0;i<6;i++){final String name=i%2==0?"payouts":"payouts-same-records";futures.add(pool.submit(()->{gate.await();return file("payouts",name);}));}
            gate.countDown();int inserted=0;Set<String> importIds=new HashSet<>();for(var f:futures){var r=f.get(20,TimeUnit.SECONDS);inserted+=r.insertedRows();importIds.add(r.importId());}
            assertThat(inserted).isEqualTo(2);assertThat(importIds).hasSize(2);
            assertThat(ledger.get(null).summary().reportedNetMinor()).isEqualTo(166200);
            assertThat(db.queryForObject("select count(*) from source_records where kind='payouts'",Long.class)).isEqualTo(2);
        }finally{pool.shutdownNow();}
    }
    @Test void conflictRejectsWholeFileAndDoesNotCreateRun()throws Exception{
        baseline();long before=count("source_records"),imports=count("imports"),runs=count("reconciliation_runs");
        assertThatThrownBy(()->file("payouts","payouts-conflict")).isInstanceOfSatisfying(InvalidImport.class,e->{assertThat(e.errors).hasSize(1);assertThat(e.errors.get(0).row()).isEqualTo(3);assertThat(e.errors.get(0).field()).isEqualTo("payout_id");});
        assertThat(count("source_records")).isEqualTo(before);assertThat(count("imports")).isEqualTo(imports);assertThat(count("reconciliation_runs")).isEqualTo(runs);
        assertThat(db.queryForObject("select count(*) from source_records where record_id='PAY-NEW'",Long.class)).isZero();
    }
    @Test void latePayoutClearsLatestButPreservesEarlierSnapshot()throws Exception{
        baseline();var before=ledger.get(null);file("payouts","payouts-late");var after=ledger.get(null);
        assertThat(after.summary()).isEqualTo(new Summary(3,2,0,1,220200,225200));
        assertThat(after.findings()).extracting(Finding::type).containsExactly("REFUND_MISMATCH","NET_MISMATCH");
        assertThat(ledger.get(before.runId())).isEqualTo(before);
        assertThatThrownBy(()->db.update("update reconciliation_runs set as_of='2026-01-01' where id=?::uuid",before.runId())).hasMessageContaining("immutable");
    }
    @Test void pendingBeforeDueAndMissingOnDueDate()throws Exception{
        var early=ledger.ingest("orders",fixture("orders"),"orders.csv",day.minusDays(1));
        assertThat(ledger.get(early.runId()).summary().pendingOrderCount()).isEqualTo(3);assertThat(ledger.get(null).findings()).isEmpty();
        file("orders","orders");assertThat(ledger.get(null).summary().affectedOrderCount()).isEqualTo(3);
    }
    @Test void unmatchedPayoutAndRefundResolveWhenOrderArrives()throws Exception{
        file("payouts","payouts");file("refunds","refunds");var before=ledger.get(null);
        assertThat(before.findings()).hasSize(4).allMatch(f->f.type().equals("UNKNOWN_ORDER"));
        file("orders","orders");assertThat(ledger.get(null).findings()).noneMatch(f->f.type().equals("UNKNOWN_ORDER"));
        assertThat(ledger.get(before.runId())).isEqualTo(before);
    }
    @Test void distinctPayoutIdsForOneOrderExposeBothSources()throws Exception{
        baseline();csv("payouts","payout_id,order_id,reported_refund_minor,net_minor\nPAY-SECOND,ORD-001,10000,88000\n",day);
        var finding=ledger.get(null).findings().stream().filter(f->f.type().equals("MULTIPLE_PAYOUTS")).findFirst().orElseThrow();
        assertThat(finding.sources()).extracting(Source::recordId).contains("PAY-001","PAY-SECOND","ORD-001");assertThat(finding.reportedMinor()).isEqualTo(176000L);
    }
    @Test void duplicateIdsWithinFileCountOnceAndConflictRollsBack(){
        var r=csv("payouts","payout_id,order_id,reported_refund_minor,net_minor\nP1,O1,0,100\nP1,O1,0,100\n",day);
        assertThat(r.insertedRows()).isEqualTo(1);assertThat(r.skippedRows()).isEqualTo(1);
        assertThatThrownBy(()->csv("payouts","payout_id,order_id,reported_refund_minor,net_minor\nP2,O1,0,100\nP2,O1,0,101\n",day)).isInstanceOf(InvalidImport.class);
        assertThat(count("source_records")).isEqualTo(1);
    }
    @Test void invalidRowLeavesValidRowUnwritten(){
        assertThatThrownBy(()->csv("orders","order_id,gross_minor,expected_fee_minor,payout_due_date\nO1,100,0,2026-12-04\nO2,-1,1,2026-02-30\n",day))
            .isInstanceOfSatisfying(InvalidImport.class,e->assertThat(e.errors).hasSize(2));
        assertThat(count("source_records")).isZero();assertThat(count("imports")).isZero();
    }
    @Test void multilineErrorsUsePhysicalLinesAndRejectValidTrailingRow(){
        assertThatThrownBy(()->csv("refunds","\uFEFFrefund_id,order_id,refund_minor\r\n\"REF\r\nBROKEN\",ORD-001,100\r\nREF-BAD,ORD-001,invalid\r\nREF-VALID,ORD-001,10\r\n",day))
            .isInstanceOfSatisfying(InvalidImport.class,e->{
                assertThat(e.errors).anyMatch(r->r.field().equals("refund_id")&&r.row()==2);
                assertThat(e.errors).anyMatch(r->r.field().equals("refund_minor")&&r.row()==4);
            });
        assertThat(count("source_records")).isZero();assertThat(count("imports")).isZero();assertThat(count("reconciliation_runs")).isZero();
    }
}

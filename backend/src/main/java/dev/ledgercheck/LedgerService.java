package dev.ledgercheck;

import static dev.ledgercheck.Models.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LedgerService {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    public LedgerService(JdbcTemplate db, ObjectMapper json) { this.db=db; this.json=json; }
    private String encode(Object value) {
        try { return json.writeValueAsString(value); } catch (Exception ex) { throw new IllegalStateException(ex); }
    }
    private Map<String,String> values(String value) {
        try { return json.readValue(value,new TypeReference<Map<String,String>>(){}); }
        catch (Exception ex) { throw new IllegalStateException(ex); }
    }
    private String digest(byte[] value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value)); }
        catch (Exception ex) { throw new IllegalStateException(ex); }
    }
    @Transactional
    public ImportResult ingest(String kind, byte[] bytes, String filename, LocalDate asOf) {
        var rows = CsvInput.parse(kind,bytes);
        // A fixed transaction-scoped lock serializes all ledger writers across processes.
        // Read-committed statements after acquisition see the preceding import's commit.
        db.execute("SELECT pg_advisory_xact_lock(74129031)");
        String hash=digest(bytes);
        var prior=db.queryForList("SELECT id::text FROM imports WHERE kind=? AND digest=?",String.class,kind,hash);
        if (!prior.isEmpty()) return new ImportResult(prior.get(0),"REPLAYED",0,rows.size(),reconcile(asOf).runId());
        Map<String,Map<String,String>> seen=new HashMap<>();
        db.query("SELECT record_id,payload::text FROM source_records WHERE kind=?",rs -> {
            seen.put(rs.getString(1),values(rs.getString(2)));
        },kind);
        List<RowError> errors=new ArrayList<>();
        for (var row:rows) {
            var old=seen.putIfAbsent(row.id(),row.values());
            if (old!=null && !old.equals(row.values())) errors.add(new RowError(row.row(),CsvInput.HEADERS.get(kind).get(0),"ID "+row.id()+" already has different values. Use the original row or a new ID."));
        }
        if (!errors.isEmpty()) throw new InvalidImport("File rejected atomically. No ledger records changed.",errors);
        String importId=UUID.randomUUID().toString();
        String safeName=(filename==null?kind+".csv":filename.replace('\\','/'));
        safeName=safeName.substring(safeName.lastIndexOf('/')+1);
        if (safeName.length()>200) safeName=safeName.substring(safeName.length()-200);
        db.update("INSERT INTO imports(id,kind,digest,filename) VALUES(?::uuid,?,?,?)",importId,kind,hash,safeName);
        int inserted=0;
        for (var row:rows) {
            inserted+=db.update("INSERT INTO source_records(kind,record_id,order_id,payload,import_id,source_row) VALUES(?,?,?,?::jsonb,?::uuid,?) ON CONFLICT(kind,record_id) DO NOTHING",
                kind,row.id(),row.orderId(),encode(row.values()),importId,row.row());
            db.update("INSERT INTO import_rows(import_id,source_row,kind,record_id) VALUES(?::uuid,?,?,?)",importId,row.row(),kind,row.id());
        }
        var run=reconcile(asOf);
        return new ImportResult(importId,"IMPORTED",inserted,rows.size()-inserted,run.runId());
    }
    private long amount(Source s,String key) { return Long.parseLong(s.values().get(key)); }
    private Finding finding(String type,String order,Long expected,Long reported,String message,List<Source> sources) {
        return new Finding(UUID.randomUUID().toString(),type,order,expected,reported,message,List.copyOf(sources));
    }
    private Result reconcile(LocalDate asOf) {
        List<Source> all=db.query("SELECT s.kind,s.record_id,i.filename,s.source_row,s.payload::text FROM source_records s JOIN imports i ON i.id=s.import_id ORDER BY s.kind,s.record_id",
            (rs,n)->new Source(rs.getString(1),rs.getString(2),rs.getString(3),rs.getInt(4),values(rs.getString(5))));
        Map<String,Source> orders=new TreeMap<>();
        Map<String,List<Source>> refunds=new HashMap<>(),payouts=new HashMap<>();
        for (var source:all) {
            String order=source.values().get("order_id");
            if (source.kind().equals("orders")) orders.put(order,source);
            else (source.kind().equals("refunds")?refunds:payouts).computeIfAbsent(order,k->new ArrayList<>()).add(source);
        }
        List<Finding> findings=new ArrayList<>();
        long expectedTotal=0,reportedTotal=0;
        int matched=0,pending=0,affected=0;
        for (var source:all) {
            if (source.kind().equals("payouts")) reportedTotal=Math.addExact(reportedTotal,amount(source,"net_minor"));
            if (!source.kind().equals("orders") && !orders.containsKey(source.values().get("order_id")))
                findings.add(finding("UNKNOWN_ORDER",source.values().get("order_id"),null,source.kind().equals("payouts")?amount(source,"net_minor"):amount(source,"refund_minor"),"No source order exists for this "+source.kind()+" record. It will be re-evaluated after an order import.",List.of(source)));
        }
        for (var entry:orders.entrySet()) {
            String id=entry.getKey(); Source order=entry.getValue();
            var refundRows=refunds.getOrDefault(id,List.of());
            var payoutRows=payouts.getOrDefault(id,List.of());
            long refund=0;
            for (var row:refundRows) refund=Math.addExact(refund,amount(row,"refund_minor"));
            long expected=Math.subtractExact(Math.subtractExact(amount(order,"gross_minor"),refund),amount(order,"expected_fee_minor"));
            expectedTotal=Math.addExact(expectedTotal,expected);
            List<Source> sources=new ArrayList<>(); sources.add(order); sources.addAll(refundRows); sources.addAll(payoutRows);
            int before=findings.size();
            if (payoutRows.isEmpty()) {
                LocalDate due=LocalDate.parse(order.values().get("payout_due_date"));
                if (asOf.isBefore(due)) pending++;
                else findings.add(finding("MISSING_PAYOUT",id,expected,null,"Payout was due on "+due+". No payout record has arrived.",sources));
            } else if (payoutRows.size()>1) {
                long reported=0; for (var p:payoutRows) reported=Math.addExact(reported,amount(p,"net_minor"));
                findings.add(finding("MULTIPLE_PAYOUTS",id,expected,reported,"Expected one payout; found "+payoutRows.size()+" distinct payout IDs. Review both records before settlement.",sources));
            } else {
                Source payout=payoutRows.get(0);
                if (refund!=amount(payout,"reported_refund_minor")) findings.add(finding("REFUND_MISMATCH",id,refund,amount(payout,"reported_refund_minor"),"Recorded refunds and the payout's reported refund differ. The expected net uses recorded refunds.",sources));
                if (expected!=amount(payout,"net_minor")) findings.add(finding("NET_MISMATCH",id,expected,amount(payout,"net_minor"),"Gross minus recorded refunds minus expected fee does not equal the reported net payout.",sources));
                if (before==findings.size()) matched++;
            }
            if (before!=findings.size()) affected++;
        }
        var result=new Result(UUID.randomUUID().toString(),asOf,"INR",new Summary(orders.size(),matched,pending,affected,expectedTotal,reportedTotal),List.copyOf(findings));
        db.update("INSERT INTO reconciliation_runs(id,as_of,result) VALUES(?::uuid,?,?::jsonb)",result.runId(),asOf,encode(result));
        return result;
    }
    public Result get(String id) {
        List<String> rows=id==null ? db.queryForList("SELECT result::text FROM reconciliation_runs ORDER BY sequence DESC LIMIT 1",String.class)
            : db.queryForList("SELECT result::text FROM reconciliation_runs WHERE id::text=?",String.class,id);
        if (rows.isEmpty()) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND,"No reconciliation run found.");
        try { return json.readValue(rows.get(0),Result.class); } catch (Exception ex) { throw new IllegalStateException(ex); }
    }
    public List<RunInfo> history() {
        return db.query("SELECT id::text,as_of,created_at::text FROM reconciliation_runs ORDER BY sequence DESC LIMIT 100",(rs,n)->new RunInfo(rs.getString(1),rs.getObject(2,LocalDate.class),rs.getString(3)));
    }
}

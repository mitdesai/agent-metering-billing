package dev.metering.ledger;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The ledger. Entries are only ever inserted and read: there is no update or delete here (invariant 1).
 * Amounts are signed: grants positive, charges negative, corrections either.
 */
@Repository
public class LedgerRepository {

    private final JdbcClient jdbc;

    public LedgerRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void insertGrant(String accountId, String grantId, BigDecimal amount, OffsetDateTime now) {
        jdbc.sql("""
                insert into ledger_entry (account_id, entry_type, amount, recorded_at, grant_id)
                values (:accountId, 'GRANT', :amount, :now, :grantId)
                """)
                .param("accountId", accountId)
                .param("amount", amount)
                .param("now", now)
                .param("grantId", grantId)
                .update();
    }

    /** Records a charge as a negative amount, with the rate and the parts that explain it (invariant 8). */
    public void insertCharge(String accountId, String eventId, Rate rate, BigDecimal inputPart,
            BigDecimal outputPart, OffsetDateTime now) {
        BigDecimal charge = inputPart.add(outputPart);
        jdbc.sql("""
                insert into ledger_entry (account_id, entry_type, amount, recorded_at, event_id, rate_id,
                                          input_per_1000, output_per_1000, input_part, output_part, pricing_basis)
                values (:accountId, 'CHARGE', :amount, :now, :eventId, :rateId,
                        :inputPer1000, :outputPer1000, :inputPart, :outputPart, 'RECEIVED_AT')
                """)
                .param("accountId", accountId)
                .param("amount", charge.negate())
                .param("now", now)
                .param("eventId", eventId)
                .param("rateId", rate.id())
                .param("inputPer1000", rate.inputPer1000())
                .param("outputPer1000", rate.outputPer1000())
                .param("inputPart", inputPart)
                .param("outputPart", outputPart)
                .update();
    }

    /** The grant's account and amount, if a grant with this ID was recorded. */
    public Optional<GrantEntry> findGrant(String grantId) {
        return jdbc.sql("select account_id, amount from ledger_entry where grant_id = :grantId")
                .param("grantId", grantId)
                .query((row, rowNumber) -> new GrantEntry(row.getString("account_id"), row.getBigDecimal("amount")))
                .optional();
    }

    /** The charge recorded for a usage event, if any. */
    public Optional<ChargeEntry> findCharge(String eventId) {
        return jdbc.sql("""
                select rate_id, input_per_1000, output_per_1000, input_part, output_part, amount
                from ledger_entry where event_id = :eventId
                """)
                .param("eventId", eventId)
                .query((row, rowNumber) -> new ChargeEntry(row.getLong("rate_id"), row.getBigDecimal("input_per_1000"),
                        row.getBigDecimal("output_per_1000"), row.getBigDecimal("input_part"),
                        row.getBigDecimal("output_part"), row.getBigDecimal("amount").negate()))
                .optional();
    }

    /** Records a correction: a new entry beside the original, which is never changed (invariant 6). */
    public void insertCorrection(String accountId, String correctionId, String correctsEventId,
            String correctsGrantId, BigDecimal targetAmount, String reason, BigDecimal amount, OffsetDateTime now) {
        jdbc.sql("""
                insert into ledger_entry (account_id, entry_type, amount, recorded_at, correction_id,
                                          corrects_event_id, corrects_grant_id, target_amount, reason)
                values (:accountId, 'CORRECTION', :amount, :now, :correctionId,
                        :correctsEventId, :correctsGrantId, :target, :reason)
                """)
                .param("accountId", accountId)
                .param("amount", amount)
                .param("now", now)
                .param("correctionId", correctionId)
                .param("correctsEventId", correctsEventId)
                .param("correctsGrantId", correctsGrantId)
                .param("target", targetAmount)
                .param("reason", reason)
                .update();
    }

    public Optional<CorrectionEntry> findCorrection(String correctionId) {
        return jdbc.sql("""
                select account_id, corrects_event_id, corrects_grant_id, target_amount, reason, amount
                from ledger_entry where correction_id = :correctionId
                """)
                .param("correctionId", correctionId)
                .query((row, rowNumber) -> new CorrectionEntry(row.getString("account_id"),
                        row.getString("corrects_event_id"), row.getString("corrects_grant_id"),
                        row.getBigDecimal("target_amount"), row.getString("reason"), row.getBigDecimal("amount")))
                .optional();
    }

    /** Locks the grant's entry until the transaction ends, so two corrections to it cannot overlap (D20). */
    public Optional<GrantEntry> lockGrant(String grantId) {
        return jdbc.sql("select account_id, amount from ledger_entry where grant_id = :grantId for update")
                .param("grantId", grantId)
                .query((row, rowNumber) -> new GrantEntry(row.getString("account_id"), row.getBigDecimal("amount")))
                .optional();
    }

    /** The sum of the ledger amounts of every correction to a charge (by event ID) or to a grant. */
    public BigDecimal sumCorrections(String correctsEventId, String correctsGrantId) {
        return jdbc.sql("""
                select coalesce(sum(amount), 0) from ledger_entry
                where entry_type = 'CORRECTION'
                  and (corrects_event_id = :eventId or corrects_grant_id = :grantId)
                """)
                .param("eventId", correctsEventId)
                .param("grantId", correctsGrantId)
                .query(BigDecimal.class)
                .single();
    }

    /** The usage events of an execution with their charges, oldest first. arithmetic is left null. */
    public List<ExecutionEvent> executionEvents(String accountId, String executionId) {
        return jdbc.sql("""
                select u.event_id, u.model, u.input_tokens, u.output_tokens, u.occurred_at, u.received_at,
                       l.input_per_1000, l.output_per_1000, l.input_part, l.output_part, l.amount
                from usage_event u
                join ledger_entry l on l.event_id = u.event_id
                where u.account_id = :accountId and u.execution_id = :executionId
                order by l.seq
                """)
                .param("accountId", accountId)
                .param("executionId", executionId)
                .query((row, rowNumber) -> new ExecutionEvent(row.getString("event_id"), row.getString("model"),
                        row.getLong("input_tokens"), row.getLong("output_tokens"),
                        row.getBigDecimal("input_per_1000"), row.getBigDecimal("output_per_1000"),
                        row.getBigDecimal("input_part"), row.getBigDecimal("output_part"),
                        row.getBigDecimal("amount").negate(), row.getObject("occurred_at", OffsetDateTime.class),
                        row.getObject("received_at", OffsetDateTime.class), null))
                .list();
    }

    /** The corrections to the charges of an execution, oldest first. runningBalance is left null. */
    public List<StatementLine> executionCorrections(String accountId, String executionId) {
        return jdbc.sql("""
                select l.seq, l.entry_type, l.amount, l.recorded_at, l.event_id, u.execution_id, u.model,
                       l.grant_id, l.correction_id, l.corrects_event_id as corrects, l.reason
                from ledger_entry l
                join usage_event u on u.event_id = l.corrects_event_id
                where u.account_id = :accountId and u.execution_id = :executionId
                order by l.seq
                """)
                .param("accountId", accountId)
                .param("executionId", executionId)
                .query(LedgerRepository::toLine)
                .list();
    }

    /** The balance is always computed from the ledger, never stored (decision D8). */
    public BigDecimal balance(String accountId) {
        return jdbc.sql("select coalesce(sum(amount), 0) from ledger_entry where account_id = :accountId")
                .param("accountId", accountId)
                .query(BigDecimal.class)
                .single();
    }

    /** Every entry for the account, oldest first by sequence number (decision D25). runningBalance is left null. */
    public List<StatementLine> entries(String accountId) {
        return jdbc.sql("""
                select l.seq, l.entry_type, l.amount, l.recorded_at, l.event_id, u.execution_id, u.model,
                       l.grant_id, l.correction_id, coalesce(l.corrects_event_id, l.corrects_grant_id) as corrects,
                       l.reason
                from ledger_entry l
                left join usage_event u on u.event_id = coalesce(l.event_id, l.corrects_event_id)
                where l.account_id = :accountId
                order by l.seq
                """)
                .param("accountId", accountId)
                .query(LedgerRepository::toLine)
                .list();
    }

    private static StatementLine toLine(ResultSet row, int rowNumber) throws SQLException {
        return new StatementLine(row.getLong("seq"), row.getString("entry_type"), row.getBigDecimal("amount"),
                row.getObject("recorded_at", OffsetDateTime.class), row.getString("event_id"),
                row.getString("execution_id"), row.getString("model"), row.getString("grant_id"),
                row.getString("correction_id"), row.getString("corrects"), row.getString("reason"), null);
    }
}

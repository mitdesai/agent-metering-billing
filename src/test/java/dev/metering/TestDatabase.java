package dev.metering;

import org.springframework.jdbc.core.simple.JdbcClient;

/** Test-only helpers. The service never deletes; tests clear the in-memory database between cases. */
public class TestDatabase {

    public static void clear(JdbcClient jdbc) {
        jdbc.sql("delete from ledger_entry").update();
        jdbc.sql("delete from usage_event").update();
        jdbc.sql("delete from rate").update();
        jdbc.sql("delete from account").update();
    }

    /** Row counts of every table, to prove a rejected request recorded nothing (invariant 5). */
    public static String rowCounts(JdbcClient jdbc) {
        String[] tables = {"account", "rate", "usage_event", "ledger_entry"};
        StringBuilder counts = new StringBuilder();
        for (String table : tables) {
            Long rows = jdbc.sql("select count(*) from " + table).query(Long.class).single();
            counts.append(table).append('=').append(rows).append(' ');
        }
        return counts.toString().trim();
    }
}

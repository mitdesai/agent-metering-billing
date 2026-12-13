package dev.metering;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest
class SchemaTest {

    @Autowired
    JdbcClient jdbc;

    @Test
    void tablesExist() {
        String[] tables = {"account", "rate", "usage_event", "ledger_entry"};
        for (String table : tables) {
            Long rows = jdbc.sql("select count(*) from " + table).query(Long.class).single();
            assertThat(rows).as(table).isGreaterThanOrEqualTo(0L);
        }
    }
}

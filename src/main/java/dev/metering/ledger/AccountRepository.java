package dev.metering.ledger;

import java.time.OffsetDateTime;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class AccountRepository {

    private final JdbcClient jdbc;

    public AccountRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Creates the account if it does not exist yet. Safe when two requests do it at once (design review R5). */
    public void createIfAbsent(String accountId, OffsetDateTime now) {
        jdbc.sql("insert into account (id, created_at) values (:id, :now) on conflict do nothing")
                .param("id", accountId)
                .param("now", now)
                .update();
    }

    public boolean exists(String accountId) {
        Long count = jdbc.sql("select count(*) from account where id = :id")
                .param("id", accountId)
                .query(Long.class)
                .single();
        return count > 0;
    }
}

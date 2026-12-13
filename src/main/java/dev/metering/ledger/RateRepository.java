package dev.metering.ledger;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

/** Rates are only inserted: a price change is a new row, and earlier rows stay (invariant 7). */
@Repository
public class RateRepository {

    private final JdbcClient jdbc;

    public RateRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Rate insert(String model, BigDecimal inputPer1000, BigDecimal outputPer1000, OffsetDateTime now) {
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("""
                insert into rate (model, input_per_1000, output_per_1000, effective_from, recorded_at)
                values (:model, :input, :output, :now, :now)
                """)
                .param("model", model)
                .param("input", inputPer1000)
                .param("output", outputPer1000)
                .param("now", now)
                .update(key, "id");
        long id = key.getKey().longValue();
        return new Rate(id, model, inputPer1000, outputPer1000, now);
    }

    /** The rate in force: the latest one recorded, by highest id, because times can tie (design review R9). */
    public Optional<Rate> current(String model) {
        return jdbc.sql("select * from rate where model = :model order by id desc limit 1")
                .param("model", model)
                .query(RateRepository::toRate)
                .optional();
    }

    public List<Rate> history(String model) {
        return jdbc.sql("select * from rate where model = :model order by id")
                .param("model", model)
                .query(RateRepository::toRate)
                .list();
    }

    private static Rate toRate(ResultSet row, int rowNumber) throws SQLException {
        return new Rate(row.getLong("id"), row.getString("model"),
                row.getBigDecimal("input_per_1000"), row.getBigDecimal("output_per_1000"),
                row.getObject("effective_from", OffsetDateTime.class));
    }
}

package com.company.tai.reports.catalog;

import com.company.tai.common.exception.BusinessRuleException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

// Monthly sales targets, for the whole business or one salesperson, set a year at a time.
@Service
@RequiredArgsConstructor
public class SalesTargetService {

    private final NamedParameterJdbcTemplate jdbc;

    public record TargetDto(int month, Long userId, String userName, BigDecimal amount) {}

    // amounts: month (1–12) → target; a missing or empty month has no target.
    public record SaveTargetsRequest(int year, Long userId, Map<Integer, BigDecimal> amounts) {}

    @Transactional(readOnly = true)
    public List<TargetDto> list(int year) {
        return jdbc.query("""
                SELECT EXTRACT(MONTH FROM t.month)::int AS m, t.user_id, u.full_name, t.amount
                FROM sales_targets t LEFT JOIN users u ON u.id = t.user_id
                WHERE EXTRACT(YEAR FROM t.month) = :year ORDER BY t.user_id NULLS FIRST, t.month""",
                new MapSqlParameterSource("year", year),
                (rs, i) -> new TargetDto(rs.getInt("m"), (Long) rs.getObject("user_id"), rs.getString("full_name"), rs.getBigDecimal("amount")));
    }

    @Transactional
    public List<TargetDto> save(SaveTargetsRequest request) {
        if (request.year() < 2000 || request.year() > 2100) throw new BusinessRuleException("Choose a year");
        MapSqlParameterSource p = new MapSqlParameterSource("year", request.year()).addValue("userId", request.userId());
        jdbc.update("DELETE FROM sales_targets WHERE EXTRACT(YEAR FROM month) = :year AND user_id IS NOT DISTINCT FROM CAST(:userId AS BIGINT)", p);
        Long by = jdbc.query("SELECT id FROM users WHERE email = :email",
                new MapSqlParameterSource("email", SecurityContextHolder.getContext().getAuthentication().getName()),
                rs -> rs.next() ? rs.getLong(1) : null);
        if (request.amounts() != null) {
            request.amounts().forEach((month, amount) -> {
                if (month == null || month < 1 || month > 12) throw new BusinessRuleException("Months go from 1 to 12");
                if (amount == null || amount.signum() == 0) return;
                if (amount.signum() < 0) throw new BusinessRuleException("A target can't be negative");
                jdbc.update("INSERT INTO sales_targets (month, user_id, amount, updated_by) VALUES (:month, :userId, :amount, :by)",
                        new MapSqlParameterSource("month", LocalDate.of(request.year(), month, 1)).addValue("userId", request.userId())
                                .addValue("amount", amount).addValue("by", by));
            });
        }
        return list(request.year());
    }
}

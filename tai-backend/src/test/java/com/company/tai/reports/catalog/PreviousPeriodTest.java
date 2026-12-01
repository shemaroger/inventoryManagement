package com.company.tai.reports.catalog;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

/** The period a report's cards are compared with. */
class PreviousPeriodTest {

    private static void check(String from, String to, String prevFrom, String prevTo) {
        assertArrayEquals(new LocalDate[]{LocalDate.parse(prevFrom), LocalDate.parse(prevTo)},
                ReportCatalogService.previousPeriod(LocalDate.parse(from), LocalDate.parse(to)), from + " → " + to);
    }

    @Test
    void comparesLikePeopleDo() {
        check("2026-03-01", "2026-03-31", "2026-02-01", "2026-02-28");   // a month with last month
        check("2026-11-01", "2026-11-29", "2026-10-01", "2026-10-29");   // this month so far
        check("2026-03-01", "2026-03-31", "2026-02-01", "2026-02-28");
        check("2026-03-01", "2026-03-30", "2026-02-01", "2026-02-28");   // so far, shorter month before
        check("2026-04-01", "2026-06-30", "2026-01-01", "2026-03-31");   // a quarter with the one before
        check("2026-01-01", "2026-11-29", "2025-01-01", "2025-11-29");   // this year so far with last year
        check("2025-01-01", "2025-12-31", "2024-01-01", "2024-12-31");   // a whole year with the year before
        check("2026-11-23", "2026-11-29", "2026-11-16", "2026-11-22");   // a week with the week before
        check("2026-11-29", "2026-11-29", "2026-11-28", "2026-11-28");   // today with yesterday
    }
}

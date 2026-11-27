package com.company.tai.expense.service;

import com.company.tai.common.exception.BusinessRuleException;
import com.company.tai.common.exception.ResourceNotFoundException;
import com.company.tai.company.service.PaymentAccountService;
import com.company.tai.expense.dto.*;
import com.company.tai.expense.entity.*;
import com.company.tai.expense.repository.ExpenseRepository;
import com.company.tai.expense.repository.RecurringExpenseRepository;
import com.company.tai.expense.repository.RecurringExpenseSkipRepository;
import com.company.tai.user.entity.User;
import com.company.tai.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class RecurringExpenseService {

    // How far back unpaid occurrences are still listed as overdue.
    static final int LOOKBACK_DAYS = 90;

    private final RecurringExpenseRepository recurringRepository;
    private final RecurringExpenseSkipRepository skipRepository;
    private final ExpenseRepository expenseRepository;
    private final ExpenseService expenseService;
    private final PaymentAccountService paymentAccountService;
    private final UserRepository userRepository;

    @Transactional(readOnly = true)
    public List<RecurringExpenseDto> list() {
        return recurringRepository.findAllByOrderByActiveDescNameAsc().stream().map(this::toDto).toList();
    }

    @Transactional
    public RecurringExpenseDto create(RecurringExpenseRequest request) {
        RecurringExpense r = new RecurringExpense();
        r.setCreatedBy(currentUser());
        apply(r, request);
        return toDto(recurringRepository.save(r));
    }

    // Changing the amount or schedule only affects occurrences not yet recorded.
    @Transactional
    public RecurringExpenseDto update(Long id, RecurringExpenseRequest request) {
        RecurringExpense r = findOrThrow(id);
        apply(r, request);
        return toDto(recurringRepository.save(r));
    }

    private void apply(RecurringExpense r, RecurringExpenseRequest req) {
        if (req.endDate() != null && req.endDate().isBefore(req.startDate())) {
            throw new BusinessRuleException("The end date can't be before the start date");
        }
        if (Boolean.TRUE.equals(req.hasVat()) && req.amount().compareTo(new BigDecimal("0.02")) < 0) {
            throw new BusinessRuleException("The amount is too small to include VAT");
        }
        String weekdays = null;
        if (req.frequency() == RecurringFrequency.DAILY && req.weekdays() != null && !req.weekdays().isEmpty()) {
            weekdays = req.weekdays().stream().distinct().sorted().map(String::valueOf).collect(Collectors.joining(","));
        }
        r.setName(req.name().trim());
        r.setCategory(expenseService.expenseCategory(req.categoryId()));
        r.setPayee(req.payee() == null || req.payee().isBlank() ? null : req.payee().trim());
        r.setAmount(req.amount().setScale(2, RoundingMode.HALF_UP));
        r.setVariableAmount(Boolean.TRUE.equals(req.variableAmount()));
        r.setHasVat(Boolean.TRUE.equals(req.hasVat()));
        r.setFrequency(req.frequency());
        r.setWeekdays(weekdays);
        r.setStartDate(req.startDate());
        r.setEndDate(req.endDate());
        r.setPaidMethod(req.paidMethod());
        r.setPaidAccount(paymentAccountService.resolvePaying(req.paidMethod(), req.paidAccountId()));
        r.setNotes(req.notes() == null || req.notes().isBlank() ? null : req.notes().trim());
        if (req.active() != null) r.setActive(req.active());
    }

    // Occurrences of active regular expenses not yet recorded or skipped, from LOOKBACK_DAYS ago
    // up to `through` (inclusive), oldest first.
    @Transactional(readOnly = true)
    public List<DueExpenseDto> due(LocalDate through) {
        LocalDate today = LocalDate.now();
        List<DueExpenseDto> result = new ArrayList<>();
        for (RecurringExpense r : recurringRepository.findByActiveTrue()) {
            BigDecimal suggested = suggestedAmount(r);
            for (LocalDate d : outstanding(r, today.minusDays(LOOKBACK_DAYS), through)) {
                String when = d.isBefore(today) ? "OVERDUE" : d.isEqual(today) ? "TODAY" : "UPCOMING";
                result.add(new DueExpenseDto(r.getId(), r.getName(), r.getCategory().getName(), r.getPayee(), d, when,
                        suggested, r.isVariableAmount(), r.isHasVat(), r.getPaidMethod(),
                        r.getPaidAccount() != null ? r.getPaidAccount().getId() : null,
                        r.getPaidAccount() != null ? r.getPaidAccount().label() : null));
            }
        }
        result.sort(Comparator.comparing(DueExpenseDto::dueDate).thenComparing(DueExpenseDto::name));
        return result;
    }

    @Transactional
    public ExpenseDto recordOccurrence(Long id, RecordOccurrenceRequest req) {
        RecurringExpense r = findOrThrow(id);
        if (!r.isActive()) throw new BusinessRuleException("“" + r.getName() + "” is paused — resume it first");
        checkOutstanding(r, req.dueDate());

        LocalDate today = LocalDate.now();
        BigDecimal amount = req.amount() != null ? req.amount() : suggestedAmount(r);
        BigDecimal vat = req.vatAmount() != null ? req.vatAmount()
                : r.isHasVat() ? amount.multiply(new BigDecimal("18")).divide(new BigDecimal("118"), 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;
        boolean ownMethod = req.paidMethod() != null;
        CreateExpenseRequest expense = new CreateExpenseRequest(
                req.expenseDate() != null ? req.expenseDate() : (req.dueDate().isAfter(today) ? today : req.dueDate()),
                r.getCategory().getId(),
                r.getName() + " (" + periodLabel(r, req.dueDate()) + ")",
                r.getPayee(), req.reference(), amount, vat,
                ownMethod ? req.paidMethod() : r.getPaidMethod(),
                ownMethod ? req.paidAccountId() : (r.getPaidAccount() != null ? r.getPaidAccount().getId() : null),
                req.notes());
        return ExpenseService.toDto(expenseService.record(expense, r, req.dueDate()));
    }

    @Transactional
    public void skip(Long id, SkipOccurrenceRequest req) {
        RecurringExpense r = findOrThrow(id);
        checkOutstanding(r, req.dueDate());
        skipRepository.save(RecurringExpenseSkip.builder().recurringExpense(r).dueDate(req.dueDate())
                .reason(req.reason() == null || req.reason().isBlank() ? null : req.reason().trim())
                .skippedBy(currentUser()).build());
    }

    // Puts a skipped occurrence back on the due list.
    @Transactional
    public void unskip(Long id, LocalDate dueDate) {
        skipRepository.findByRecurringExpenseIdAndDueDate(id, dueDate).ifPresentOrElse(skipRepository::delete, () -> {
            throw new ResourceNotFoundException("That date wasn't skipped");
        });
    }

    private void checkOutstanding(RecurringExpense r, LocalDate dueDate) {
        if (!r.occursOn(dueDate)) {
            throw new BusinessRuleException("“" + r.getName() + "” isn't due on " + dueDate + " (" + schedule(r) + ")");
        }
        expenseRepository.findFirstByRecurringExpenseIdAndDueDateAndStatus(r.getId(), dueDate, ExpenseStatus.RECORDED)
                .ifPresent(e -> {
                    throw new BusinessRuleException("“" + r.getName() + "” for " + dueDate + " is already recorded as " + e.getExpenseNumber());
                });
        if (skipRepository.findByRecurringExpenseIdAndDueDate(r.getId(), dueDate).isPresent()) {
            throw new BusinessRuleException("“" + r.getName() + "” for " + dueDate + " was skipped");
        }
    }

    private List<LocalDate> outstanding(RecurringExpense r, LocalDate from, LocalDate to) {
        LocalDate start = from.isBefore(r.getStartDate()) ? r.getStartDate() : from;
        LocalDate end = r.getEndDate() != null && r.getEndDate().isBefore(to) ? r.getEndDate() : to;
        if (end.isBefore(start)) return List.of();
        Set<LocalDate> done = new HashSet<>(expenseRepository.recordedDueDates(r.getId(), start, end));
        done.addAll(skipRepository.skippedDates(r.getId(), start, end));
        List<LocalDate> dates = new ArrayList<>();
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            if (r.occursOn(d) && !done.contains(d)) dates.add(d);
        }
        return dates;
    }

    // A fixed amount is suggested as set; a varying one as the last amount paid.
    private BigDecimal suggestedAmount(RecurringExpense r) {
        if (!r.isVariableAmount()) return r.getAmount();
        return expenseRepository.findFirstByRecurringExpenseIdAndStatusOrderByDueDateDescIdDesc(r.getId(), ExpenseStatus.RECORDED)
                .map(Expense::getAmount).orElse(r.getAmount());
    }

    private RecurringExpenseDto toDto(RecurringExpense r) {
        LocalDate today = LocalDate.now();
        LocalDate next = null;
        if (r.isActive()) {
            // Up to a year and a bit ahead covers a yearly one.
            List<LocalDate> open = outstanding(r, today.minusDays(LOOKBACK_DAYS), today.plusDays(400));
            next = open.isEmpty() ? null : open.get(0);
        }
        Optional<Expense> last = expenseRepository.findFirstByRecurringExpenseIdAndStatusOrderByDueDateDescIdDesc(r.getId(), ExpenseStatus.RECORDED);
        List<Integer> weekdays = r.getFrequency() == RecurringFrequency.DAILY
                ? r.weekdaySet().stream().map(DayOfWeek::getValue).sorted().toList() : List.of();
        return new RecurringExpenseDto(r.getId(), r.getName(), r.getCategory().getId(), r.getCategory().getName(), r.getPayee(),
                r.getAmount(), r.isVariableAmount(), r.isHasVat(), r.getFrequency(), weekdays, schedule(r),
                r.getStartDate(), r.getEndDate(), r.getPaidMethod(),
                r.getPaidAccount() != null ? r.getPaidAccount().getId() : null,
                r.getPaidAccount() != null ? r.getPaidAccount().label() : null,
                r.getNotes(), r.isActive(), next,
                last.map(Expense::getAmount).orElse(null), last.map(Expense::getDueDate).orElse(null));
    }

    // "Every day except Sunday", "Every Monday", "Monthly on the 5th", "Every year on 1 January".
    static String schedule(RecurringExpense r) {
        LocalDate s = r.getStartDate();
        return switch (r.getFrequency()) {
            case DAILY -> {
                Set<DayOfWeek> days = r.weekdaySet();
                if (days.size() == 7) yield "Every day";
                if (days.size() == 6) {
                    DayOfWeek off = Arrays.stream(DayOfWeek.values()).filter(d -> !days.contains(d)).findFirst().orElseThrow();
                    yield "Every day except " + name(off);
                }
                yield "Every " + days.stream().sorted().map(RecurringExpenseService::name).collect(Collectors.joining(", "));
            }
            case WEEKLY -> "Every " + name(s.getDayOfWeek());
            case MONTHLY -> "Monthly on the " + ordinal(s.getDayOfMonth());
            case YEARLY -> "Every year on " + s.getDayOfMonth() + " " + s.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH);
        };
    }

    // What one payment covers, for the expense description.
    private static String periodLabel(RecurringExpense r, LocalDate d) {
        return switch (r.getFrequency()) {
            case MONTHLY -> d.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH));
            case YEARLY -> String.valueOf(d.getYear());
            default -> d.format(DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale.ENGLISH));
        };
    }

    private static String name(DayOfWeek d) {
        return d.getDisplayName(TextStyle.FULL, Locale.ENGLISH);
    }

    private static String ordinal(int n) {
        if (n >= 11 && n <= 13) return n + "th";
        return n + switch (n % 10) { case 1 -> "st"; case 2 -> "nd"; case 3 -> "rd"; default -> "th"; };
    }

    private RecurringExpense findOrThrow(Long id) {
        return recurringRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Regular expense not found with id: " + id));
    }

    private User currentUser() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth == null ? null : userRepository.findByEmail(auth.getName()).orElse(null);
    }
}

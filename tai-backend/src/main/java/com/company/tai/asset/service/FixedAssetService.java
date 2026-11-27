package com.company.tai.asset.service;

import com.company.tai.accounting.entity.Account;
import com.company.tai.accounting.entity.JournalEntry;
import com.company.tai.accounting.entity.JournalEntryLine;
import com.company.tai.accounting.entity.JournalSourceType;
import com.company.tai.accounting.service.AccountService;
import com.company.tai.accounting.service.JournalService;
import com.company.tai.asset.dto.*;
import com.company.tai.asset.entity.*;
import com.company.tai.asset.repository.FixedAssetDepreciationRepository;
import com.company.tai.asset.repository.FixedAssetRepository;
import com.company.tai.common.exception.BusinessRuleException;
import com.company.tai.common.exception.ResourceNotFoundException;
import com.company.tai.common.sequence.DocumentNumberService;
import com.company.tai.company.service.PaymentAccountService;
import com.company.tai.sales.entity.SalePaymentMethod;
import com.company.tai.user.entity.User;
import com.company.tai.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

import static com.company.tai.accounting.service.JournalService.credit;
import static com.company.tai.accounting.service.JournalService.debit;

// The fixed asset register. Every money effect goes through the journal:
//   bought        Fixed Assets + Input VAT   / Cash or Bank
//   already owned Fixed Assets               / Accumulated Depreciation (taken so far) + Owner's Equity
//   each month    Depreciation Expense       / Accumulated Depreciation
//   disposed      Accumulated Depreciation + Cash/Bank (proceeds) (+ Loss) / Fixed Assets (+ Gain)
@Service
@RequiredArgsConstructor
public class FixedAssetService {

    static final String SEQUENCE = "FIXED_ASSET";
    private static final String CASH = "1000", BANK = "1010", INPUT_VAT = "1150", FIXED_ASSETS = "1500",
            ACCUMULATED_DEPRECIATION = "1510", OWNERS_EQUITY = "3000", GAIN_ON_DISPOSAL = "4900",
            DEPRECIATION_EXPENSE = "5500", LOSS_ON_DISPOSAL = "5510";

    private final FixedAssetRepository assetRepository;
    private final FixedAssetDepreciationRepository depreciationRepository;
    private final JournalService journalService;
    private final AccountService accountService;
    private final PaymentAccountService paymentAccountService;
    private final DocumentNumberService documentNumberService;
    private final UserRepository userRepository;

    // ── Reading ────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<FixedAssetDto> list() {
        Map<Long, BigDecimal> charged = chargedByAsset();
        return assetRepository.findAllByOrderByAcquisitionDateDescIdDesc().stream()
                .map(a -> toDto(a, charged.getOrDefault(a.getId(), BigDecimal.ZERO), null)).toList();
    }

    @Transactional(readOnly = true)
    public FixedAssetDto get(Long id) {
        FixedAsset a = findOrThrow(id);
        List<FixedAssetDepreciation> rows = depreciationRepository.findByAssetIdOrderByPeriodAsc(id);
        BigDecimal charged = rows.stream().map(FixedAssetDepreciation::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        return toDto(a, charged, schedule(a, rows));
    }

    @Transactional(readOnly = true)
    public FixedAssetSummaryDto summary() {
        Map<Long, BigDecimal> charged = chargedByAsset();
        List<FixedAsset> inUse = assetRepository.findByStatus(AssetStatus.IN_USE);
        BigDecimal cost = BigDecimal.ZERO, accumulated = BigDecimal.ZERO, monthly = BigDecimal.ZERO;
        Map<AssetCategory, BigDecimal[]> byCategory = new EnumMap<>(AssetCategory.class);
        Map<AssetCategory, Long> counts = new EnumMap<>(AssetCategory.class);
        YearMonth thisMonth = YearMonth.now();
        for (FixedAsset a : inUse) {
            BigDecimal acc = a.getOpeningDepreciation().add(charged.getOrDefault(a.getId(), BigDecimal.ZERO));
            cost = cost.add(a.cost());
            accumulated = accumulated.add(acc);
            if (a.depreciates() && !thisMonth.isBefore(a.startMonth()) && !thisMonth.isAfter(a.endMonth())) {
                monthly = monthly.add(a.monthlyDepreciation());
            }
            BigDecimal[] t = byCategory.computeIfAbsent(a.getCategory(), c -> new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
            t[0] = t[0].add(a.cost());
            t[1] = t[1].add(a.cost().subtract(acc));
            counts.merge(a.getCategory(), 1L, Long::sum);
        }
        List<FixedAssetSummaryDto.CategoryTotal> categories = byCategory.entrySet().stream()
                .map(e -> new FixedAssetSummaryDto.CategoryTotal(e.getKey().name(), e.getKey().label, counts.get(e.getKey()), e.getValue()[0], e.getValue()[1]))
                .sorted(Comparator.comparing(FixedAssetSummaryDto.CategoryTotal::bookValue).reversed())
                .toList();
        YearMonth last = YearMonth.now().minusMonths(1);
        BigDecimal pending = due(last, charged).values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return new FixedAssetSummaryDto(inUse.size(), cost, accumulated, cost.subtract(accumulated), monthly, categories,
                pending.signum() > 0 ? last : null, pending,
                depreciationRepository.lastPeriod().map(YearMonth::from).orElse(null));
    }

    // ── Registering ────────────────────────────────────────────────────────

    @Transactional
    public FixedAssetDto create(CreateFixedAssetRequest req) {
        FixedAsset a = new FixedAsset();
        a.setCreatedBy(currentUser());
        a.setAssetNumber(documentNumberService.next(SEQUENCE, "FA-"));
        setDetails(a, req.name(), req.serialNumber(), req.location(), req.assignedTo(), req.notes());
        setValues(a, req);
        a = assetRepository.save(a);
        a.setAcquisitionEntry(postAcquisition(a));
        return toDto(a, BigDecimal.ZERO, null);
    }

    // Everything can change until depreciation has been charged (the purchase entry is reversed
    // and posted again, corrected). After that: the details, and the useful life or end-of-life
    // value — what's left is then spread over the remaining months. Disposed or deleted assets:
    // details only.
    @Transactional
    public FixedAssetDto update(Long id, CreateFixedAssetRequest req) {
        FixedAsset a = assetRepository.findByIdForUpdate(id).orElseThrow(() -> new ResourceNotFoundException("Fixed asset not found with id: " + id));
        setDetails(a, req.name(), req.serialNumber(), req.location(), req.assignedTo(), req.notes());
        if (a.getStatus() != AssetStatus.IN_USE) return get(id);

        List<FixedAssetDepreciation> rows = depreciationRepository.findByAssetIdOrderByPeriodAsc(id);
        if (rows.isEmpty()) {
            if (valuesChanged(a, req)) {
                journalService.reverseOwnedEntry(a.getAcquisitionEntry(), "corrected");
                setValues(a, req);
                a.setAcquisitionEntry(postAcquisition(a));
            }
            return get(id);
        }

        if (valuesChanged(a, req) && !onlyEstimatesChanged(a, req)) {
            throw new BusinessRuleException("Depreciation has already been charged on " + a.getAssetNumber()
                    + " — only the details, useful life and end-of-life value can change now");
        }
        Integer life = a.getCategory() == AssetCategory.LAND ? null
                : req.usefulLifeMonths() != null ? req.usefulLifeMonths() : a.getUsefulLifeMonths();
        BigDecimal residual = req.residualValue() == null ? BigDecimal.ZERO : money(req.residualValue());
        if (!Objects.equals(life, a.getUsefulLifeMonths()) || residual.compareTo(a.getResidualValue()) != 0) {
            reestimate(a, rows, life, residual);
        }
        return get(id);
    }

    private void setDetails(FixedAsset a, String name, String serial, String location, String assignedTo, String notes) {
        a.setName(name.trim());
        a.setSerialNumber(blank(serial));
        a.setLocation(blank(location));
        a.setAssignedTo(blank(assignedTo));
        a.setNotes(blank(notes));
    }

    // Sets what it cost, how it was acquired and its depreciation schedule (nothing posted yet).
    private void setValues(FixedAsset a, CreateFixedAssetRequest req) {
        LocalDate today = LocalDate.now();
        if (req.acquisitionDate().isAfter(today)) throw new BusinessRuleException("The acquisition date can't be in the future");
        BigDecimal amount = money(req.amountPaid());
        BigDecimal vat = req.vatAmount() == null ? BigDecimal.ZERO : money(req.vatAmount());
        BigDecimal residual = req.residualValue() == null ? BigDecimal.ZERO : money(req.residualValue());
        if (req.funding() == AssetFunding.EXISTING && vat.signum() > 0) {
            throw new BusinessRuleException("VAT can only be reclaimed on an asset bought now — leave VAT empty for one already owned");
        }
        if (vat.compareTo(amount) >= 0) throw new BusinessRuleException("The VAT must be less than the amount paid");
        BigDecimal cost = amount.subtract(vat);
        if (residual.compareTo(cost) >= 0) throw new BusinessRuleException("The value at the end of its life must be less than its cost (" + cost + ")");
        Integer life = req.category() == AssetCategory.LAND ? null
                : req.usefulLifeMonths() != null ? req.usefulLifeMonths() : req.category().defaultLifeMonths;

        a.setCategory(req.category());
        a.setSupplier(blank(req.supplier()));
        a.setInvoiceReference(blank(req.invoiceReference()));
        a.setAcquisitionDate(req.acquisitionDate());
        a.setAmountPaid(amount);
        a.setVatAmount(vat);
        a.setUsefulLifeMonths(life);
        a.setResidualValue(life == null ? BigDecimal.ZERO : residual);
        a.setFunding(req.funding());

        // Depreciation starts the month after purchase…
        YearMonth start = YearMonth.from(req.acquisitionDate()).plusMonths(1);
        int months = life == null ? 0 : life;
        BigDecimal opening = BigDecimal.ZERO;
        if (req.funding() == AssetFunding.EXISTING && life != null) {
            // …but one already owned picks up where it is: what it would have lost by the end of
            // last month is taken as already depreciated, and the rest is spread over what's left.
            YearMonth registered = YearMonth.from(today);
            long elapsed = Math.max(0, ChronoUnit.MONTHS.between(start, registered));
            a.setDepreciationBase(BigDecimal.ZERO);
            a.setDepreciationStart(start.atDay(1));
            a.setDepreciationMonths(months);
            BigDecimal byNow = elapsed == 0 ? BigDecimal.ZERO : a.expectedAccumulatedThrough(registered.minusMonths(1));
            opening = req.openingDepreciation() != null ? money(req.openingDepreciation()) : byNow;
            if (opening.compareTo(a.depreciable()) > 0) {
                throw new BusinessRuleException("Depreciation already taken can't be more than " + a.depreciable() + " (cost minus end-of-life value)");
            }
            start = registered.plusMonths(1);
            months = (int) Math.max(1, life - elapsed);
        }
        a.setOpeningDepreciation(opening);
        a.setDepreciationBase(opening);
        a.setDepreciationStart(start.atDay(1));
        a.setDepreciationMonths(life == null ? null : months);

        if (req.funding() == AssetFunding.PAID) {
            if (req.paidMethod() == null) throw new BusinessRuleException("Choose how it was paid for");
            a.setPaidMethod(req.paidMethod());
            a.setPaidAccount(paymentAccountService.resolvePaying(req.paidMethod(), req.paidAccountId()));
        } else {
            a.setPaidMethod(null);
            a.setPaidAccount(null);
        }
    }

    private JournalEntry postAcquisition(FixedAsset a) {
        List<JournalEntryLine> lines = new ArrayList<>();
        lines.add(debit(account(FIXED_ASSETS), a.cost()));
        LocalDate entryDate;
        if (a.getFunding() == AssetFunding.PAID) {
            if (a.getVatAmount().signum() > 0) lines.add(debit(account(INPUT_VAT), a.getVatAmount()));
            lines.add(credit(account(a.getPaidMethod() == SalePaymentMethod.CASH ? CASH : BANK), a.getAmountPaid()));
            entryDate = a.getAcquisitionDate();
        } else {
            if (a.getOpeningDepreciation().signum() > 0) lines.add(credit(account(ACCUMULATED_DEPRECIATION), a.getOpeningDepreciation()));
            lines.add(credit(account(OWNERS_EQUITY), a.cost().subtract(a.getOpeningDepreciation())));
            entryDate = LocalDate.now();
        }
        String what = a.getFunding() == AssetFunding.PAID ? "Bought " : "Already owned: ";
        return journalService.postEntry(entryDate, what + a.getName(), a.getAssetNumber(), JournalSourceType.ASSET, a.getId(), lines);
    }

    private boolean valuesChanged(FixedAsset a, CreateFixedAssetRequest req) {
        Integer life = req.category() == AssetCategory.LAND ? null
                : req.usefulLifeMonths() != null ? req.usefulLifeMonths() : req.category().defaultLifeMonths;
        Long paidAccountId = a.getPaidAccount() != null ? a.getPaidAccount().getId() : null;
        return !onlyEstimatesChanged(a, req)
                || !Objects.equals(life, a.getUsefulLifeMonths())
                || zeroIfNull(req.residualValue()).compareTo(a.getResidualValue()) != 0
                || (req.funding() == AssetFunding.PAID && !Objects.equals(req.paidAccountId(), paidAccountId));
    }

    // True when nothing but the useful life / end-of-life value differs from what's posted.
    private boolean onlyEstimatesChanged(FixedAsset a, CreateFixedAssetRequest req) {
        return req.category() == a.getCategory()
                && req.acquisitionDate().equals(a.getAcquisitionDate())
                && money(req.amountPaid()).compareTo(a.getAmountPaid()) == 0
                && zeroIfNull(req.vatAmount()).compareTo(a.getVatAmount()) == 0
                && req.funding() == a.getFunding()
                && (req.funding() != AssetFunding.PAID || req.paidMethod() == a.getPaidMethod())
                && (req.openingDepreciation() == null || money(req.openingDepreciation()).compareTo(a.getOpeningDepreciation()) == 0)
                && Objects.equals(blank(req.supplier()), a.getSupplier())
                && Objects.equals(blank(req.invoiceReference()), a.getInvoiceReference());
    }

    // A change of useful life or end-of-life value once depreciation has begun: what's charged
    // stays; the remainder is spread from the first month not yet charged to the new end.
    private void reestimate(FixedAsset a, List<FixedAssetDepreciation> rows, Integer life, BigDecimal residual) {
        if (life == null) return;
        if (residual.compareTo(a.cost()) >= 0) throw new BusinessRuleException("The value at the end of its life must be less than its cost (" + a.cost() + ")");
        BigDecimal charged = a.getOpeningDepreciation().add(rows.stream().map(FixedAssetDepreciation::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add));
        if (charged.compareTo(a.cost().subtract(residual)) > 0) {
            throw new BusinessRuleException("More than that has already been depreciated (" + charged + ") — the end-of-life value can be at most " + a.cost().subtract(charged));
        }
        YearMonth from = YearMonth.from(rows.get(rows.size() - 1).getPeriod()).plusMonths(1);
        // Months of life used so far, counted from when depreciation first began.
        YearMonth firstMonth = YearMonth.from(a.getAcquisitionDate()).plusMonths(1);
        long used = ChronoUnit.MONTHS.between(firstMonth, from);
        a.setUsefulLifeMonths(life);
        a.setResidualValue(residual);
        a.setDepreciationBase(charged);
        a.setDepreciationStart(from.atDay(1));
        a.setDepreciationMonths((int) Math.max(1, life - used));
    }

    // Undoes a sale or write-off recorded by mistake: its entry is reversed and the asset is back in use.
    @Transactional
    public FixedAssetDto reinstate(Long id, VoidFixedAssetRequest req) {
        FixedAsset a = assetRepository.findByIdForUpdate(id).orElseThrow(() -> new ResourceNotFoundException("Fixed asset not found with id: " + id));
        if (a.getStatus() != AssetStatus.DISPOSED) throw new BusinessRuleException(a.getAssetNumber() + " hasn't been sold or written off");
        JournalEntry disposal = a.getDisposalEntry();
        journalService.reverseOwnedEntry(disposal, req.reason());
        // Depreciation caught up at disposal was part of that entry, so it goes too.
        depreciationRepository.findByAssetIdOrderByPeriodAsc(id).stream()
                .filter(r -> r.getJournalEntry() != null && r.getJournalEntry().getId().equals(disposal.getId()))
                .forEach(depreciationRepository::delete);
        a.setStatus(AssetStatus.IN_USE);
        a.setDisposalDate(null);
        a.setDisposalProceeds(null);
        a.setDisposalMethod(null);
        a.setDisposalAccount(null);
        a.setDisposalReason(null);
        a.setDisposalEntry(null);
        depreciationRepository.flush();
        return get(id);
    }

    private static BigDecimal zeroIfNull(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : money(v);
    }

    // ── Depreciation ───────────────────────────────────────────────────────

    // What `month` would charge per asset (catching up anything missed before it).
    @Transactional(readOnly = true)
    public DepreciationRunDto preview(YearMonth month) {
        return runDto(month, due(month, chargedByAsset()), null);
    }

    // Posts depreciation for a month that has ended: one journal entry dated its last day.
    @Transactional
    public DepreciationRunDto run(YearMonth month) {
        if (!month.isBefore(YearMonth.now())) {
            throw new BusinessRuleException("Depreciation is posted once a month has ended — " + month + " hasn't yet");
        }
        Map<FixedAsset, BigDecimal> due = due(month, chargedByAsset());
        if (due.isEmpty()) throw new BusinessRuleException("Nothing to depreciate for " + month + " — already up to date");
        BigDecimal total = due.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        JournalEntry entry = journalService.postEntry(month.atEndOfMonth(), "Depreciation for " + month + " (" + due.size() + " assets)",
                "Depreciation " + month, JournalSourceType.DEPRECIATION, null,
                List.of(debit(account(DEPRECIATION_EXPENSE), total), credit(account(ACCUMULATED_DEPRECIATION), total)));
        due.forEach((asset, amount) -> charge(asset, month.atDay(1), amount, entry));
        return runDto(month, due, entry.getId());
    }

    private Map<FixedAsset, BigDecimal> due(YearMonth month, Map<Long, BigDecimal> charged) {
        Map<FixedAsset, BigDecimal> due = new LinkedHashMap<>();
        for (FixedAsset a : assetRepository.findByStatus(AssetStatus.IN_USE)) {
            if (!a.depreciates()) continue;
            BigDecimal amount = a.expectedAccumulatedThrough(month)
                    .subtract(a.getOpeningDepreciation()).subtract(charged.getOrDefault(a.getId(), BigDecimal.ZERO));
            if (amount.signum() > 0) due.put(a, amount);
        }
        return due;
    }

    private void charge(FixedAsset a, LocalDate period, BigDecimal amount, JournalEntry entry) {
        FixedAssetDepreciation row = depreciationRepository.findByAssetIdAndPeriod(a.getId(), period)
                .orElseGet(() -> FixedAssetDepreciation.builder().asset(a).period(period).amount(BigDecimal.ZERO).build());
        row.setAmount(row.getAmount().add(amount));
        row.setJournalEntry(entry);
        depreciationRepository.save(row);
    }

    // ── Disposal and voiding ───────────────────────────────────────────────

    @Transactional
    public FixedAssetDto dispose(Long id, DisposeFixedAssetRequest req) {
        FixedAsset a = lockInUse(id);
        LocalDate date = req.disposalDate();
        if (date.isAfter(LocalDate.now())) throw new BusinessRuleException("The disposal date can't be in the future");
        if (date.isBefore(a.getAcquisitionDate())) throw new BusinessRuleException("It can't be disposed of before it was acquired (" + a.getAcquisitionDate() + ")");
        BigDecimal proceeds = money(req.proceeds());
        if (proceeds.signum() > 0 && req.method() == null) throw new BusinessRuleException("Choose how the money from the sale was received");

        // Depreciation up to the end of the month before disposal, if not posted yet.
        BigDecimal charged = depreciationRepository.findByAssetIdOrderByPeriodAsc(id).stream()
                .map(FixedAssetDepreciation::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal catchUp = a.depreciates()
                ? a.expectedAccumulatedThrough(YearMonth.from(date).minusMonths(1)).subtract(a.getOpeningDepreciation()).subtract(charged).max(BigDecimal.ZERO)
                : BigDecimal.ZERO;
        BigDecimal accumulated = a.getOpeningDepreciation().add(charged).add(catchUp);
        BigDecimal bookValue = a.cost().subtract(accumulated);
        BigDecimal gain = proceeds.subtract(bookValue);

        List<JournalEntryLine> lines = new ArrayList<>();
        if (catchUp.signum() > 0) {
            lines.add(debit(account(DEPRECIATION_EXPENSE), catchUp));
            lines.add(credit(account(ACCUMULATED_DEPRECIATION), catchUp));
        }
        if (accumulated.signum() > 0) lines.add(debit(account(ACCUMULATED_DEPRECIATION), accumulated));
        if (proceeds.signum() > 0) {
            a.setDisposalMethod(req.method());
            a.setDisposalAccount(paymentAccountService.resolveReceiving(req.method(), req.accountId(), null));
            lines.add(debit(account(req.method() == SalePaymentMethod.CASH ? CASH : BANK), proceeds));
        }
        lines.add(credit(account(FIXED_ASSETS), a.cost()));
        if (gain.signum() > 0) lines.add(credit(account(GAIN_ON_DISPOSAL), gain));
        if (gain.signum() < 0) lines.add(debit(account(LOSS_ON_DISPOSAL), gain.negate()));

        String what = proceeds.signum() > 0 ? "Sold " : "Written off ";
        JournalEntry entry = journalService.postEntry(date, what + a.getName() + ": " + req.reason().trim(),
                a.getAssetNumber() + " disposal", JournalSourceType.ASSET, a.getId(), lines);
        if (catchUp.signum() > 0) charge(a, YearMonth.from(date).atDay(1), catchUp, entry);

        a.setStatus(AssetStatus.DISPOSED);
        a.setDisposalDate(date);
        a.setDisposalProceeds(proceeds);
        a.setDisposalReason(req.reason().trim());
        a.setDisposalEntry(entry);
        return get(id);
    }

    // For an asset registered by mistake: only before any depreciation has been charged.
    @Transactional
    public FixedAssetDto voidAsset(Long id, VoidFixedAssetRequest req) {
        FixedAsset a = lockInUse(id);
        if (depreciationRepository.existsByAssetId(id)) {
            throw new BusinessRuleException("Depreciation has already been charged on " + a.getAssetNumber()
                    + " — dispose of it (write it off) instead of voiding it");
        }
        journalService.reverseOwnedEntry(a.getAcquisitionEntry(), req.reason());
        a.setStatus(AssetStatus.VOIDED);
        a.setVoidReason(req.reason().trim());
        return get(id);
    }

    // ── Helpers ────────────────────────────────────────────────────────────

    private List<FixedAssetDto.ScheduleRow> schedule(FixedAsset a, List<FixedAssetDepreciation> posted) {
        List<FixedAssetDto.ScheduleRow> rows = new ArrayList<>();
        BigDecimal accumulated = a.getOpeningDepreciation();
        for (FixedAssetDepreciation d : posted) {
            accumulated = accumulated.add(d.getAmount());
            rows.add(new FixedAssetDto.ScheduleRow(YearMonth.from(d.getPeriod()), d.getAmount(), accumulated, a.cost().subtract(accumulated), true));
        }
        if (a.getStatus() != AssetStatus.IN_USE || !a.depreciates()) return rows;
        // Then the months still to come (at most 24 shown), starting after the last one charged.
        YearMonth from = posted.isEmpty() ? a.startMonth() : YearMonth.from(posted.get(posted.size() - 1).getPeriod()).plusMonths(1);
        for (YearMonth m = from; !m.isAfter(a.endMonth()) && rows.size() < posted.size() + 24; m = m.plusMonths(1)) {
            BigDecimal target = a.expectedAccumulatedThrough(m);
            BigDecimal amount = target.subtract(accumulated);
            if (amount.signum() <= 0) continue;
            accumulated = target;
            // A month that has ended but isn't posted yet shows as not posted, like those ahead.
            rows.add(new FixedAssetDto.ScheduleRow(m, amount, accumulated, a.cost().subtract(accumulated), false));
        }
        return rows;
    }

    private DepreciationRunDto runDto(YearMonth month, Map<FixedAsset, BigDecimal> due, Long entryId) {
        List<DepreciationRunDto.Line> lines = due.entrySet().stream()
                .map(e -> new DepreciationRunDto.Line(e.getKey().getId(), e.getKey().getAssetNumber(), e.getKey().getName(), e.getValue()))
                .toList();
        return new DepreciationRunDto(month, lines.size(), due.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add), entryId, lines);
    }

    private FixedAssetDto toDto(FixedAsset a, BigDecimal charged, List<FixedAssetDto.ScheduleRow> schedule) {
        BigDecimal accumulated = a.getOpeningDepreciation().add(charged);
        BigDecimal bookValue = a.getStatus() == AssetStatus.IN_USE ? a.cost().subtract(accumulated) : BigDecimal.ZERO;
        BigDecimal gain = a.getStatus() == AssetStatus.DISPOSED
                ? a.getDisposalProceeds().subtract(a.cost().subtract(accumulated)) : null;
        return new FixedAssetDto(a.getId(), a.getAssetNumber(), a.getName(), a.getCategory(), a.getCategory().label,
                a.getSerialNumber(), a.getLocation(), a.getAssignedTo(), a.getSupplier(), a.getInvoiceReference(),
                a.getAcquisitionDate(), a.getAmountPaid(), a.getVatAmount(), a.cost(), a.getUsefulLifeMonths(), a.getResidualValue(),
                a.monthlyDepreciation(), a.depreciates() ? a.startMonth() : null, a.depreciates() ? a.endMonth() : null,
                a.getFunding(), a.getPaidMethod(),
                a.getPaidAccount() != null ? a.getPaidAccount().getId() : null,
                a.getPaidAccount() != null ? a.getPaidAccount().label() : null,
                a.getOpeningDepreciation(), charged.signum() > 0,
                accumulated, bookValue, a.getStatus(), a.getDisposalDate(), a.getDisposalProceeds(), a.getDisposalMethod(),
                a.getDisposalAccount() != null ? a.getDisposalAccount().label() : null, a.getDisposalReason(), gain,
                a.getVoidReason(), a.getNotes(),
                a.getAcquisitionEntry() != null ? a.getAcquisitionEntry().getId() : null,
                a.getDisposalEntry() != null ? a.getDisposalEntry().getId() : null,
                a.getCreatedBy() != null ? a.getCreatedBy().getFullName() : null, a.getCreatedAt(), schedule);
    }

    private Map<Long, BigDecimal> chargedByAsset() {
        return depreciationRepository.totalsByAsset().stream()
                .collect(Collectors.toMap(r -> (Long) r[0], r -> (BigDecimal) r[1]));
    }

    private FixedAsset lockInUse(Long id) {
        FixedAsset a = assetRepository.findByIdForUpdate(id).orElseThrow(() -> new ResourceNotFoundException("Fixed asset not found with id: " + id));
        if (a.getStatus() != AssetStatus.IN_USE) {
            throw new BusinessRuleException(a.getAssetNumber() + " is " + a.getStatus().name().toLowerCase().replace('_', ' '));
        }
        return a;
    }

    private FixedAsset findOrThrow(Long id) {
        return assetRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Fixed asset not found with id: " + id));
    }

    private Account account(String code) {
        return accountService.findByCode(code);
    }

    private static BigDecimal money(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private User currentUser() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth == null ? null : userRepository.findByEmail(auth.getName()).orElse(null);
    }
}

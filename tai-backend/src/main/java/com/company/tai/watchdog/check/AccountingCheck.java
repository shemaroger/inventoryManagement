package com.company.tai.watchdog.check;

import java.util.List;
import java.util.function.Supplier;

/** A named check: what it looks for, and the code that looks. */
public record AccountingCheck(String code, String name, String description, Supplier<List<Finding>> run) {}

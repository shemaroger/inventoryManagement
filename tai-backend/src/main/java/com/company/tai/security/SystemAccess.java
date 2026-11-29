package com.company.tai.security;

import java.util.Set;

/**
 * Roles and permissions the application itself depends on. Permission codes here are referenced
 * by @PreAuthorize checks, so renaming or deleting one would silently lock everyone out of that
 * capability; built-in roles are seeded by migrations (V1, V23). Admins can still change which
 * permissions a role has — except ADMIN, which always has every permission so nobody can remove
 * their own way back in.
 */
public final class SystemAccess {

    private SystemAccess() {}

    public static final String ADMIN_ROLE = "ADMIN";

    public static final Set<String> SYSTEM_ROLES = Set.of(
            "ADMIN", "MANAGER", "STAFF", "STOREKEEPER", "SALESPERSON", "ACCOUNTANT");

    public static final Set<String> SYSTEM_PERMISSIONS = Set.of(
            "USER_VIEW", "USER_MANAGE", "USER_INVITE", "ROLE_MANAGE", "SETTINGS_MANAGE", "AUDIT_VIEW",
            "PRODUCT_VIEW", "PRODUCT_CREATE", "PRODUCT_UPDATE", "PRODUCT_DELETE", "CATALOG_MANAGE",
            "STOCK_ADJUST", "STOCK_RECEIVE", "STOCK_REQUEST_CREATE", "STOCK_REQUEST_APPROVE", "RETURN_PROCESS",
            "SALE_VIEW", "SALE_CREATE", "SALE_REVERSE", "SALE_CREDIT_OVERRIDE", "SALE_PRICE_APPROVE", "CUSTOMER_MANAGE", "PAYMENT_RECORD",
            "PURCHASE_VIEW", "PURCHASE_MANAGE", "SUPPLIER_PAYMENT_RECORD",
            "ACCOUNTING_VIEW", "ACCOUNT_MANAGE", "JOURNAL_POST", "PERIOD_CLOSE", "CASH_MANAGE", "ASSET_MANAGE", "EXPENSE_VIEW", "EXPENSE_RECORD", "TARGET_MANAGE",
            "FINANCIAL_REPORT_VIEW", "REPORT_VIEW");
}

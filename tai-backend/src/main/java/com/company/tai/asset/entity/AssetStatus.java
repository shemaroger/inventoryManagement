package com.company.tai.asset.entity;

public enum AssetStatus {
    IN_USE,
    // Sold or written off.
    DISPOSED,
    // Registered by mistake; its entry was reversed.
    VOIDED
}

package com.company.tai.returns.entity;

// What happens to goods a customer brings back: RESTOCK puts them back into sellable stock;
// DAMAGED keeps them out of stock and writes their cost off to Inventory Shrinkage.
public enum ReturnedItemCondition {
    RESTOCK,
    DAMAGED
}
